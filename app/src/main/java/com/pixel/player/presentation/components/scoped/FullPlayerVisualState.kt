package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.util.lerp

/**
 * Holds references needed to compute full-player visual properties lazily. Only this fade follows
 * the expansion: a section of the player that also did would add an offscreen buffer inside it.
 *
 * **Key design**: [contentAlpha] and [translationY] are computed on-demand via getters
 * that read [Animatable.value]. When called inside `graphicsLayer { }`, these reads
 * happen during the draw phase and trigger **re-draw only** — not recomposition.
 * This eliminates per-frame recomposition of the parent composable during gestures.
 */
@Stable
internal class FullPlayerVisualState(
    private val expansionFraction: Animatable<Float, AnimationVector1D>,
    private val initialOffsetY: Float
) {
    /** 0 until the player is a quarter open, 1 when it is fully open. */
    private val entranceProgress: Float
        get() = ((expansionFraction.value - 0.25f) / 0.75f).coerceIn(0f, 1f)

    /** Starts slowly, so the content does not show through the mini player that is fading out. */
    val contentAlpha: Float
        get() = entranceProgress.let { it * it }

    /** Slide-up entrance. */
    val translationY: Float
        get() = lerp(initialOffsetY, 0f, entranceProgress)
}

@Composable
internal fun rememberFullPlayerVisualState(
    expansionFraction: Animatable<Float, AnimationVector1D>,
    initialOffsetY: Float
): FullPlayerVisualState {
    return remember(expansionFraction, initialOffsetY) {
        FullPlayerVisualState(expansionFraction, initialOffsetY)
    }
}
