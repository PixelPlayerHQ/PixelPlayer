package com.pixel.player.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.google.gson.annotations.SerializedName

@Entity(tableName = "lyrics")
data class LyricsEntity(
    @PrimaryKey
    @SerializedName(value = "songId", alternate = ["song_id"])
    val songId: Long,
    @SerializedName("content")
    val content: String,
    @SerializedName(value = "isSynced", alternate = ["is_synced"])
    val isSynced: Boolean = false,
    @SerializedName("source")
    val source: String? = null,
    /** lastModified of the .lrc/.ttml file the content was read from; null for every other source. */
    @SerializedName("fileModifiedAt")
    val fileModifiedAt: Long? = null
)
