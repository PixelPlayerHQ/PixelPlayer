package com.pixel.player.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class PlaybackQueueItemSnapshot(
    val mediaId: String,
    val uri: String,
    val title: String? = null,
    val artist: String? = null,
    val albumTitle: String? = null,
    val artworkUri: String? = null,
    val durationMs: Long? = null,
    val playlistId: String? = null,
    /**
     * Where the item was before the queue was shuffled. A key to sort by, not an index: songs
     * removed since leave gaps. Null for songs added since and in a queue that is not shuffled.
     */
    val originalPosition: Int? = null,
    /** The song's file, whose tags ReplayGain and smart crossfade read. */
    val filePath: String? = null,
    /** CUE sheet track window inside [uri]; null for ordinary songs. */
    val cueStartMs: Long? = null,
    val cueEndMs: Long? = null,
    /** When the user queued the item with Play next or Add to queue; null for the other ones. */
    val queuedByHandAtMs: Long? = null,
)

@Immutable
@Serializable
data class PlaybackQueueSnapshot(
    val items: List<PlaybackQueueItemSnapshot>,
    val currentMediaId: String? = null,
    val currentIndex: Int = 0,
    val currentPositionMs: Long = 0L,
    val playWhenReady: Boolean = false,
    val repeatMode: Int = 0,
    val shuffleEnabled: Boolean = false,
    val savedAtEpochMs: Long = System.currentTimeMillis(),
    /**
     * The user closed the player. The app then opens without this queue, and only a play button
     * outside of it (the media card that stays in Quick Settings, a headset) brings it back.
     */
    val isClosed: Boolean = false,
    /** Names this list of songs, for the [PlaybackQueueState] stored next to it. */
    val queueId: String? = null,
    /** The first song of a radio or station: such a queue gets more songs also with Keep playing off. */
    val radioSeedId: String? = null,
)

/** What of a [PlaybackQueueSnapshot] changes while its songs stay the same. */
@Serializable
data class PlaybackQueueState(
    val queueId: String,
    val currentMediaId: String? = null,
    val currentIndex: Int = 0,
    val currentPositionMs: Long = 0L,
    val playWhenReady: Boolean = false,
    val repeatMode: Int = 0,
    val shuffleEnabled: Boolean = false,
    val savedAtEpochMs: Long = 0L,
    val isClosed: Boolean = false,
    val radioSeedId: String? = null,
)
