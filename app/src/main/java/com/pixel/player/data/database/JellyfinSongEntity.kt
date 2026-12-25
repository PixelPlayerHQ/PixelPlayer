package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pixel.player.data.jellyfin.model.JellyfinSong
import com.pixel.player.data.model.Song
import com.pixel.player.data.stream.CloudMusicUtils

@Entity(
    tableName = "jellyfin_songs",
    indices = [
        Index(value = ["jellyfin_id"]),
        Index(value = ["playlist_id", "date_added"]),
        Index(value = ["date_added"])
    ]
)
data class JellyfinSongEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "jellyfin_id") val jellyfinId: String,
    @ColumnInfo(name = "playlist_id") val playlistId: String,
    val title: String,
    val artist: String,
    @ColumnInfo(name = "artist_id") val artistId: String?,
    @ColumnInfo(name = "album_artist") val albumArtist: String? = null,
    val album: String,
    @ColumnInfo(name = "album_id") val albumId: String?,
    val duration: Long,
    @ColumnInfo(name = "track_number") val trackNumber: Int,
    @ColumnInfo(name = "disc_number") val discNumber: Int,
    val year: Int,
    val genre: String?,
    val bitRate: Int?,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    val path: String,
    @ColumnInfo(name = "date_added") val dateAdded: Long,
    @ColumnInfo(name = "replay_gain_track_db") val replayGainTrackDb: Float? = null,
    @ColumnInfo(name = "replay_gain_album_db") val replayGainAlbumDb: Float? = null
)

fun JellyfinSongEntity.toSong(): Song {
    return Song(
        id = "jellyfin_$id",
        title = title,
        artist = artist,
        artistId = -1L,
        album = album,
        albumId = -1L,
        path = path,
        contentUriString = "jellyfin://$jellyfinId",
        albumArtUriString = "jellyfin_cover://$jellyfinId",
        duration = duration,
        genre = genre,
        mimeType = mimeType,
        bitrate = bitRate?.let { it * 1000 },
        sampleRate = null,
        year = year,
        trackNumber = trackNumber,
        discNumber = CloudMusicUtils.normalizeDiscNumber(discNumber),
        dateAdded = dateAdded,
        isFavorite = false
    )
}

fun JellyfinSong.toEntity(playlistId: String): JellyfinSongEntity {
    return JellyfinSongEntity(
        id = "${playlistId}_$id",
        jellyfinId = id,
        playlistId = playlistId,
        title = title,
        artist = artist,
        artistId = artistId,
        albumArtist = albumArtist,
        album = album,
        albumId = albumId,
        duration = duration,
        trackNumber = trackNumber,
        discNumber = discNumber,
        year = year,
        genre = genre,
        bitRate = bitRate,
        mimeType = resolvedMimeType,
        path = path,
        dateAdded = dateAdded.takeIf { it > 0L } ?: System.currentTimeMillis(),
        replayGainTrackDb = replayGainTrackDb,
        replayGainAlbumDb = replayGainAlbumDb
    )
}
