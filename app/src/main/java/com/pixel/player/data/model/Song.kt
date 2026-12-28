package com.pixel.player.data.model

import android.os.Parcelable
import androidx.compose.runtime.Immutable
import kotlinx.parcelize.Parcelize
import com.pixel.player.utils.formatArtistCredit

@Immutable
@Parcelize
data class Song(
    val id: String,
    val title: String,
    /**
     * Original artist credit. Some older or remote sources supply only the primary
     * artist; [displayArtist] adds any missing credits from [artists].
     */
    val artist: String,
    val artistId: Long,
    val artists: List<ArtistRef> = emptyList(),
    val album: String,
    val albumId: Long,
    val albumArtist: String? = null,
    val path: String,
    val contentUriString: String,
    val albumArtUriString: String?,
    val duration: Long,
    val genre: String? = null,
    val lyrics: String? = null,
    val isFavorite: Boolean = false,
    val trackNumber: Int = 0,
    val discNumber: Int? = null,
    /** Whether the file's tags or the server mark the song as explicit. */
    val isExplicit: Boolean = false,
    val year: Int = 0,
    val dateAdded: Long = 0,
    val dateModified: Long = 0,
    val mimeType: String?,
    val bitrate: Int?,
    val sampleRate: Int?,
    val navidromeId: String? = null,
    val jellyfinId: String? = null,
    /**
     * Window of a CUE sheet track inside [path]: playback starts at [cueStartMs] and ends at
     * [cueEndMs]. Both null for every ordinary song.
     */
    val cueStartMs: Long? = null,
    val cueEndMs: Long? = null,
) : Parcelable {
    /** Whether this song is one track of a CUE sheet mapped onto a single album image. */
    val isCueTrack: Boolean
        get() = cueStartMs != null && cueEndMs != null

    /**
     * Returns the display string for artists.
     * Preserves the original credit and adds guests extracted during sync.
     * Artist page membership is independent of this display string.
     */
    val displayArtist: String
        get() = formatArtistCredit(artist, artists.sortedByDescending { it.isPrimary }.map { it.name })

    /**
     * Returns the primary artist from the artists list,
     * or creates one from the legacy artist field.
     */
    val primaryArtist: ArtistRef
        get() = artists.find { it.isPrimary }
            ?: artists.firstOrNull()
            ?: ArtistRef(id = artistId, name = artist, isPrimary = true)

    companion object {
        fun emptySong(): Song {
            return Song(
                id = "-1",
                title = "",
                artist = "",
                artistId = -1L,
                artists = emptyList(),
                album = "",
                albumId = -1L,
                albumArtist = null,
                path = "",
                contentUriString = "",
                albumArtUriString = null,
                duration = 0L,
                genre = null,
                lyrics = null,
                isFavorite = false,
                trackNumber = 0,
                discNumber = null,
                year = 0,
                dateAdded = 0,
                dateModified = 0,
                mimeType = "-",
                bitrate = 0,
                sampleRate = 0,
                navidromeId = null,
                jellyfinId = null
            )
        }
    }
}
