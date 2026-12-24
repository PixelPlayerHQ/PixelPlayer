package com.pixel.player.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * Load control that does not buffer the song after the current one while [nextSongPlaysElsewhere].
 *
 * A crossfade plays the next song on the other player. Buffering it here as well, as ExoPlayer
 * does once the current song is loaded, downloads its start twice. ExoPlayer still prepares the
 * next song without asking, which opens it; [HeldBackMediaSource] prevents that for server songs.
 * ExoPlayer asks again all the time, so loading starts by itself when the crossfade is called off.
 */
@OptIn(UnstableApi::class)
internal class CrossfadeLoadControl(
    minBufferMs: Int,
    maxBufferMs: Int,
    /** Called on the playback thread. */
    private val nextSongPlaysElsewhere: () -> Boolean,
) : DefaultLoadControl(
    DefaultAllocator(/* trimOnReset = */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    /* minBufferMs = */ minBufferMs,
    /* minBufferForLocalPlaybackMs = */ minBufferMs,
    /* maxBufferMs = */ maxBufferMs,
    /* maxBufferForLocalPlaybackMs = */ maxBufferMs,
    /* bufferForPlaybackMs = */ BUFFER_FOR_PLAYBACK_MS,
    /* bufferForPlaybackForLocalPlaybackMs = */ BUFFER_FOR_PLAYBACK_MS,
    /* bufferForPlaybackAfterRebufferMs = */ BUFFER_AFTER_REBUFFER_MS,
    /* bufferForPlaybackAfterRebufferForLocalPlaybackMs = */ BUFFER_AFTER_REBUFFER_MS,
    /* targetBufferBytes = */ DefaultLoadControl.DEFAULT_TARGET_BUFFER_BYTES,
    /* prioritizeTimeOverSizeThresholds = */ true,
    /* prioritizeTimeOverSizeThresholdsForLocalPlayback = */ true,
    /* backBufferDurationMs = */ DefaultLoadControl.DEFAULT_BACK_BUFFER_DURATION_MS,
    /* retainBackBufferFromKeyframe = */ DefaultLoadControl.DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME,
) {
    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        // The position is negative while playback has not reached the item that would load.
        if (parameters.playbackPositionUs < 0L && nextSongPlaysElsewhere()) return false
        return super.shouldContinueLoading(parameters)
    }

    private companion object {
        const val BUFFER_FOR_PLAYBACK_MS = 2_500
        const val BUFFER_AFTER_REBUFFER_MS = 5_000
    }
}
