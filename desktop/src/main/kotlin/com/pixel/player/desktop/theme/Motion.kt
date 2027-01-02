package com.pixel.player.desktop.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset

/**
 * The motion of the app, by the names that `design/MOTION.md` uses. All of it is for floats from 0
 * to 1, which a draw lambda turns into places, corners and colours.
 *
 * With [isReduced] whatever moves or changes its shape does so at once, and fades are short. Every
 * spec here ends, so nothing may be built on one that repeats.
 */
object Motion {
    /** By the setting of the app or of the system. The seek wave stands still too. */
    var isReduced: Boolean by mutableStateOf(false)

    // Springs that move: places, shapes and sizes.

    /** S1: a pressed shape comes back, a little beyond its rest. */
    val shapeBack: FiniteAnimationSpec<Float> get() = moving(ShapeBack)

    /** S2: short ways, such as those of a pill or a thumb. */
    val travel: FiniteAnimationSpec<Float> get() = moving(Travel)

    /** S3: a large cover lands. */
    val land: FiniteAnimationSpec<Float> get() = moving(Land)

    // Springs for colour and opacity.

    /** E1: the answer to the pointer. */
    val react: FiniteAnimationSpec<Float> get() = fading(React)

    /** E2: fills, checks and what is emphasized. */
    val tint: FiniteAnimationSpec<Float> get() = fading(Tint)

    /** E3: large areas. */
    val tintLarge: FiniteAnimationSpec<Float> get() = fading(TintLarge)

    // Curves with a duration in milliseconds, for what moves.

    fun enter(ms: Int, after: Int = 0): FiniteAnimationSpec<Float> = curve(ms, after, Enter)
    fun move(ms: Int, after: Int = 0): FiniteAnimationSpec<Float> = curve(ms, after, Move)
    fun exit(ms: Int, after: Int = 0): FiniteAnimationSpec<Float> = curve(ms, after, Exit)
    fun through(ms: Int, after: Int = 0): FiniteAnimationSpec<Float> = curve(ms, after, Through)

    /** An even change of opacity or colour. */
    fun fade(ms: Int, after: Int = 0): FiniteAnimationSpec<Float> =
        if (isReduced) tween(minOf(ms, REDUCED_FADE), easing = LinearEasing) else tween(ms, after, LinearEasing)

    /** For the rows of a list that make room for each other. */
    fun place(ms: Int): FiniteAnimationSpec<IntOffset> = if (isReduced) snap() else tween(ms, easing = Move)

    private fun moving(spring: FiniteAnimationSpec<Float>) = if (isReduced) snap() else spring
    private fun fading(spring: FiniteAnimationSpec<Float>) = if (isReduced) tween(REDUCED_TINT, easing = LinearEasing) else spring
    private fun curve(ms: Int, after: Int, easing: Easing): FiniteAnimationSpec<Float> = if (isReduced) snap() else tween(ms, after, easing)

    private val Enter = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    private val Move = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    private val Exit = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    private val Through = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

    // Within a hundredth of the way they are there.
    private val ShapeBack = spring(0.6f, 1400f, 0.01f)
    private val Travel = spring(0.8f, 700f, 0.01f)
    private val Land = spring(0.8f, 300f, 0.01f)
    private val React = spring(1f, 3800f, 0.01f)
    private val Tint = spring(1f, 1900f, 0.01f)
    private val TintLarge = spring(1f, 800f, 0.01f)

    private const val REDUCED_TINT = 60
    private const val REDUCED_FADE = 85

    /** The seek wave moves by one wavelength in this time of a song. */
    const val WAVE = 1600
}
