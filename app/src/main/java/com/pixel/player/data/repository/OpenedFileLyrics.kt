package com.pixel.player.data.repository

import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsLookupEntity
import com.pixel.player.data.model.SongSource
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import timber.log.Timber

/**
 * What [LyricsStore] keeps about files opened from other apps, one JSON file per song in
 * [directory]. Their ids are the addresses they were opened from, which the library's tables have
 * no place for. The songs saved longest ago make room for new ones.
 */
internal class OpenedFileLyrics(private val directory: () -> File) {

    @Serializable
    private class SavedSong(
        val content: String? = null,
        val isSynced: Boolean = false,
        val source: String? = null,
        val missedQuery: String? = null,
        val missedAt: Long = 0L,
        val rejectedContent: String = ""
    )

    fun read(songId: String): LyricsStore.SessionEntry? {
        val file = fileOf(songId)?.takeIf(File::exists) ?: return null
        val saved = try {
            json.decodeFromString<SavedSong>(file.readText())
        } catch (e: IOException) {
            Timber.w(e, "Could not read the lyrics of an opened file")
            return null
        } catch (e: SerializationException) {
            Timber.w(e, "The saved lyrics of an opened file are damaged")
            return null
        }
        return LyricsStore.SessionEntry(
            lyrics = saved.content?.let {
                LyricsEntity(LyricsStore.SESSION_ROW_ID, it, saved.isSynced, saved.source)
            },
            lookup = LyricsLookupEntity(
                LyricsStore.SESSION_ROW_ID, saved.missedQuery, saved.missedAt, saved.rejectedContent
            ).takeIf { it.missedQuery != null || it.rejectedContent.isNotEmpty() }
        )
    }

    fun write(songId: String, entry: LyricsStore.SessionEntry) {
        val file = fileOf(songId) ?: return
        val saved = SavedSong(
            content = entry.lyrics?.content,
            isSynced = entry.lyrics?.isSynced == true,
            source = entry.lyrics?.source,
            missedQuery = entry.lookup?.missedQuery,
            missedAt = entry.lookup?.missedAt ?: 0L,
            rejectedContent = entry.lookup?.rejectedContent.orEmpty()
        )
        val unfinished = File(file.path + ".tmp")
        try {
            file.parentFile?.mkdirs()
            unfinished.writeText(json.encodeToString(saved))
            if (!unfinished.renameTo(file)) throw IOException("Could not replace ${file.name}")
            file.parentFile?.listFiles().orEmpty()
                .sortedByDescending(File::lastModified)
                .drop(MAX_SONGS)
                .forEach(File::delete)
        } catch (e: IOException) {
            unfinished.delete()
            Timber.w(e, "Could not save the lyrics of an opened file")
        }
    }

    fun clear() {
        directory().deleteRecursively()
    }

    /** Null for songs that are kept elsewhere, or only for the session. */
    private fun fileOf(songId: String): File? {
        if (!songId.startsWith(SongSource.EXTERNAL_ID_PREFIX)) return null
        val name = MessageDigest.getInstance("SHA-256")
            .digest(songId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory(), "$name.json")
    }

    private companion object {
        const val MAX_SONGS = 200
        val json = Json { ignoreUnknownKeys = true }
    }
}
