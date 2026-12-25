package com.pixel.player.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * What automatic online lyrics lookup remembers about a song: the last search without a result,
 * and the lyrics the user reset.
 */
@Entity(tableName = "lyrics_lookups")
data class LyricsLookupEntity(
    @PrimaryKey val songId: Long,
    val missedQuery: String? = null,
    val missedAt: Long = 0L,
    val rejectedContent: String = ""
)
