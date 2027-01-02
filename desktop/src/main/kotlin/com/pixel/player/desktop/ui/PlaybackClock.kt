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
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.player.Player
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The position of the song for the screen, and the only frame loop of the app.
 *
 * [positionMs], [seconds] and [wave] change while a song plays and something has asked for that
 * with [addWatcher]: read them in draw or layout lambdas, never in composition. The loop ends when
 * playback stops and when the window is minimized; under other windows the system hands out no
 * frames, which parks it.
 *
 * On a Mac the window server moves what the song moves, and this only fills the gaps. Elsewhere every
 * step is a frame of the window. So the wave only runs for some seconds after somebody did something
 * with the window, see [attend], and then lies still while the thumb goes on by a pixel at a time.
 */
@Stable
class PlaybackClock(private val player: Player) {
    private var playedMs by mutableLongStateOf(0L)
    private var scrubMs by mutableLongStateOf(NONE)

    /** From 1 to 0 after a jump, while the thumb goes from [glideMs] away from the song to where that is. */
    private val glide = AnimatedFloat(0f)
    private var glideMs = 0L
    private var glides by mutableIntStateOf(0)
    private var itemKey = player.state.value.currentKey
    private var seenJump = player.jumps.value

    /** True while the thumb is on its way to where the song jumped. */
    var isGliding by mutableStateOf(false)
        private set

    /** What to show: where the thumb is held during a drag or on its way to, else where playback is. */
    val positionMs: Long
        get() = when {
            scrubMs != NONE -> scrubMs
            isGliding -> playedMs + (glideMs * glide.value).toLong()
            else -> playedMs
        }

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
    private var attendedAt = 0L
    private var isAttended = false
    private var sampledAt = System.nanoTime()

    fun addWatcher() {
        watchers++
    }

    fun removeWatcher() {
        watchers--
    }

    /** The song with [key] plays from now on. Whether its start or its jump is heard of first, nothing glides to it. */
    fun start(key: Long?) {
        if (key != itemKey) {
            itemKey = key
            isGliding = false
        }
        sample()
    }

    fun sample() {
        playedMs = player.positionMs()
        sampledAt = System.nanoTime()
    }

    /** Where the song is at this moment, also when nothing watches, or where the thumb is held. */
    fun now(): Long = if (scrubMs != NONE) scrubMs else player.positionMs()

    /** [wave] at this moment, also when nothing watches. */
    fun waveNow(): Float = waveAt(System.nanoTime())

    private fun waveAt(nanos: Long): Float = when {
        !isRunning || Motion.isReduced -> wave
        Host.isMac -> (wave + (nanos - waveMovedAt) / WAVE_NANOS) % 1f
        // After a rest it begins where it lay.
        else -> (wave + (nanos - waveMovedAt).coerceAtMost(LONGEST_STEP_NANOS) * waveSpeed(nanos) / WAVE_NANOS) % 1f
    }

    /** From 1 to 0 in the last moments of the time in which somebody looks. */
    private fun waveSpeed(nanos: Long): Float = ((attendedAt + ATTENTION_NANOS - nanos) / SLOWING_NANOS).coerceIn(0f, 1f)

    /** Somebody is here: the pointer moved, or a key was pressed. */
    fun attend() {
        isAttended = true
    }

    /** Until the next frame. The [seconds] change on time also when nothing else does. */
    private fun pauseMs(): Long = when {
        !Motion.isReduced && (Host.isMac || isAttended || waveSpeed(waveMovedAt) > 0f) -> FRAME_PAUSE_MS
        Host.isMac -> STILL_PAUSE_MS
        else -> minOf(STILL_PAUSE_MS, 1000 - playedMs % 1000 + 1)
    }

    /** For an element that draws itself again after a time in which nothing watched. */
    fun catchUp() {
        sample()
        moveWave(System.nanoTime())
    }

    private fun moveWave(nanos: Long) {
        wave = waveAt(nanos)
        waveMovedAt = nanos
        if (isAttended) {
            isAttended = false
            attendedAt = nanos
        }
    }

    /** Shows [positionMs] without playing from there. */
    fun scrubTo(positionMs: Long) {
        scrubMs = positionMs
    }

    fun cancelScrub() {
        val from = positionMs
        scrubMs = NONE
        glideFrom(from, player.positionMs())
    }

    fun seekTo(positionMs: Long) {
        val from = if (isGliding) this.positionMs else now()
        player.seekTo(positionMs)
        seenJump = player.jumps.value
        scrubMs = NONE
        glideFrom(from, positionMs)
        seeks++
    }

    private fun glideFrom(from: Long, to: Long) {
        playedMs = to
        glideMs = from - to
        glide.snapTo(1f)
        isGliding = glideMs != 0L && !Motion.isReduced
        glides++
    }

    /** Takes the thumb to where the song jumped, also when something else than this clock made it jump. */
    suspend fun followJumps() = coroutineScope {
        launch {
            player.jumps.collect { jump ->
                if (jump == seenJump) return@collect
                seenJump = jump
                val state = player.state.value
                val to = player.positionMs()
                // Another song starts at its start and not where the one before was.
                if (state.currentKey != itemKey) glideFrom(to, to) else glideFrom(if (isGliding) positionMs else expected(), to)
                itemKey = state.currentKey
                seeks++
            }
        }
        snapshotFlow { glides }.collectLatest {
            if (!isGliding) return@collectLatest
            val duration = player.state.value.current?.durationMs?.coerceAtLeast(1) ?: return@collectLatest
            val way = (abs(glideMs).toFloat() / duration).coerceAtMost(1f)
            glide.animateTo(0f, Motion.move((90 + 95 * sqrt(way)).roundToInt()))
            isGliding = false
        }
    }

    /** Where the song would be without the jump. */
    private fun expected() = if (isRunning) playedMs + (System.nanoTime() - sampledAt) / 1_000_000 else playedMs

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
        attend()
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
                delay(pauseMs())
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

        const val ATTENTION_NANOS = 6_000_000_000L
        const val SLOWING_NANOS = 1_000_000_000f
        const val LONGEST_STEP_NANOS = 50_000_000L
    }
}

/** Keeps [clock] right while the window is open. Once per window, near the root. */
@Composable
fun RunPlaybackClock(clock: PlaybackClock, isPlaying: Boolean, itemKey: Long?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(clock) { clock.followJumps() }
    LaunchedEffect(clock, isPlaying, itemKey, lifecycle) {
        clock.start(itemKey)
        if (isPlaying) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { clock.run() }
    }
}
