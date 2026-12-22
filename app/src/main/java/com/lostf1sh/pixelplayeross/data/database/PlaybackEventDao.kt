package com.lostf1sh.pixelplayeross.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

data class PlaybackHistoryRow(
    val songId: String,
    val timestamp: Long
)

@Dao
interface PlaybackEventDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: PlaybackEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<PlaybackEventEntity>)

    @Query("SELECT * FROM playback_events ORDER BY timestamp ASC, id ASC")
    suspend fun getAllOrdered(): List<PlaybackEventEntity>

    @Query("SELECT DISTINCT song_id FROM playback_events")
    suspend fun getDistinctSongIds(): List<String>

    @Query("SELECT song_id AS songId, timestamp FROM playback_events ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentHistory(limit: Int): List<PlaybackHistoryRow>

    @Query("SELECT COUNT(*) FROM playback_events")
    suspend fun count(): Int

    @Query("DELETE FROM playback_events WHERE end_timestamp < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query("DELETE FROM playback_events")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(events: List<PlaybackEventEntity>) {
        deleteAll()
        if (events.isNotEmpty()) {
            events.chunked(500).forEach { chunk -> insertAll(chunk) }
        }
    }
}
