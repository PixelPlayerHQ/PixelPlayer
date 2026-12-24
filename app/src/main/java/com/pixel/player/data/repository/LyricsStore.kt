package com.pixel.player.data.repository

import com.pixel.player.data.database.LyricsDao
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsLookupEntity
import com.pixel.player.data.database.lookupAfterReset
import com.pixel.player.data.database.lyricsToKeep

/**
 * The saved lyrics of each song and what lookups remember about it, by song id. Library songs are
 * kept in the database and files opened from other apps in [openedFiles]. The rest, such as a
 * stream picked from a server search, have no lasting identity to save lyrics under and are only
 * kept for the session. The same rules hold for all of them.
 */
internal class LyricsStore(private val dao: LyricsDao, private val openedFiles: OpenedFileLyrics) {

    internal data class SessionEntry(val lyrics: LyricsEntity? = null, val lookup: LyricsLookupEntity? = null)

    /** Guarded by itself. The songs used longest ago make room for new ones. */
    private val session = object : LinkedHashMap<String, SessionEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SessionEntry>?): Boolean =
            size > MAX_SESSION_SONGS
    }

    suspend fun lyrics(songId: String): LyricsEntity? {
        val libraryId = songId.toLongOrNull() ?: return sessionEntry(songId).lyrics
        return dao.getLyrics(libraryId)
    }

    suspend fun lookup(songId: String): LyricsLookupEntity? {
        val libraryId = songId.toLongOrNull() ?: return sessionEntry(songId).lookup
        return dao.getLookup(libraryId)
    }

    /**
     * Saves lyrics an automatic source found and returns the ones the song has now: those the user
     * chose stay. Null when the user has reset this very text.
     */
    suspend fun saveAutomatic(songId: String, content: String, isSynced: Boolean, origin: String): LyricsEntity? {
        val libraryId = songId.toLongOrNull()
        val found = LyricsEntity(libraryId ?: SESSION_ROW_ID, content, isSynced, origin)
        if (libraryId != null) return dao.insertAutomatic(found)
        return synchronized(session) {
            val entry = sessionEntry(songId)
            lyricsToKeep(found, entry.lyrics, entry.lookup)
                ?.also { kept -> keep(songId, entry.copy(lyrics = kept)) }
        }
    }

    /** Saves lyrics the user chose and forgets what lookups remembered. */
    suspend fun saveUserChoice(songId: String, content: String, isSynced: Boolean, origin: String) {
        val libraryId = songId.toLongOrNull()
        val chosen = LyricsEntity(libraryId ?: SESSION_ROW_ID, content, isSynced, origin)
        if (libraryId != null) {
            dao.insertUserChoice(chosen)
        } else {
            keep(songId, SessionEntry(lyrics = chosen))
        }
    }

    /** Remembers that a search for [query] found nothing just now. */
    suspend fun rememberMiss(songId: String, query: String) {
        val missedAt = System.currentTimeMillis()
        val libraryId = songId.toLongOrNull()
        if (libraryId != null) {
            dao.rememberMiss(libraryId, query, missedAt)
        } else {
            synchronized(session) {
                val entry = sessionEntry(songId)
                val lookup = entry.lookup ?: LyricsLookupEntity(SESSION_ROW_ID)
                keep(songId, entry.copy(lookup = lookup.copy(missedQuery = query, missedAt = missedAt)))
            }
        }
    }

    /** Forgets the song's lyrics; an automatic lookup won't bring back what came from LRCLIB. */
    suspend fun reset(songId: String) {
        val libraryId = songId.toLongOrNull()
        if (libraryId != null) {
            dao.resetLyrics(libraryId)
        } else {
            synchronized(session) {
                val entry = sessionEntry(songId)
                keep(songId, SessionEntry(lookup = lookupAfterReset(SESSION_ROW_ID, entry.lookup, entry.lyrics)))
            }
        }
    }

    suspend fun clear() {
        synchronized(session) {
            session.clear()
            openedFiles.clear()
        }
        dao.deleteAllLookups()
        dao.deleteAll()
    }

    private fun sessionEntry(songId: String): SessionEntry = synchronized(session) {
        session.getOrPut(songId) { openedFiles.read(songId) ?: SessionEntry() }
    }

    private fun keep(songId: String, entry: SessionEntry): Unit = synchronized(session) {
        session[songId] = entry
        openedFiles.write(songId, entry)
    }

    internal companion object {
        private const val MAX_SESSION_SONGS = 100

        /** The row id of entries outside the database, which are looked up by their text id instead. */
        const val SESSION_ROW_ID = 0L
    }
}
