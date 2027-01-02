package com.pixel.player.presentation.viewmodel

import androidx.compose.runtime.Immutable

/** What the playing queue is called, and the page it was started from. */
@Immutable
data class QueueOrigin(
    /** Empty for a queue nobody named; the player then recognises it by its songs. */
    val name: String = "",
    /** The page the player links back to. */
    val source: PlaybackQueueSource? = null
)

/**
 * The page a queue was started from, recorded when playback starts so the player's
 * "Playing from" header can lead back to it.
 */
@Immutable
sealed interface PlaybackQueueSource {
    data class Playlist(val playlistId: String) : PlaybackQueueSource

    /** [songIdHint] lets navigation re-resolve the indexed album when the id came from a song. */
    data class Album(val albumId: Long, val songIdHint: String? = null) : PlaybackQueueSource

    data class Artist(val artistId: Long) : PlaybackQueueSource

    /** [genreName] is the decoded genre route id. */
    data class Genre(val genreName: String) : PlaybackQueueSource

    data class Folder(val path: String) : PlaybackQueueSource

    /** An album or playlist of YouTube Music. */
    data class YouTubeCollection(val browseId: String) : PlaybackQueueSource

    data class YouTubeArtist(val browseId: String) : PlaybackQueueSource
}
