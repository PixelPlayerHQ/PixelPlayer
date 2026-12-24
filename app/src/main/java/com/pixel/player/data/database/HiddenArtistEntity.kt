package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

/**
 * An artist of songs that left the library but can return, which is why the artist's custom image
 * is kept. The songs' own artist links are gone, and their credit text doesn't name every artist.
 *
 * [owner] is the song id for a local song, see [RemovedSongEntity], and the start of the song URIs
 * for a server account that is switched off.
 */
@Entity(
    tableName = "hidden_artists",
    primaryKeys = ["owner", "artist_id"],
    indices = [Index(value = ["artist_id"])]
)
data class HiddenArtistEntity(
    @ColumnInfo(name = "owner") val owner: String,
    @ColumnInfo(name = "artist_id") val artistId: Long
)
