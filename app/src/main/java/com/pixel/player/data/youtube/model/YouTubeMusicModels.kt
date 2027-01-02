package com.pixel.player.data.youtube.model

import androidx.compose.runtime.Immutable
import com.pixel.player.data.youtube.account.AccountMark

/** An artist credit. [browseId] is null for a name YouTube Music has no page for. */
@Immutable
data class YouTubeArtistRef(val name: String, val browseId: String? = null)

@Immutable
data class YouTubeAlbumRef(
    val title: String,
    val browseId: String,
    /** Who the album is by, which only its own page tells. The artists of a track can be others. */
    val artist: String? = null,
)

/** Something a shelf or a search result shows. */
@Immutable
sealed interface YouTubeItem {
    /** Unique among the items of its kind. */
    val id: String
    val title: String
    val thumbnailUrl: String?
}

@Immutable
data class YouTubeTrack(
    val videoId: String,
    override val title: String,
    val artists: List<YouTubeArtistRef>,
    val album: YouTubeAlbumRef? = null,
    /** 0 while the page that listed the track did not tell. */
    val durationMs: Long = 0L,
    override val thumbnailUrl: String? = null,
    val isExplicit: Boolean = false,
    /** A music video instead of the album's recording. */
    val isVideo: Boolean = false,
    /** Place on its album; 0 outside of one. */
    val trackNumber: Int = 0,
) : YouTubeItem {
    override val id: String get() = videoId
    val artistCredit: String get() = artists.joinToString(", ") { it.name }
}

@Immutable
data class YouTubeAlbum(
    val browseId: String,
    override val title: String,
    val artists: List<YouTubeArtistRef> = emptyList(),
    /** As YouTube Music writes it in the requested language, such as "Album", "EP" or "Single". */
    val typeLabel: String? = null,
    val year: Int? = null,
    override val thumbnailUrl: String? = null,
    val isExplicit: Boolean = false,
) : YouTubeItem {
    override val id: String get() = browseId
}

@Immutable
data class YouTubeArtist(
    val browseId: String,
    override val title: String,
    /** Such as the number of listeners, in the requested language. */
    val subtitle: String? = null,
    override val thumbnailUrl: String? = null,
) : YouTubeItem {
    override val id: String get() = browseId
}

/** [browseId] starts with `VL`. */
@Immutable
data class YouTubePlaylist(
    val browseId: String,
    override val title: String,
    val subtitle: String? = null,
    override val thumbnailUrl: String? = null,
) : YouTubeItem {
    override val id: String get() = browseId
}

/** A page to open: a mood, a chart or everything behind a shelf's "More". */
@Immutable
data class YouTubeBrowseTarget(val browseId: String, val params: String? = null) {
    /** Comes from the recommendations of an account, and opens only with one. */
    val isPersonal: Boolean get() = AccountMark.read(browseId) != null
}

@Immutable
data class YouTubeShelf(
    val title: String,
    val items: List<YouTubeItem>,
    val more: YouTubeBrowseTarget? = null,
)

/** A mood or genre. [colorArgb] is the stripe YouTube Music gives it. */
@Immutable
data class YouTubeMood(val title: String, val target: YouTubeBrowseTarget, val colorArgb: Int?)

/** One page of shelves. [continuation] fetches the next one. */
@Immutable
data class YouTubeFeed(val shelves: List<YouTubeShelf>, val continuation: String? = null)

enum class YouTubeSearchFilter { ALL, SONGS, ALBUMS, ARTISTS, PLAYLISTS }

/**
 * [topResult] is set only for [YouTubeSearchFilter.ALL]. With that filter [items] holds every kind
 * in YouTube Music's order, otherwise only the one that was asked for.
 */
@Immutable
data class YouTubeSearchPage(
    val topResult: YouTubeItem? = null,
    val items: List<YouTubeItem>,
    val continuation: String? = null,
)

/** An album or a playlist with its tracks. */
@Immutable
data class YouTubeCollectionPage(
    /** A [YouTubeAlbum] or a [YouTubePlaylist]. */
    val header: YouTubeItem,
    val description: String? = null,
    val tracks: List<YouTubeTrack>,
    /** Further tracks of a long playlist. */
    val continuation: String? = null,
    /** Other versions, or more by the artist. */
    val shelves: List<YouTubeShelf> = emptyList(),
) {
    /** What the tracks of an album have in common, also those of its further pages. Null for a playlist. */
    fun albumRef(): YouTubeAlbumRef? = (header as? YouTubeAlbum)?.let { album ->
        YouTubeAlbumRef(album.title, album.browseId, album.artists.joinToString { it.name }.ifBlank { null })
    }
}

@Immutable
data class YouTubeTrackPage(val tracks: List<YouTubeTrack>, val continuation: String? = null)

@Immutable
data class YouTubeArtistPage(
    val artist: YouTubeArtist,
    val description: String? = null,
    val topTracks: List<YouTubeTrack>,
    /** All songs of the artist, a playlist. */
    val allTracks: YouTubeBrowseTarget? = null,
    /** Albums, singles, similar artists and so on. */
    val shelves: List<YouTubeShelf> = emptyList(),
)
