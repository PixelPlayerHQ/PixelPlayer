package com.pixel.player.presentation.utils

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val NanosPerMilli = 1_000_000f

/** Time between two decorative frames: 60 a second. */
private const val TickIntervalNanos = 1_000_000_000L / 60

/**
 * How far from its due time a vsync still counts as on time. Has to absorb vsync jitter and
 * displays that run slightly off their nominal rate, yet stay below the 2.8 ms by which the second
 * vsync at 144 Hz comes early.
 */
private const val TickToleranceNanos = 2_000_000L

/** Frames further apart than this mean that nothing was drawn in between, so nothing moved either. */
private const val MaxStepNanos = 100_000_000L

/**
 * Picks the vsyncs on which decorative animations move: every one at 60 Hz, every second one at
 * 120 Hz, and an uneven mix that averages 60 a second at 90 and 144 Hz.
 */
internal class FramePacer {
    private var lastFrameNanos = Long.MIN_VALUE
    private var lastFrameWasTick = false
    private var nextTickNanos = 0L

    /** Whether to move on the vsync at [frameNanos]. Every caller gets the same answer for it. */
    fun isTick(frameNanos: Long): Boolean {
        if (frameNanos == lastFrameNanos) return lastFrameWasTick
        // Only a test clock runs backwards, when the next test starts it again from zero.
        if (frameNanos < lastFrameNanos) nextTickNanos = frameNanos
        lastFrameNanos = frameNanos

        val lateNanos = frameNanos - nextTickNanos
        lastFrameWasTick = lateNanos >= -TickToleranceNanos
        if (lastFrameWasTick) {
            // A vsync between two due times keeps the schedule, which is what averages 60 a second
            // at 90 and 144 Hz. Otherwise count from this vsync: a 119.9 Hz display would drift
            // away from a fixed schedule and take an uneven step every few seconds.
            val isBetweenDueTimes = lateNanos > TickToleranceNanos && lateNanos < TickIntervalNanos
            nextTickNanos = (if (isBetweenDueTimes) nextTickNanos else frameNanos) + TickIntervalNanos
        }
        return lastFrameWasTick
    }
}

/**
 * Shared by every loop below, so that all of them move on the same vsyncs: two 60 fps loops on
 * alternating vsyncs would make a 120 Hz screen draw 120 frames again. Main thread only, like the
 * frame callbacks that ask it.
 */
private val decorativePacer = FramePacer()

/**
 * Calls [onTick] with the frame time on each decorative frame, until it returns false.
 *
 * Write state inside [onTick], not after this returns. Code that resumes from a frame callback
 * runs once that frame has been drawn, so its writes would show up one vsync after everyone
 * else's and cost a frame of their own.
 */
internal suspend fun runOnDecorativeFrames(onTick: (frameNanos: Long) -> Boolean) {
    val onVsync: (Long) -> Boolean = { frameNanos ->
        !decorativePacer.isTick(frameNanos) || onTick(frameNanos)
    }
    while (withFrameNanos(onVsync)) Unit
}

/**
 * [runOnDecorativeFrames] for motion without an end: calls [onAdvance] with the time since the
 * previous decorative frame, until it returns false. The first frame only starts the count, so
 * stopping and starting again never makes the motion jump.
 *
 * The time follows the system's animator duration scale like Compose's own animations do. While
 * animations are switched off this waits without waking up.
 */
internal suspend fun advanceOnDecorativeFrames(onAdvance: (elapsedNanos: Long) -> Boolean) {
    val motionScale = currentCoroutineContext()[MotionDurationScale]
    val durationScale = { motionScale?.scaleFactor ?: 1f }
    var isRunning = true
    while (isRunning) {
        var previousNanos = -1L
        val onVsync: (Long) -> Boolean = { frameNanos ->
            val scale = durationScale()
            if (scale > 0f && decorativePacer.isTick(frameNanos)) {
                val sinceNanos = previousNanos
                previousNanos = frameNanos
                if (sinceNanos >= 0L) {
                    val stepNanos = (frameNanos - sinceNanos).coerceAtMost(MaxStepNanos)
                    isRunning = onAdvance((stepNanos / scale).toLong())
                }
            }
            isRunning && scale > 0f
        }
        while (withInfiniteAnimationFrameNanos(onVsync)) Unit
        if (isRunning) snapshotFlow(durationScale).first { it > 0f }
    }
}

/**
 * For motion that is needed to read something rather than to decorate it: it keeps its pace
 * whatever the system's animator duration scale, and also runs while animations are switched off.
 */
internal object UnscaledMotion : MotionDurationScale {
    override val scaleFactor: Float get() = 1f
}

/** Has only the decorative ones among the frames of [vsyncs]. */
internal class DecorativeFrameClock(private val vsyncs: MonotonicFrameClock) : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        var hasRun = false
        var result: R? = null
        while (!hasRun) {
            vsyncs.withFrameNanos { frameNanos ->
                if (decorativePacer.isTick(frameNanos)) {
                    hasRun = true
                    result = onFrame(frameNanos)
                }
            }
        }
        @Suppress("UNCHECKED_CAST")
        return result as R
    }
}

/** Runs Compose's own animations, such as springs that follow each other without end, on decorative frames. */
internal suspend fun <T> withDecorativeFrames(block: suspend CoroutineScope.() -> T): T {
    val vsyncs = checkNotNull(currentCoroutineContext()[MonotonicFrameClock]) { "Not in a composition" }
    return withContext(DecorativeFrameClock(vsyncs), block)
}

/**
 * Whether the expanded player, or the launch splash, hides this part of the screen. The screens
 * below it stay composed, so their decorative motion has to stop by itself. Only provided to them,
 * not to the player.
 */
internal val LocalCoveredByPlayer = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/**
 * Runs from 0 to 1 every [periodMillis] and wraps, on decorative frames. While not [running], or
 * [covered by the player][LocalCoveredByPlayer], it holds its value, and continues from there
 * afterwards. Read it while drawing. See [thereAndBack] for motion that returns the way it came.
 */
@Composable
internal fun rememberLoopingPhase(running: Boolean, periodMillis: Int): FloatState {
    val phase = remember { mutableFloatStateOf(0f) }
    val isMoving = running && !LocalCoveredByPlayer.current.value
    LaunchedEffect(isMoving, periodMillis) {
        if (!isMoving) return@LaunchedEffect
        advanceOnDecorativeFrames { elapsedNanos ->
            phase.floatValue = (phase.floatValue + elapsedNanos / (periodMillis * NanosPerMilli)) % 1f
            true
        }
    }
    return phase
}

/** From 0 to 1 and back to 0 over one looping [phase], so that nothing jumps where it wraps. */
internal fun thereAndBack(phase: Float): Float = 1f - abs(2f * phase - 1f)
