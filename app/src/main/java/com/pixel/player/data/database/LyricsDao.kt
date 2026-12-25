package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface LyricsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(lyrics: LyricsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(lyrics: List<LyricsEntity>)

    @Query("SELECT * FROM lyrics WHERE songId = :songId")
    suspend fun getLyrics(songId: Long): LyricsEntity?

    @Query("DELETE FROM lyrics WHERE songId = :songId")
    suspend fun deleteLyrics(songId: Long)

    @Query("DELETE FROM lyrics")
    suspend fun deleteAll()

    /** Up to [limit] rows by song id, from after [songId]: all lyrics at once can fill the memory. */
    @Query("SELECT * FROM lyrics WHERE songId > :songId ORDER BY songId LIMIT :limit")
    suspend fun getPageAfter(songId: Long, limit: Int): List<LyricsEntity>

    @Query("SELECT songId FROM lyrics")
    suspend fun getAllSongIds(): List<Long>

    @Query("SELECT songId, source, fileModifiedAt FROM lyrics WHERE songId IN (:songIds)")
    suspend fun getSavedLyricsInfo(songIds: List<Long>): List<SavedLyricsInfo>

    /** The lyrics the library scan read from the song's tag, whatever is saved for it here. */
    @Query("SELECT lyrics FROM songs WHERE id = :songId")
    suspend fun getScannedTagLyrics(songId: Long): String?

    /**
     * Saves [lyrics] an automatic source found, unless the user has chosen lyrics for the song or
     * reset these. Returns what [lyricsToKeep] decides, as of this transaction.
     */
    @Transaction
    suspend fun insertAutomatic(lyrics: LyricsEntity): LyricsEntity? {
        val kept = lyricsToKeep(lyrics, getLyrics(lyrics.songId), getLookup(lyrics.songId))
        if (kept === lyrics) insert(lyrics)
        return kept
    }

    /** Saves [lyrics] the user chose and forgets what automatic lookups remembered about the song. */
    @Transaction
    suspend fun insertUserChoice(lyrics: LyricsEntity) {
        insert(lyrics)
        deleteLookup(lyrics.songId)
    }

    /** Remembers that an automatic search for [query] found nothing. */
    @Transaction
    suspend fun rememberMiss(songId: Long, query: String, missedAt: Long) {
        val lookup = getLookup(songId) ?: LyricsLookupEntity(songId)
        insertLookup(lookup.copy(missedQuery = query, missedAt = missedAt))
    }

    /** Deletes the song's lyrics and keeps automatic lookups from bringing back what came from LRCLIB. */
    @Transaction
    suspend fun resetLyrics(songId: Long) {
        val lookup = lookupAfterReset(songId, getLookup(songId), getLyrics(songId))
        if (lookup == null) deleteLookup(songId) else insertLookup(lookup)
        deleteLyrics(songId)
    }

    @Query("SELECT * FROM lyrics_lookups WHERE songId = :songId")
    suspend fun getLookup(songId: Long): LyricsLookupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLookup(lookup: LyricsLookupEntity)

    @Query("DELETE FROM lyrics_lookups WHERE songId = :songId")
    suspend fun deleteLookup(songId: Long)

    @Query("DELETE FROM lyrics_lookups")
    suspend fun deleteAllLookups()
}

/** Where a song's saved lyrics came from, without their text. */
data class SavedLyricsInfo(val songId: Long, val source: String?, val fileModifiedAt: Long?)
