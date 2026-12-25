package com.pixel.player.presentation.components.player.seekbar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlin.math.abs
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How close playback has to come to the place it was sent to before the bar follows it again. */
private const val ARRIVED_FRACTION = 0.04f
private const val ARRIVAL_TIMEOUT_MS = 5_000L

/**
 * What a seek bar shows while it is being dragged, and after that until playback has arrived where
 * it was let go. A drag belongs to the song it began on: once another song plays, the rest of it
 * neither moves the bar nor seeks.
 *
 * @param playbackFraction where playback is. It may be sampled, so right after a seek it can still
 * be the place from before.
 */
@Stable
internal class SeekbarScrub(private val playbackFraction: () -> Float) {
    private class Seek(val target: Float, val playbackBefore: Float)

    private var songId: String? = null
    private var songChanges = 0

    /** The value of [songChanges] when the running drag began. */
    private var dragSong: Int? = null
    private var dragFraction by mutableStateOf<Float?>(null)
    private var pendingSeek by mutableStateOf<Seek?>(null)

    /** The fraction to draw. */
    fun shown(): Float = dragFraction ?: pendingSeek?.target ?: playbackFraction()

    fun onSongChanged(songId: String?) {
        if (songId == this.songId) return
        this.songId = songId
        songChanges++
        dragFraction = null
        pendingSeek = null
    }

    /** Moves the bar; false when the drag began on another song. */
    fun drag(fraction: Float): Boolean {
        val song = dragSong ?: songChanges.also { dragSong = it }
        if (song != songChanges) return false
        dragFraction = fraction
        return true
    }

    /**
     * Ends the drag; false when it began on another song, so there is nothing to seek. Call it
     * before seeking.
     */
    fun release(fraction: Float): Boolean {
        val isSameSong = (dragSong ?: songChanges) == songChanges
        cancel()
        if (isSameSong) pendingSeek = Seek(fraction, playbackFraction())
        return isSameSong
    }

    /** Ends the drag and shows playback again. */
    fun cancel() {
        dragSong = null
        dragFraction = null
    }

    /** Lets the bar follow playback again once that has arrived, or doesn't get there. */
    suspend fun followPlayback() {
        snapshotFlow { pendingSeek }.collectLatest { seek ->
            if (seek == null) return@collectLatest
            withTimeoutOrNull(ARRIVAL_TIMEOUT_MS) {
                // The place from before a short seek is close to the target already.
                snapshotFlow(playbackFraction).first {
                    it != seek.playbackBefore && abs(it - seek.target) < ARRIVED_FRACTION
                }
            }
            if (pendingSeek === seek) pendingSeek = null
        }
    }
}

/** The [SeekbarScrub] of a bar for [songId], which plays at [playbackFraction]. */
@Composable
internal fun rememberSeekbarScrub(songId: String?, playbackFraction: () -> Float): SeekbarScrub {
    val latestPlaybackFraction by rememberUpdatedState(playbackFraction)
    val scrub = remember { SeekbarScrub { latestPlaybackFraction() } }
    SideEffect { scrub.onSongChanged(songId) }
    LaunchedEffect(scrub) { scrub.followPlayback() }
    return scrub
}
