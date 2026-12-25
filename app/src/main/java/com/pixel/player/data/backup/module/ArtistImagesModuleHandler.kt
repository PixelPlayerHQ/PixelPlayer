package com.pixel.player.data.backup.module

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.stream.JsonWriter
import com.pixel.player.data.backup.model.ArtistImageBackupEntry
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.di.BackupGson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.Writer
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The pictures of artists, as an array of [ArtistImageBackupEntry]. Pictures the user chose are in
 * it as files, so the entries are read and written one at a time. Those of artists that aren't in
 * the library yet wait in the [PendingRestoreStore], in the same shape.
 */
@Singleton
class ArtistImagesModuleHandler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicDao: MusicDao,
    private val pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.ARTIST_IMAGES

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        val json = JsonWriter(out)
        json.beginArray()
        musicDao.getAllArtistsListRaw().forEach { artist ->
            val imageUrl = artist.imageUrl.orEmpty()
            val customImage = artist.customImageUri?.takeIf { it.isNotBlank() }?.let(::readImage)
            if (imageUrl.isNotBlank() || customImage != null) {
                json.write(ArtistImageBackupEntry(artist.name, imageUrl, customImage))
            }
        }
        json.endArray()
        json.flush()
    }

    /** Also holds where a chosen picture is stored, and tells an empty image url from none. */
    override suspend fun snapshot(out: Writer) = withContext(Dispatchers.IO) {
        val json = JsonWriter(out)
        json.beginArray()
        musicDao.getAllArtistsListRaw()
            .filter { it.imageUrl != null || it.customImageUri != null }
            .forEach { artist ->
                json.beginObject()
                json.name(ARTIST_NAME).value(artist.name)
                json.name(IMAGE_URL).value(artist.imageUrl)
                json.name(CUSTOM_IMAGE_URI).value(artist.customImageUri)
                json.name(CUSTOM_IMAGE).value(artist.customImageUri?.let(::readImage))
                json.endObject()
            }
        json.endArray()
        json.flush()
    }

    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            pendingStore.replace(section) { out ->
                writeWaiting(out, readEntries(payload)) { artist, entry ->
                    if (entry.imageUrl.isNotBlank()) musicDao.updateArtistImageUrl(artist.id, entry.imageUrl)
                    entry.customImageBase64?.let { saveCustomImage(artist, it) }
                }
            }
        }

    /** Pictures the artist got here since the restore stay. */
    override suspend fun applyPending(waiting: PendingRestoreStore.Records) {
        withContext(Dispatchers.IO) {
            waiting.read { input ->
                waiting.update { out ->
                    writeWaiting(out, readEntries(input)) { artist, entry ->
                        if (artist.imageUrl.isNullOrBlank() && entry.imageUrl.isNotBlank()) {
                            musicDao.updateArtistImageUrl(artist.id, entry.imageUrl)
                        }
                        if (artist.customImageUri.isNullOrBlank()) {
                            entry.customImageBase64?.let { saveCustomImage(artist, it) }
                        }
                    }
                }
            }
        }
    }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        val artists = musicDao.getAllArtistsListRaw().associateByTo(HashMap()) { it.name }
        for (saved in readObjects(snapshot)) {
            val artistName = saved.text(ARTIST_NAME) ?: continue
            val artist = artists.remove(artistName) ?: continue
            val imageUri = saved.text(CUSTOM_IMAGE_URI)
            saved.text(CUSTOM_IMAGE)?.let { File(imageUri.orEmpty()).writeBytes(Base64.getDecoder().decode(it)) }
            putBack(artist, saved.text(IMAGE_URL), imageUri)
        }
        artists.values.forEach { putBack(it, imageUrl = null, customImageUri = null) }
    }

    private suspend fun putBack(artist: ArtistEntity, imageUrl: String?, customImageUri: String?) {
        if (artist.imageUrl != imageUrl) musicDao.updateArtistImageUrl(artist.id, imageUrl)
        if (artist.customImageUri != customImageUri) {
            artist.customImageUri?.let { File(it).delete() }
            musicDao.updateArtistCustomImage(artist.id, customImageUri)
        }
    }

    /**
     * Calls [apply] for the [entries] of artists in the library and writes the others to [out].
     * Returns whether there are any.
     */
    private suspend fun writeWaiting(
        out: Writer,
        entries: Iterator<ArtistImageBackupEntry>,
        apply: suspend (ArtistEntity, ArtistImageBackupEntry) -> Unit
    ): Boolean {
        val artists = musicDao.getAllArtistsListRaw().associateBy { it.id }
        val json = JsonWriter(out)
        json.beginArray()
        var waiting = 0
        for (entry in entries) {
            val artist = musicDao.getArtistIdByName(entry.artistName)?.let(artists::get)
            if (artist != null) {
                apply(artist, entry)
            } else {
                json.write(entry)
                waiting++
            }
        }
        json.endArray()
        json.flush()
        return waiting > 0
    }

    private fun readEntries(payload: Reader): Iterator<ArtistImageBackupEntry> =
        readObjects(payload).asSequence()
            .mapNotNull { entry ->
                ArtistImageBackupEntry(
                    artistName = entry.text(ARTIST_NAME) ?: return@mapNotNull null,
                    imageUrl = entry.text(IMAGE_URL).orEmpty(),
                    customImageBase64 = entry.text(CUSTOM_IMAGE)
                )
            }
            .iterator()

    private fun JsonObject.text(field: String): String? = get(field)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonWriter.write(entry: ArtistImageBackupEntry) =
        gson.toJson(entry, ArtistImageBackupEntry::class.java, this)

    private suspend fun saveCustomImage(artist: ArtistEntity, base64: String) {
        val image = try {
            Base64.getDecoder().decode(base64)
        } catch (e: IllegalArgumentException) {
            Timber.tag(TAG).w(e, "Skipping an unreadable picture of ${artist.name}")
            return
        }
        val file = ArtistImageRepository.newCustomImageFile(context, artist.id)
        file.writeBytes(image)
        musicDao.updateArtistCustomImage(artist.id, file.absolutePath)
    }

    private fun readImage(path: String): String? = try {
        File(path).takeIf { it.length() > 0L }?.let { Base64.getEncoder().encodeToString(it.readBytes()) }
    } catch (e: IOException) {
        Timber.tag(TAG).w(e, "Failed to read artist image: $path")
        null
    }

    private companion object {
        const val TAG = "ArtistImagesHandler"
        const val ARTIST_NAME = "artistName"
        const val IMAGE_URL = "imageUrl"
        const val CUSTOM_IMAGE_URI = "customImageUri"
        const val CUSTOM_IMAGE = "customImageBase64"
    }
}
