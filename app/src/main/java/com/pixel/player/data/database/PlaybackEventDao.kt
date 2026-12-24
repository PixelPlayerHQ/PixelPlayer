package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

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

    /** The plays with listened time between [startMs] and [endMs], also those carried in from before. */
    @Query(
        """
        SELECT * FROM playback_events
        WHERE end_timestamp > :startMs AND start_timestamp < :endMs
        ORDER BY end_timestamp ASC, id ASC
        """
    )
    suspend fun getOverlapping(startMs: Long, endMs: Long): List<PlaybackEventEntity>

    @Query("SELECT DISTINCT song_id FROM playback_events")
    suspend fun getDistinctSongIds(): List<String>

    @Query("SELECT song_id AS songId, timestamp FROM playback_events ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentHistory(limit: Int): List<PlaybackHistoryRow>

    /**
     * The latest play of each song since [sinceMs], newest first. Plays recorded while the device
     * clock was ahead are skipped, compared with the time of each run, so a song still counts with
     * its latest real play. `end_timestamp` always equals `timestamp`; with it, and the unary plus
     * keeping the upper bound off the end_timestamp index, the (song_id, end_timestamp) index
     * answers the query alone.
     */
    @Query(
        """
        SELECT song_id AS songId, MAX(end_timestamp) AS timestamp
        FROM playback_events
        WHERE end_timestamp >= :sinceMs
            AND +end_timestamp <= (strftime('%s', 'now') + 1) * 1000
        GROUP BY song_id
        ORDER BY 2 DESC, 1
        """
    )
    fun observeLastPlays(sinceMs: Long): Flow<List<PlaybackHistoryRow>>

    @Query("SELECT COUNT(*) FROM playback_events")
    suspend fun count(): Int

    @Query("DELETE FROM playback_events")
    suspend fun deleteAll()

    @Query("UPDATE playback_events SET song_id = :toId WHERE song_id = :fromId")
    suspend fun moveSong(fromId: String, toId: String)

    /** One song after the other, so no new id may be one of the old ones. */
    @Transaction
    suspend fun moveSongs(newIdsByOldId: Map<String, String>) {
        newIdsByOldId.forEach { (fromId, toId) -> moveSong(fromId, toId) }
    }

    @Transaction
    suspend fun replaceAll(events: List<PlaybackEventEntity>) {
        deleteAll()
        if (events.isNotEmpty()) {
            events.chunked(500).forEach { chunk -> insertAll(chunk) }
        }
    }
}
