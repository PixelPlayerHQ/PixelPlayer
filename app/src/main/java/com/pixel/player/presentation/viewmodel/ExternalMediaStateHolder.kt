package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.pixel.player.data.media.AudioMetadataArtwork
import com.pixel.player.data.media.AudioMetadataReader
import com.pixel.player.data.media.imageExtensionFromMimeType
import com.pixel.player.data.media.resolveAudioFileExtension
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.normalizeMetadataText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.util.UUID
import javax.inject.Inject

private const val AUDIO_DIRECTORY = "external_audio"
private const val ARTWORK_DIRECTORY = "external_artwork"
private const val COPY_BUFFER_SIZE = 64 * 1024

/** How many of the last copies stay when nothing plays them, and how much space they may take. */
internal const val MAX_EXTERNAL_COPIES = 10
private const val MAX_EXTERNAL_COPY_BYTES = 256L * 1024 * 1024

/** How many songs of its folder follow an opened file. */
internal const val MAX_FOLLOWING_SONGS = 1_000

/** The internal volume is left out: it has the system's sounds, whose ids repeat those of songs. */
private val MEDIA_STORE_ITEM = Regex("content://media/(?!internal/)[^/]+/(?:audio/media|file|downloads)/(\\d+)")

private fun mediaStoreIdOf(uri: String): Long? =
    MEDIA_STORE_ITEM.matchEntire(uri.substringBefore('?').substringBefore('#'))
        ?.groupValues?.get(1)
        ?.toLongOrNull()
        ?.takeIf { it > 0L }

/** One address per file, whichever collection or volume name it was opened with. */
private fun mediaStoreAudioUri(mediaStoreId: Long): String = "content://media/external/audio/media/$mediaStoreId"

/** What became of the file another app asked to play. */
sealed interface ExternalFileState {
    /** The song it holds is the current one, or no file was opened. */
    data object Idle : ExternalFileState

    /** Every opening is its own, so an earlier one that ends late does not end the latest. */
    class Opening : ExternalFileState

    data object Failed : ExternalFileState
}

/**
 * The song to show in the card for opened files, or null while there is none: until the opened file
 * is the current song, that is still the one played before.
 */
internal fun ExternalFileState.songInCard(currentSong: Song?): Song? =
    currentSong.takeIf { this == ExternalFileState.Idle }

/**
 * Whether the card for opened files has nothing to show any more: playback ended after it
 * [hadSong], or [nothingRestored] when the activity came back without its file.
 */
internal fun ExternalFileState.closesCard(currentSong: Song?, hadSong: Boolean, nothingRestored: Boolean): Boolean =
    this == ExternalFileState.Idle && currentSong == null && (hadSong || nothingRestored)

/** The song in a file another app opened. [folder] is null when MediaStore doesn't have the file. */
class ExternalSong(val song: Song, val folder: ExternalSongFolder? = null)

class ExternalSongFolder(val bucketId: Long, val openedMediaStoreId: Long)

/** What a content provider says about a file. */
private class ExternalFileRow(
    val mediaStoreId: Long?,
    val displayName: String?,
    val title: String?,
    val artist: String?,
    val album: String?,
    val durationMs: Long?,
    val dateAddedSeconds: Long?,
    val path: String?,
    val bucketId: Long?
) {
    val folder: ExternalSongFolder?
        get() = if (bucketId != null && mediaStoreId != null) ExternalSongFolder(bucketId, mediaStoreId) else null
}

class ExternalMediaStateHolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository
) {

    /**
     * The song in the file at [uri], or null when the file cannot be read or is empty. It has a
     * library id only when the library has the song; otherwise its id is made from its address.
     */
    suspend fun openSong(uri: Uri): ExternalSong? = withContext(Dispatchers.IO) {
        val row = mediaStoreItemOf(uri)?.let(::readRow) ?: readRow(uri)
        val storedFile = listOfNotNull(row?.path, uri.path.takeIf { uri.scheme == "file" })
            .map(::File)
            .firstOrNull { it.isFile && it.canRead() && it.length() > 0L }

        val song = storedFile?.let { librarySong(row?.mediaStoreId, it.path) } ?: run {
            val file = storedFile ?: copyForPlayback(uri) ?: return@withContext null
            songFrom(file, uri, row)
        }
        ExternalSong(song, row?.folder)
    }

    /**
     * The songs after [opened] in its folder, by file name. They come from MediaStore and the
     * library alone, so none of their files is read.
     */
    suspend fun loadFollowingSongs(opened: ExternalSong): List<Song> = withContext(Dispatchers.IO) {
        val folder = opened.folder ?: return@withContext emptyList()
        val songsByMediaStoreId = LinkedHashMap<Long, Song>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            FOLDER_COLUMNS,
            "${MediaStore.Audio.Media.BUCKET_ID} = ?",
            arrayOf(folder.bucketId.toString()),
            "LOWER(${MediaStore.Audio.Media.DISPLAY_NAME}) ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            var foundOpened = false
            while (!foundOpened && cursor.moveToNext()) {
                foundOpened = cursor.getLong(idColumn) == folder.openedMediaStoreId
            }
            // A file MediaStore doesn't list as audio has no place in the folder: all of it follows.
            if (!foundOpened) cursor.moveToPosition(-1)
            while (songsByMediaStoreId.size < MAX_FOLLOWING_SONGS && cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                songsByMediaStoreId[id] = cursor.folderSong(id)
            }
        }
        val librarySongs = musicRepository.getSongsByIdsOnce(songsByMediaStoreId.keys.map(Long::toString))
            .associateBy { it.id }
        songsByMediaStoreId.map { (id, song) ->
            librarySongs[id.toString()]
                ?: song.copy(albumArtUriString = LocalArtworkUri.buildSongUriForFile(id, song.path))
        }
    }

    /**
     * Deletes the oldest copies of opened files beyond the limits, except those of [playing] and of
     * the saved queue.
     */
    suspend fun deleteOldCopies(playing: Song) = withContext(Dispatchers.IO) {
        val saved = userPreferencesRepository.getPlaybackQueueSnapshotOnce()?.items.orEmpty()
        val inUse = (saved.flatMap { listOf(it.uri, it.artworkUri) } + playing.contentUriString + playing.albumArtUriString)
            .mapNotNullTo(HashSet()) { it?.substringBefore('?')?.substringAfterLast('/') }

        for (directory in listOf(AUDIO_DIRECTORY, ARTWORK_DIRECTORY)) {
            var count = 0
            var bytes = 0L
            File(context.cacheDir, directory).listFiles().orEmpty()
                .sortedByDescending { it.lastModified() }
                .forEach { file ->
                    count++
                    bytes += file.length()
                    val isBeyondLimits = count > MAX_EXTERNAL_COPIES || bytes > MAX_EXTERNAL_COPY_BYTES
                    if (isBeyondLimits && file.name !in inUse) file.delete()
                }
        }
    }

    /** The MediaStore item of the file at [uri], which can also be a document of the system's file picker. */
    private fun mediaStoreItemOf(uri: Uri): Uri? {
        val item = if (DocumentsContract.isDocumentUri(context, uri)) {
            // Throws for documents of any provider but the system's own.
            runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
        } else {
            uri
        }
        return item?.takeIf { mediaStoreIdOf(it.toString()) != null }
    }

    private fun readRow(uri: Uri): ExternalFileRow? = try {
        context.contentResolver.query(uri, FILE_COLUMNS, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            ExternalFileRow(
                // Other providers have ids of their own in the same column, or leave it empty.
                mediaStoreId = mediaStoreIdOf(uri.toString()),
                displayName = cursor.text(MediaStore.Audio.Media.DISPLAY_NAME),
                title = cursor.text(MediaStore.Audio.Media.TITLE),
                artist = cursor.text(MediaStore.Audio.Media.ARTIST),
                album = cursor.text(MediaStore.Audio.Media.ALBUM),
                durationMs = cursor.long(MediaStore.Audio.Media.DURATION),
                dateAddedSeconds = cursor.long(MediaStore.Audio.Media.DATE_ADDED),
                path = cursor.string(MediaStore.Audio.Media.DATA),
                bucketId = cursor.long(MediaStore.Audio.Media.BUCKET_ID)
            )
        }
    } catch (error: Exception) {
        Timber.w(error, "Could not query %s", uri)
        null
    }

    private suspend fun librarySong(mediaStoreId: Long?, path: String): Song? =
        mediaStoreId?.let { musicRepository.getSongsByIdsOnce(listOf(it.toString())).firstOrNull() }
            ?: musicRepository.getSongByPath(path)

    private fun songFrom(file: File, uri: Uri, row: ExternalFileRow?): Song {
        val tags = AudioMetadataReader.read(file)
        return Song(
            id = SongSource.EXTERNAL_ID_PREFIX + (row?.mediaStoreId?.let(::mediaStoreAudioUri) ?: uri.toString()),
            title = tags?.title ?: row?.title ?: row?.displayName ?: "Unknown Title",
            artist = tags?.artist ?: row?.artist ?: "Unknown Artist",
            artistId = -1,
            album = tags?.album ?: row?.album ?: "Unknown Album",
            albumId = -1,
            albumArtist = tags?.albumArtist,
            path = file.path,
            contentUriString = Uri.fromFile(file).toString(),
            albumArtUriString = tags?.artwork?.let { saveArtwork(uri, it) },
            duration = row?.durationMs?.takeIf { it > 0L } ?: tags?.durationMs ?: 0L,
            genre = tags?.genre,
            trackNumber = tags?.trackNumber ?: 0,
            isExplicit = tags?.isExplicit ?: false,
            year = tags?.year ?: 0,
            dateAdded = row?.dateAddedSeconds ?: (System.currentTimeMillis() / 1000),
            mimeType = context.contentResolver.getType(uri) ?: "audio/*",
            bitrate = tags?.bitrate,
            sampleRate = tags?.sampleRate
        )
    }

    private fun Cursor.folderSong(mediaStoreId: Long): Song {
        val contentUri = mediaStoreAudioUri(mediaStoreId)
        return Song(
            id = SongSource.EXTERNAL_ID_PREFIX + contentUri,
            title = text(MediaStore.Audio.Media.TITLE) ?: text(MediaStore.Audio.Media.DISPLAY_NAME) ?: "Unknown Title",
            artist = text(MediaStore.Audio.Media.ARTIST) ?: "Unknown Artist",
            artistId = -1,
            album = text(MediaStore.Audio.Media.ALBUM) ?: "Unknown Album",
            albumId = -1,
            path = string(MediaStore.Audio.Media.DATA).orEmpty(),
            contentUriString = contentUri,
            albumArtUriString = null,
            duration = long(MediaStore.Audio.Media.DURATION) ?: 0L,
            // MediaStore puts the disc number in front of the last three digits.
            trackNumber = ((long(MediaStore.Audio.Media.TRACK) ?: 0L) % 1000).toInt(),
            year = long(MediaStore.Audio.Media.YEAR)?.toInt() ?: 0,
            dateAdded = long(MediaStore.Audio.Media.DATE_ADDED) ?: 0L,
            mimeType = string(MediaStore.Audio.Media.MIME_TYPE),
            bitrate = null,
            sampleRate = null
        )
    }

    /**
     * Copies the file at [uri], because the permission to read it can end while it is still queued.
     * The copy gets its name once it is complete.
     */
    private suspend fun copyForPlayback(uri: Uri): File? {
        try {
            val directory = File(context.cacheDir, AUDIO_DIRECTORY).apply { mkdirs() }
            val partial = File.createTempFile("audio_", ".part", directory)
            try {
                val source = context.contentResolver.openInputStream(uri) ?: return null
                source.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(COPY_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                val copy = File(directory, "audio_${fileKey(uri)}${resolveAudioFileExtension(context, uri)}")
                return copy.takeIf { partial.length() > 0L && partial.renameTo(it) }
            } finally {
                partial.delete()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.w(error, "Could not copy %s", uri)
            return null
        }
    }

    private fun saveArtwork(uri: Uri, artwork: AudioMetadataArtwork): String? = try {
        val directory = File(context.cacheDir, ARTWORK_DIRECTORY).apply { mkdirs() }
        val extension = imageExtensionFromMimeType(artwork.mimeType) ?: "jpg"
        val file = File(directory, "art_${fileKey(uri)}.$extension")
        file.writeBytes(artwork.bytes)
        Uri.fromFile(file).toString()
    } catch (error: Exception) {
        Timber.w(error, "Could not save the cover of %s", uri)
        null
    }

    private fun fileKey(uri: Uri): String = UUID.nameUUIDFromBytes(uri.toString().toByteArray()).toString()

    private fun Cursor.string(column: String): String? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getString(index)
    }

    private fun Cursor.long(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getLong(index)
    }

    /** Text to show, or null for the placeholder MediaStore has in place of a missing tag. */
    private fun Cursor.text(column: String): String? =
        string(column).normalizeMetadataText()?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }

    private companion object {
        val FILE_COLUMNS = arrayOf(
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.BUCKET_ID
        )
        val FOLDER_COLUMNS = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATA
        )
    }
}
