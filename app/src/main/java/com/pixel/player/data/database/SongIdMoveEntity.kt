package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A local song that got a new id. Written in the transaction that moves its rows, and kept until
 * what is stored outside the database has followed, so a process that dies in between leaves
 * nothing under the old id. Songs that moved together share [batch].
 */
@Entity(tableName = "song_id_moves")
data class SongIdMoveEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0L,
    @ColumnInfo(name = "batch") val batch: String,
    @ColumnInfo(name = "old_id") val oldId: Long,
    @ColumnInfo(name = "new_id") val newId: Long,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "duration") val duration: Long
)
