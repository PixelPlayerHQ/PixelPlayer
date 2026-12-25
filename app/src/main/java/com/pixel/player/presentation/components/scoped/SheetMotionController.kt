package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.Stable
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * Carries the finger's speed on after a release. It is slightly underdamped, so it reaches the end
 * of the track in about 250 ms instead of creeping up to it, and the end of the track stops it.
 */
internal val SheetReleaseSpec: AnimationSpec<Float> = spring(
    dampingRatio = 0.85f,
    stiffness = Spring.StiffnessMediumLow,
    visibilityThreshold = 0.0005f
)

private val OverdragReturnSpec: AnimationSpec<Float> =
    spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.5f)

/**
 * Moves the player card between the mini player and the full player.
 *
 * The card has one position, [expansionFraction]: 0 is collapsed, 1 is expanded. Its Y is worked
 * out from that and from where the collapsed card rests right now, so a resting place that moves
 * (rotation, a fold, the bottom bar sliding in) never has to touch a running animation. Taps, drags
 * and back gestures all move the same fraction, each taking over from the one before.
 */
@Stable
internal class SheetMotionController(
    private val expansionFraction: Animatable<Float, AnimationVector1D>,
    private val collapsedYProvider: () -> Float,
    private val defaultAnimationSpec: AnimationSpec<Float>
) {
    private class Settling(val target: Float, val job: Job)

    private val mutex = MutatorMutex()

    /** How far a finger has pulled the card past the end of its track, in px. */
    private val overdragY = Animatable(0f)

    /** The animation that is bringing the card to rest, if any. */
    private var settling: Settling? = null

    init {
        expansionFraction.updateBounds(lowerBound = 0f, upperBound = 1f)
    }

    val fraction: Float get() = expansionFraction.value

    val collapsedY: Float get() = collapsedYProvider()

    /** The card's top edge. It changes on every frame, so read it while laying out or drawing. */
    val translationY: Float get() = trackY(expansionFraction.value) + overdragY.value

    private val travel: Float get() = collapsedYProvider().coerceAtLeast(1f)

    private fun trackY(fraction: Float): Float = lerp(collapsedYProvider(), 0f, fraction)

    /**
     * Brings the card to rest, starting at [velocityY] px/s. When it is already on its way there
     * this only waits, so that a state change following a release does not restart the animation.
     *
     * @return whether the card got there; false if something else caught it while this waited.
     */
    suspend fun animateTo(
        expanded: Boolean,
        animationSpec: AnimationSpec<Float> = defaultAnimationSpec,
        velocityY: Float = 0f
    ): Boolean {
        val target = if (expanded) 1f else 0f
        settling?.takeIf { it.target == target && it.job.isActive }?.let { running ->
            running.job.join()
            return isAtRestAt(target)
        }
        if (isAtRestAt(target)) return true

        // Moving away from the target would hit the end of the track there and stop.
        val velocity = -velocityY / travel
        val velocityToTarget = if (expanded) velocity.coerceAtLeast(0f) else velocity.coerceAtMost(0f)
        coroutineScope {
            val own = Settling(target, coroutineContext.job)
            settling = own
            try {
                mutex.mutate {
                    coroutineScope {
                        if (overdragY.value != 0f) {
                            launch { overdragY.animateTo(0f, OverdragReturnSpec) }
                        }
                        expansionFraction.animateTo(
                            targetValue = target,
                            animationSpec = animationSpec,
                            initialVelocity = velocityToTarget
                        )
                    }
                }
            } finally {
                if (settling === own) settling = null
            }
        }
        return true
    }

    /** Holds the card where it is. */
    suspend fun stop() {
        settling = null
        mutex.mutate {}
    }

    suspend fun snapToFraction(fraction: Float) = snapTo(fraction, overdrag = 0f)

    /** Puts the card's top edge at [y], which may lie past the ends of the track. */
    suspend fun snapToY(y: Float) {
        val fraction = (1f - y / travel).coerceIn(0f, 1f)
        snapTo(fraction, overdrag = y - trackY(fraction))
    }

    private suspend fun snapTo(fraction: Float, overdrag: Float) {
        settling = null
        mutex.mutate {
            expansionFraction.snapTo(fraction)
            overdragY.snapTo(overdrag)
        }
    }

    private fun isAtRestAt(target: Float): Boolean =
        settling == null && expansionFraction.value == target && overdragY.value == 0f
}
