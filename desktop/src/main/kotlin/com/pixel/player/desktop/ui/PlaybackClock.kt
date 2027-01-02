package com.pixel.player.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pixel.player.desktop.player.Player
import com.pixel.player.desktop.theme.Motion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The position of the song for the screen, and the only frame loop of the app.
 *
 * [positionMs], [seconds] and [wave] change while a song plays and something has asked for that
 * with [addWatcher]: read them in draw or layout lambdas, never in composition. The loop ends when
 * playback stops and when the window is minimized; under other windows the system hands out no
 * frames, which parks it.
 */
@Stable
class PlaybackClock(private val player: Player) {
    private var playedMs by mutableLongStateOf(0L)
    private var scrubMs by mutableLongStateOf(NONE)

    /** What to show: where the thumb is held during a drag, else where playback is. */
    val positionMs: Long get() = if (scrubMs != NONE) scrubMs else playedMs

    /** True while a person holds the thumb. */
    val isScrubbing: Boolean get() = scrubMs != NONE

    /** [positionMs] in whole seconds, so that a clock only draws again once a second. */
    val seconds: Int by derivedStateOf { (positionMs / 1000).toInt() }

    /** How far the seek wave moved within one wavelength, 0..1. */
    var wave by mutableFloatStateOf(0f)
        private set

    /** Goes up with every seek from this app. Lyrics look for their line again then. */
    var seeks by mutableIntStateOf(0)
        private set

    /** True while a song plays in a window that is not minimized. */
    var isRunning by mutableStateOf(false)
        private set

    /** The [run] that counts. When two windows change places, the old one ends after the new one began. */
    private var runs = 0

    /** How many elements draw themselves anew for this clock. */
    private var watchers by mutableIntStateOf(0)
    private var waveMovedAt = 0L

    fun addWatcher() {
        watchers++
    }

    fun removeWatcher() {
        watchers--
    }

    fun sample() {
        playedMs = player.positionMs()
    }

    /** [positionMs] at this moment, also when nothing watches. */
    fun now(): Long = if (scrubMs != NONE) scrubMs else player.positionMs()

    /** [wave] at this moment, also when nothing watches. */
    fun waveNow(): Float = waveAt(System.nanoTime())

    private fun waveAt(nanos: Long): Float =
        if (!isRunning || Motion.isReduced) wave else (wave + (nanos - waveMovedAt) / WAVE_NANOS) % 1f

    /** For an element that draws itself again after a time in which nothing watched. */
    fun catchUp() {
        sample()
        moveWave(System.nanoTime())
    }

    private fun moveWave(nanos: Long) {
        wave = waveAt(nanos)
        waveMovedAt = nanos
    }

    /** Shows [positionMs] without playing from there. */
    fun scrubTo(positionMs: Long) {
        scrubMs = positionMs
    }

    fun cancelScrub() {
        scrubMs = NONE
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        playedMs = positionMs
        scrubMs = NONE
        seeks++
    }

    /** Waits for the next seek from this app, or for so long. */
    suspend fun awaitSeek(timeoutMs: Long) {
        val before = seeks
        withTimeoutOrNull(timeoutMs) { snapshotFlow { seeks }.first { it != before } }
    }

    fun seekBy(deltaMs: Long) {
        val duration = player.state.value.current?.durationMs ?: return
        seekTo((player.positionMs() + deltaMs).coerceIn(0, duration))
    }

    suspend fun run() {
        waveMovedAt = withFrameNanos { it }
        val current = ++runs
        isRunning = true
        try {
            while (true) {
                if (watchers == 0) snapshotFlow { watchers }.first { it > 0 }
                withFrameNanos { now ->
                    moveWave(now)
                    sample()
                }
                // 60 frames a second are enough for a wave that moves 16 dp in one, also on a faster screen.
                delay(if (Motion.isReduced) STILL_PAUSE_MS else FRAME_PAUSE_MS)
            }
        } finally {
            if (current == runs) isRunning = false
        }
    }

    private companion object {
        const val NONE = -1L
        const val FRAME_PAUSE_MS = 12L

        /** Without the wave only the thumb moves, by a pixel or two in this time. */
        const val STILL_PAUSE_MS = 250L
        const val WAVE_NANOS = Motion.WAVE * 1_000_000f
    }
}

/** Keeps [clock] right while the window is open. Once per window, near the root. */
@Composable
fun RunPlaybackClock(clock: PlaybackClock, isPlaying: Boolean, itemKey: Long?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(clock, isPlaying, itemKey, lifecycle) {
        clock.sample()
        if (isPlaying) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { clock.run() }
    }
}
