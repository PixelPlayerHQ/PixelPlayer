package com.lostf1sh.pixelplayeross.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persisted listening history event stored in SQLite WAL instead of rewriting the full
 * `playback_history.json` file with Gson on every single song play.
 */
@Entity(
    tableName = "playback_events",
    indices = [
        Index(value = ["end_timestamp"]),
        Index(value = ["timestamp"]),
        Index(value = ["song_id", "end_timestamp"])
    ]
)
data class PlaybackEventEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "song_id")
    val songId: String,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long,
    @ColumnInfo(name = "start_timestamp")
    val startTimestamp: Long,
    @ColumnInfo(name = "end_timestamp")
    val endTimestamp: Long
)
