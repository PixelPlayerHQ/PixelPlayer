package com.pixel.player.desktop.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A float that one animation at a time moves, for nodes and draw lambdas. A new target starts from
 * what is visible and keeps the speed. At rest it is a number and nothing more.
 */
@Stable
class AnimatedFloat(initial: Float) {
    var value: Float by mutableFloatStateOf(initial)
        private set

    /** Where it is or goes. */
    var target: Float = initial
        private set
    private var velocity = 0f
    private var job: Job? = null

    /** [scope] has to live as long as what shows the value. */
    fun animateTo(scope: CoroutineScope, target: Float, spec: FiniteAnimationSpec<Float>) {
        job?.cancel()
        job = scope.launch { animateTo(target, spec) }
    }

    /** The same for the coroutine that calls it, which should be the only one to do so. */
    suspend fun animateTo(target: Float, spec: FiniteAnimationSpec<Float>) {
        this.target = target
        if (value == target && velocity == 0f) return
        animate(value, target, velocity, spec) { now, speed ->
            value = now
            velocity = speed
        }
        velocity = 0f
    }

    fun snapTo(target: Float) {
        job?.cancel()
        this.target = target
        value = target
        velocity = 0f
    }
}
