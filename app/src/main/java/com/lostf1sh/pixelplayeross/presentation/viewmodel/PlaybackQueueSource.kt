package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.compose.runtime.Immutable

/**
 * The library page a queue was started from, recorded when playback starts so the player's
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
}
