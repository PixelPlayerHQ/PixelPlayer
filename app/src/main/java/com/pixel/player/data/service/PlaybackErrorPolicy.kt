package com.pixel.player.data.service

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import com.pixel.player.data.service.player.isCanonicalCloudPlaybackUri
import com.pixel.player.data.service.player.isServerUnreachable
import java.io.FileNotFoundException

internal const val MAX_CONSECUTIVE_PLAYBACK_ERRORS = 5

/** What playback does after an error that the engine can't recover from. */
internal enum class PlaybackErrorStep {
    /** Load the song again at its position: its download was deleted, the server still has it. */
    RELOAD,

    /** Keep the song and its position; only a song that plays without the server may follow. */
    STAY,
    SKIP,
    STOP
}

/**
 * Whether the song that failed in [period] is no longer in this queue. ExoPlayer reports such an
 * error only after another queue has replaced the failed one, as an error of the new one.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun Timeline.noLongerHas(period: MediaSource.MediaPeriodId?): Boolean =
    period != null && getIndexOfPeriod(period.periodUid) == C.INDEX_UNSET

internal fun playbackErrorStep(
    error: Throwable,
    isCloudSong: Boolean,
    hasOtherNextSong: Boolean,
    consecutiveErrors: Int
): PlaybackErrorStep = when {
    isCloudSong && isServerUnreachable(error) -> PlaybackErrorStep.STAY
    consecutiveErrors >= MAX_CONSECUTIVE_PLAYBACK_ERRORS -> PlaybackErrorStep.STOP
    isCloudSong && generateSequence(error) { it.cause }.any { it is FileNotFoundException } ->
        PlaybackErrorStep.RELOAD
    hasOtherNextSong -> PlaybackErrorStep.SKIP
    else -> PlaybackErrorStep.STOP
}

/** A queued song that plays without a server, or would if this cloud song is downloaded. */
internal data class OfflineCandidate(val index: Int, val uri: String, val isCloudSong: Boolean)

/**
 * The cloud songs that play after [index], up to and including the first local song. The queue
 * does not start over: the songs before [index] were played already.
 */
internal fun offlineCandidatesAfter(index: Int, timeline: Timeline, shuffled: Boolean): List<OfflineCandidate> {
    val candidates = mutableListOf<OfflineCandidate>()
    val window = Timeline.Window()
    var next = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffled)
    while (next != C.INDEX_UNSET) {
        val uri = timeline.getWindow(next, window).mediaItem.localConfiguration?.uri?.toString()
        when {
            uri == null || uri.startsWith("http") -> Unit
            isCanonicalCloudPlaybackUri(uri) -> candidates += OfflineCandidate(next, uri, isCloudSong = true)
            else -> return candidates + OfflineCandidate(next, uri, isCloudSong = false)
        }
        next = timeline.getNextWindowIndex(next, Player.REPEAT_MODE_OFF, shuffled)
    }
    return candidates
}
