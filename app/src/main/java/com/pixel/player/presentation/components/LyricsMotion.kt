package com.pixel.player.presentation.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.presentation.utils.runOnDecorativeFrames
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

/** How long a line takes to gain or lose focus, over most of the scroll that brings it in. */
internal const val LINE_FOCUS_MS = 420

/** Quick to respond and slow to settle, so a line is readable well before it stops moving. */
internal val LineFocusEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private const val SCROLL_STIFFNESS = 130f

/** Brings the sung line in; it starts at the speed of the scroll it replaces. */
internal val LyricsScrollSpring: AnimationSpec<Float> = scrollSpring(SCROLL_STIFFNESS)

/**
 * Ends a scroll that already moves at [velocity] on a line [distancePx] away. A critically damped
 * spring only passes its target when it starts faster than the distance times the square root of
 * its stiffness, so a fast scroll gets a stiffer spring instead of passing the line and coming back.
 */
internal fun landingSpring(distancePx: Float, velocity: Float): SpringSpec<Float> {
    val approachRate = if (distancePx == 0f) 0f else (velocity / distancePx).coerceAtLeast(0f)
    return scrollSpring(maxOf(SCROLL_STIFFNESS, approachRate * approachRate))
}

private fun scrollSpring(stiffness: Float): SpringSpec<Float> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = stiffness,
    visibilityThreshold = 0.5f
)

/**
 * The playback position between reports, which arrive only a few times a second.
 *
 * A report a little off the running position changes the pace for a while instead of moving the
 * position, so a highlight never stalls or steps back. A larger difference is a seek and applies
 * at once.
 */
internal class LyricsClock(startMs: Long) {
    private var exactMs = startMs.toDouble()
    private var pace = 1.0
    private var lastFrameNanos = NO_FRAME

    val positionMs: Long get() = exactMs.toLong()

    fun jumpTo(positionMs: Long) {
        exactMs = positionMs.coerceAtLeast(0L).toDouble()
        pace = 1.0
    }

    fun report(reportedMs: Long) {
        val driftMs = reportedMs - exactMs
        if (abs(driftMs) >= SEEK_THRESHOLD_MS) jumpTo(reportedMs) else pace = 1.0 + driftMs / CATCH_UP_MS
    }

    /** Playback starts again: the time since the last frame was not played. */
    fun resume() {
        lastFrameNanos = NO_FRAME
        pace = 1.0
    }

    fun advanceTo(frameNanos: Long, speed: Float) {
        if (lastFrameNanos != NO_FRAME) {
            exactMs += (frameNanos - lastFrameNanos) / NANOS_PER_MS * speed * pace
        }
        lastFrameNanos = frameNanos
    }

    private companion object {
        const val NO_FRAME = Long.MIN_VALUE
        const val CATCH_UP_MS = 1_000.0
    }
}

/** A report this far from the running position is a seek. Reports jitter by a few frames at most. */
private const val SEEK_THRESHOLD_MS = 300L
private const val NANOS_PER_MS = 1_000_000.0

/**
 * The position to draw [lines] for. With [everyFrame] it runs smoothly, for word highlights.
 * Otherwise it only moves on reports and at each line's start, so a line lights up on time
 * instead of at the next report, without waking up every frame.
 */
@Composable
internal fun rememberLyricsPosition(
    sampledPosition: State<Long>,
    lines: List<SyncedLine>,
    syncOffsetMs: Int,
    isPlaying: Boolean,
    playbackSpeed: Float,
    positionOverrideMs: Long?,
    everyFrame: Boolean
): State<Long> {
    val clock = remember { LyricsClock(positionOverrideMs ?: sampledPosition.value) }
    val position = remember { mutableLongStateOf(clock.positionMs) }

    LaunchedEffect(
        sampledPosition, lines, syncOffsetMs, isPlaying, playbackSpeed, positionOverrideMs, everyFrame
    ) {
        if (positionOverrideMs != null) {
            clock.jumpTo(positionOverrideMs)
            position.longValue = clock.positionMs
            return@LaunchedEffect
        }

        val speed = playbackSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
        when {
            !isPlaying -> {
                // The last report is older than what is on screen, so only a seek moves it.
                clock.report(sampledPosition.value)
                position.longValue = clock.positionMs
                snapshotFlow { sampledPosition.value }.drop(1).collect { reportedMs ->
                    clock.jumpTo(reportedMs)
                    position.longValue = clock.positionMs
                }
            }

            everyFrame -> {
                var reportedMs = sampledPosition.value
                clock.resume()
                clock.report(reportedMs)
                // The highlight moves for the whole song, so it must not hold the screen at 120 fps.
                runOnDecorativeFrames { frameNanos ->
                    clock.advanceTo(frameNanos, speed)
                    val latestMs = sampledPosition.value
                    if (latestMs != reportedMs) {
                        reportedMs = latestMs
                        clock.report(latestMs)
                    }
                    position.longValue = clock.positionMs
                    true
                }
            }

            else -> snapshotFlow { sampledPosition.value }.collectLatest { reportedMs ->
                // A report just short of a line that already lit up must not turn it off again.
                val behindMs = clock.positionMs - reportedMs
                if (behindMs !in 0L until SEEK_THRESHOLD_MS) clock.jumpTo(reportedMs)
                position.longValue = clock.positionMs
                while (true) {
                    val nextMs = nextLineStartMs(lines, syncOffsetMs, clock.positionMs) ?: break
                    delay(((nextMs - clock.positionMs) / speed).toLong())
                    clock.jumpTo(nextMs)
                    position.longValue = nextMs
                }
            }
        }
    }

    return position
}

/** The playback position at which the next line after [positionMs] starts. */
internal fun nextLineStartMs(lines: List<SyncedLine>, syncOffsetMs: Int, positionMs: Long): Long? =
    lines.firstOrNull { it.time.toLong() - syncOffsetMs > positionMs }?.let { it.time.toLong() - syncOffsetMs }

/** A word starts to rise this long before it is sung, and takes [WORD_LIFT_MS] to get there. */
internal const val WORD_LIFT_LEAD_MS = 160L
internal const val WORD_LIFT_MS = 640L

/** Only words held for longer than this glow, fully from [GLOW_FULL_HOLD_MS]. */
internal const val GLOW_MIN_HOLD_MS = 900L
private const val GLOW_FULL_HOLD_MS = 2_000L
private const val GLOW_DELAY_MS = 200f
internal const val GLOW_FADE_MS = 500L

private fun smoothStep(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * How far a word has risen, from 0 to 1. It takes the same time for every word, so quick
 * syllables do not twitch, and never depends on frames, so pausing and seeking just work.
 */
internal fun resolveWordLift(positionMs: Long, wordStartMs: Long): Float =
    smoothStep((positionMs - wordStartMs + WORD_LIFT_LEAD_MS).toFloat() / WORD_LIFT_MS)

/** Glow around a held word, from 0 to 1. It builds up while the word is held and outlasts it briefly. */
internal fun resolveWordGlow(positionMs: Long, wordStartMs: Long, wordEndMs: Long): Float {
    val holdMs = (wordEndMs - wordStartMs).toFloat()
    val strength = ((holdMs - GLOW_MIN_HOLD_MS) / (GLOW_FULL_HOLD_MS - GLOW_MIN_HOLD_MS)).coerceIn(0f, 1f)
    if (strength == 0f) return 0f
    val rise = smoothStep((positionMs - wordStartMs - GLOW_DELAY_MS) / (holdMs * 0.5f))
    val fade = smoothStep((wordEndMs + GLOW_FADE_MS - positionMs).toFloat() / GLOW_FADE_MS)
    return strength * rise * fade
}

/**
 * Makes the lines below the sung one follow the scroll one after another instead of all at once.
 *
 * Each line is drawn where the scroll was a moment ago, longer ago the further down it is. The
 * motion is replayed from what was really scrolled, so it stays continuous when a scroll is
 * interrupted or replaced, and always ends with every line in its place. Only drawing moves.
 */
internal class LyricsScrollCascade {
    private val sampleNanos = LongArray(SAMPLES)
    private val sampleScrolledPx = FloatArray(SAMPLES)
    private var newestSample = 0
    private var sampleCount = 0

    private var scrolledPx = 0f
    private var lastVelocity = 0f
    private var focus = 0f
    private var targetFocus = 0f
    private var frameNanos by mutableLongStateOf(0L)

    var isMoving by mutableStateOf(false)
        private set

    /** Speed of a scroll that was interrupted just now, for the one replacing it. */
    val velocity: Float
        get() = if (isMoving && frameNanos - sampleNanos[newestSample] <= VELOCITY_KEEP_NANOS) lastVelocity else 0f

    /** Lines after [index] trail the scroll. */
    fun focusOn(index: Int) {
        targetFocus = index.toFloat()
        if (!isMoving) focus = targetFocus
    }

    fun onScroll(frameNanos: Long, consumedPx: Float, velocity: Float) {
        if (!isMoving) {
            scrolledPx = 0f
            sampleCount = 0
            this.frameNanos = frameNanos
            record(frameNanos - FRAME_NANOS)
            isMoving = true
        }
        advanceTo(frameNanos)
        scrolledPx += consumedPx
        lastVelocity = velocity
        record(frameNanos)
    }

    /** Lets the last lines catch up after the scroll has ended. */
    fun onFrame(frameNanos: Long) {
        advanceTo(frameNanos)
        if (frameNanos - sampleNanos[newestSample] > MAX_TRAILING_LINES * LINE_DELAY_NANOS) {
            isMoving = false
            focus = targetFocus
        }
    }

    /** How far below its place in the list the line at [index] is drawn right now. */
    fun offsetPx(index: Int, maxPx: Float): Float {
        if (!isMoving) return 0f
        val linesBelow = (index - focus).coerceIn(0f, MAX_TRAILING_LINES)
        val drawnPx = scrolledAt(frameNanos - (linesBelow * LINE_DELAY_NANOS).toLong())
        // Scrolling back, a trailing line would run into the one above it.
        return (scrolledPx - drawnPx).coerceIn(0f, maxPx)
    }

    private fun advanceTo(frameNanos: Long) {
        // The focus glides to a new line, or its lines would skip ahead while still moving.
        val elapsedNanos = (frameNanos - this.frameNanos).coerceAtLeast(0L)
        focus += (targetFocus - focus) * (1f - exp(-elapsedNanos / FOCUS_GLIDE_NANOS))
        this.frameNanos = frameNanos
    }

    private fun record(nanos: Long) {
        newestSample = (newestSample + 1) % SAMPLES
        sampleNanos[newestSample] = nanos
        sampleScrolledPx[newestSample] = scrolledPx
        if (sampleCount < SAMPLES) sampleCount++
    }

    private fun scrolledAt(nanos: Long): Float {
        var newer = newestSample
        if (nanos >= sampleNanos[newer]) return sampleScrolledPx[newer]
        repeat(sampleCount - 1) {
            val older = (newer + SAMPLES - 1) % SAMPLES
            if (nanos >= sampleNanos[older]) {
                val fraction = (nanos - sampleNanos[older]).toFloat() / (sampleNanos[newer] - sampleNanos[older])
                return sampleScrolledPx[older] + (sampleScrolledPx[newer] - sampleScrolledPx[older]) * fraction
            }
            newer = older
        }
        return sampleScrolledPx[newer]
    }

    private companion object {
        /** Covers the longest delay up to 240 Hz. */
        const val SAMPLES = 64
        const val FRAME_NANOS = 16_666_667L
        const val LINE_DELAY_NANOS = 35_000_000f
        const val MAX_TRAILING_LINES = 6f
        const val FOCUS_GLIDE_NANOS = 80_000_000f
        const val VELOCITY_KEEP_NANOS = 50_000_000L
    }
}

/** Keeps the lines trailing [cascade] moving after the scroll itself has stopped. */
@Composable
internal fun LyricsScrollCascadeEffect(cascade: LyricsScrollCascade) {
    LaunchedEffect(cascade) {
        while (true) {
            snapshotFlow { cascade.isMoving }.first { it }
            while (cascade.isMoving) withFrameNanos(cascade::onFrame)
        }
    }
}

