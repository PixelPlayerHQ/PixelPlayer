package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeCoverUri
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.navidrome.model.NavidromeSong
import com.pixel.player.data.stream.CloudMusicUtils

/**
 * Represents a song cached from a Navidrome/Subsonic server.
 *
 * @property accountId The account the row was synced from ([com.pixel.player.data.navidrome.NavidromeAccountKey.accountId])
 * @property id The composite ID (playlistId_songId), unique within the account
 * @property navidromeId The unique song ID from the Subsonic server
 * @property playlistId The ID of the playlist this song belongs to
 * @property title The song title
 * @property artist The artist name
 * @property artistId The artist ID on the server (optional)
 * @property album The album name
 * @property albumId The album ID on the server (optional)
 * @property coverArtId The cover art ID used to construct the cover art URL
 * @property duration The duration in milliseconds
 * @property trackNumber The track number
 * @property discNumber The disc number
 * @property isExplicit Whether the server marks the song as explicit
 * @property year The release year
 * @property genre The genre
 * @property bitRate The bitrate in kbps
 * @property mimeType The MIME type
 * @property suffix The file suffix (mp3, flac, etc.)
 * @property path The file path on the server
 * @property dateAdded When the song was added to the server library (epoch millis), falling back
 * to the time it was cached when the server does not report it
 * @property replayGainTrackDb The track gain the server read from the file, null when it has none
 * @property replayGainAlbumDb The album gain the server read from the file, null when it has none
 */
@Entity(
    tableName = "navidrome_songs",
    primaryKeys = ["account_id", "id"],
    indices = [
        Index(value = ["account_id", "navidrome_id"]),
        Index(value = ["account_id", "playlist_id", "date_added"]),
        Index(value = ["date_added"])
    ]
)
data class NavidromeSongEntity(
    @ColumnInfo(name = "account_id") val accountId: String,
    val id: String,
    @ColumnInfo(name = "navidrome_id") val navidromeId: String,
    @ColumnInfo(name = "playlist_id") val playlistId: String,
    val title: String,
    val artist: String,
    @ColumnInfo(name = "artist_id") val artistId: String?,
    @ColumnInfo(name = "album_artist") val albumArtist: String? = null,
    val album: String,
    @ColumnInfo(name = "album_id") val albumId: String?,
    @ColumnInfo(name = "cover_art_id") val coverArtId: String?,
    val duration: Long,
    @ColumnInfo(name = "track_number") val trackNumber: Int,
    @ColumnInfo(name = "disc_number") val discNumber: Int,
    @ColumnInfo(name = "is_explicit", defaultValue = "0") val isExplicit: Boolean = false,
    val year: Int,
    val genre: String?,
    val bitRate: Int?,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    val suffix: String?,
    val path: String,
    @ColumnInfo(name = "date_added") val dateAdded: Long,
    @ColumnInfo(name = "replay_gain_track_db") val replayGainTrackDb: Float? = null,
    @ColumnInfo(name = "replay_gain_album_db") val replayGainAlbumDb: Float? = null
)

/**
 * Convert a [NavidromeSongEntity] to the app's [Song] data model.
 */
fun NavidromeSongEntity.toSong(): Song {
    return Song(
        id = "navidrome_$id",
        title = title,
        artist = artist,
        artistId = -1L,
        album = album,
        albumId = -1L,
        path = path,
        contentUriString = NavidromeSongUri.build(accountId, navidromeId),
        albumArtUriString = coverArtId?.let { NavidromeCoverUri.build(accountId, it) },
        duration = duration,
        genre = genre,
        mimeType = mimeType,
        bitrate = bitRate?.let { it * 1000 },
        sampleRate = null,
        year = year,
        trackNumber = trackNumber,
        discNumber = CloudMusicUtils.normalizeDiscNumber(discNumber),
        isExplicit = isExplicit,
        dateAdded = dateAdded,
        isFavorite = false,
        navidromeId = navidromeId
    )
}

/**
 * Convert a [NavidromeSong] to a [NavidromeSongEntity] for database storage.
 */
fun NavidromeSong.toEntity(
    accountId: String,
    playlistId: String,
    nowMs: Long = System.currentTimeMillis()
): NavidromeSongEntity {
    return NavidromeSongEntity(
        accountId = accountId,
        id = "${playlistId}_$id",
        navidromeId = id,
        playlistId = playlistId,
        title = title,
        artist = artist,
        artistId = artistId,
        albumArtist = albumArtist,
        album = album,
        albumId = albumId,
        coverArtId = coverArt,
        duration = duration,
        trackNumber = trackNumber,
        discNumber = discNumber,
        isExplicit = isExplicit,
        year = year,
        genre = genre,
        bitRate = bitRate,
        mimeType = resolvedMimeType,
        suffix = suffix,
        path = path,
        dateAdded = dateAddedOr(nowMs),
        // The fallback gain stands in for a missing track gain only while there is no album gain either.
        replayGainTrackDb = replayGain?.run { trackGain ?: fallbackGain.takeIf { albumGain == null } },
        replayGainAlbumDb = replayGain?.albumGain
    )
}
