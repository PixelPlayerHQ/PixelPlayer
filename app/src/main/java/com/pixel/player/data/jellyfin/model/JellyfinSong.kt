package com.pixel.player.data.jellyfin.model

import android.os.Parcelable
import androidx.compose.runtime.Immutable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

@Immutable
@Parcelize
@Serializable
data class JellyfinSong(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val albumArtist: String? = null,
    val album: String,
    val albumId: String? = null,
    val duration: Long,
    val trackNumber: Int = 0,
    val discNumber: Int = 0,
    val year: Int = 0,
    val genre: String? = null,
    val bitRate: Int? = null,
    val contentType: String? = null,
    val path: String = "",
    val size: Long? = null,
    val playCount: Int = 0,
    val isFavorite: Boolean = false,
    val dateAdded: Long = 0L,
    /** The server's `Artists`, one entry per artist; [artist] joins them for display. */
    val artists: List<String> = emptyList(),
    /** The server's `AlbumArtists` names, one entry per artist. */
    val albumArtists: List<String> = emptyList(),
    /** Gain to the ReplayGain level, from the file's tags or the server's loudness scan. */
    val replayGainTrackDb: Float? = null,
    /** The same for the whole album; only newer servers report it. */
    val replayGainAlbumDb: Float? = null
) : Parcelable {
    companion object {
        fun empty() = JellyfinSong(
            id = "",
            title = "",
            artist = "",
            artistId = null,
            albumArtist = null,
            album = "",
            albumId = null,
            duration = 0L,
            trackNumber = 0,
            discNumber = 0,
            year = 0,
            genre = null,
            bitRate = null,
            contentType = null,
            path = "",
            size = null,
            playCount = 0
        )
    }

    val resolvedMimeType: String
        get() = when {
            contentType != null -> contentType
            else -> "audio/mpeg"
        }
}
