package com.pixel.player.presentation.utils

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.flow.first

private const val NanosPerMilli = 1_000_000f

/** Time between two decorative frames: 60 a second. */
private const val TickIntervalNanos = 1_000_000_000L / 60

/**
 * How far from its due time a vsync still counts as on time. Has to absorb vsync jitter and
 * displays that run slightly off their nominal rate, yet stay below the 2.8 ms by which the second
 * vsync at 144 Hz comes early.
 */
private const val TickToleranceNanos = 2_000_000L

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
 */
internal suspend fun advanceOnDecorativeFrames(onAdvance: (elapsedNanos: Long) -> Boolean) {
    var previousNanos = -1L
    val onVsync: (Long) -> Boolean = { frameNanos ->
        if (decorativePacer.isTick(frameNanos)) {
            val sinceNanos = previousNanos
            previousNanos = frameNanos
            sinceNanos < 0L || onAdvance(frameNanos - sinceNanos)
        } else {
            true
        }
    }
    while (withInfiniteAnimationFrameNanos(onVsync)) Unit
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
 * afterwards. Read it while drawing.
 *
 * Follows the system's animator duration scale like Compose's own animations do.
 */
@Composable
internal fun rememberLoopingPhase(running: Boolean, periodMillis: Int): FloatState {
    val phase = remember { mutableFloatStateOf(0f) }
    val isMoving = running && !LocalCoveredByPlayer.current.value
    LaunchedEffect(isMoving, periodMillis) {
        if (!isMoving) return@LaunchedEffect
        val durationScale = { coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f }
        while (true) {
            advanceOnDecorativeFrames { elapsedNanos ->
                val scale = durationScale()
                if (scale > 0f) {
                    val step = elapsedNanos / (periodMillis * NanosPerMilli * scale)
                    phase.floatValue = (phase.floatValue + step) % 1f
                }
                scale > 0f
            }
            // Animations are switched off: hold still without waking up until they are back on.
            snapshotFlow(durationScale).first { it > 0f }
        }
    }
    return phase
}
