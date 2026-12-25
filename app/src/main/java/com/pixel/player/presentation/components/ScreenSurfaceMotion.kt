package com.pixel.player.presentation.components

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.material3.MotionScheme
import com.pixel.player.presentation.navigation.ScreenMotionRole

/**
 * Full-screen back navigation, in the manner of the AOSP Settings app. While the finger drags,
 * the leaving screen zooms out and drifts toward the side the swipe is heading; on commit it always
 * leaves to the right while fading. The screen behind zooms in from well below full size until it
 * fills the display, staying blurred and dimmed until the leaving screen is gone.
 *
 * Gesture phase is linear in the gesture's own progress (the surface follows the finger). Only the
 * committed phase is eased, by the Material 3 Expressive motion scheme's springs.
 */
internal object ScreenSurfaceMotion {
    /** Sideways drift of the leaving screen at full gesture progress, as a fraction of its width. */
    private const val GestureTravel = .06f

    /** How much the leaving screen shrinks at full gesture progress. */
    private const val GestureShrink = .31f

    /** Further sideways travel from release to the end of the dismissal. */
    private const val CommitTravel = .55f

    /** Scale of the screen behind at the start of the gesture; it reaches 1 as the back completes. */
    private const val ReturnStartScale = .86f

    /** Share of the commit during which the screen behind keeps its full blur and dim. */
    private const val BehindClearDelay = .6f

    /** How much of the palette's primary colour the blurred layer over the screen behind carries. */
    const val BlurScrimTint = .3f

    /** Strength of the blurred layer. The blur itself does most of the separating work. */
    const val BlurScrimAlpha = .4f

    /** Without blur the layer is a plain, barely tinted dark one that has to separate the screens alone. */
    const val ContrastScrimTint = .12f
    const val ContrastScrimAlpha = .55f

    /** How far each screen follows the finger's vertical movement, and the most it may travel. */
    private const val LeavingFollowGain = .3f
    private const val LeavingFollowMaxDp = 48f
    private const val BehindFollowGain = .12f
    private const val BehindFollowMaxDp = 24f

    /** Gesture progress at which the vertical follow is fully engaged; below it, it ramps in. */
    private const val FollowRamp = .2f

    private val scheme = MotionScheme.expressive()

    /** Positions and scales: the scheme's default spatial spring. */
    val spatial: SpringProgress by lazy { SpringProgress(scheme.defaultSpatialSpec()) }

    /** Opacity: the scheme's slow effects spring, which never overshoots. */
    val effects: SpringProgress by lazy { SpringProgress(scheme.slowEffectsSpec()) }

    fun exitScale(close: Float, backProgress: Float): Float =
        1f - GestureShrink * backProgress - .18f * close

    /**
     * Offset as a fraction of the screen width. [direction] (+1 right, -1 left) is the side the
     * swipe started from and only shapes the drag; the committed end point is always on
     * [exitSide], so a swipe from the other side blends from its drift into the same exit.
     * [slide] is [exitSlide] of the released fraction.
     */
    fun exitHorizontalTravel(slide: Float, backProgress: Float, direction: Int, exitSide: Int = 1): Float =
        direction * GestureTravel * backProgress * (1f - slide) +
            exitSide * (GestureTravel * backProgress + CommitTravel) * slide

    /** Zoom-out of the leaving screen: the scheme's spatial spring over the released fraction. */
    fun exitClose(commit: Float): Float = spatial.transform(commit)

    /**
     * Sideways exit. It starts softly (the drag's drift decelerates, turns and only then picks up
     * the exit), so a swipe from the right does not snap from left to right.
     */
    fun exitSlide(commit: Float): Float = spatial.transform(smooth(commit))

    /** Opacity of the leaving screen, 1 once it is gone; follows the slide so it fades as it moves. */
    fun exitFade(commit: Float): Float = effects.transform(smooth(commit))

    /** Eases the vertical follow in with the gesture, so it is exactly 0 at rest and when cancelled. */
    fun verticalFollow(backProgress: Float): Float = (backProgress / FollowRamp).coerceIn(0f, 1f)

    /** Slight vertical offset of the leaving screen for a finger [dragPx] from where the swipe began. */
    fun leavingFollow(dragPx: Float, density: Float): Float =
        (dragPx * LeavingFollowGain).coerceIn(-LeavingFollowMaxDp * density, LeavingFollowMaxDp * density)

    /** The screen behind follows too, only more gently. */
    fun behindFollow(dragPx: Float, density: Float): Float =
        (dragPx * BehindFollowGain).coerceIn(-BehindFollowMaxDp * density, BehindFollowMaxDp * density)

    /** [progress] is the gesture's progress until release, then the eased path to 1. */
    fun returnScale(progress: Float): Float =
        ReturnStartScale + (1f - ReturnStartScale) * progress

    /**
     * 0 while the screen behind must stay fully blurred and dimmed, 1 once it is clear. [commitFraction]
     * is the released part of the dismissal; clearing starts once the leaving screen has gone and
     * eases in and out, so the blur never pops.
     */
    fun behindClear(commitFraction: Float): Float =
        effects.transform(smooth((commitFraction - BehindClearDelay) / (1f - BehindClearDelay)))

    private fun smooth(fraction: Float): Float {
        val x = fraction.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /**
     * Opacity of a surface when the user turned animations off: nothing moves, scales or follows
     * the finger. The entering and the leaving screen only cross-fade on the transition's linear
     * clock, so a back swipe still shows what is behind it and continues from where it was released.
     */
    fun reducedMotionAlpha(role: ScreenMotionRole?, visibility: Float): Float = when (role) {
        ScreenMotionRole.Reveal, ScreenMotionRole.Dismiss -> visibility.coerceIn(0f, 1f)
        ScreenMotionRole.Recede, ScreenMotionRole.Return, null -> 1f
    }

    /** The finger's own 0..1 progress, from a transition that only gives the gesture its first [share]. */
    fun gestureProgress(progress: Float, share: Float): Float = (progress / share).coerceIn(0f, 1f)

    /** Continues from the sought frame at release to the end, eased by [spatial]. */
    fun returnProgress(progress: Float, progressAtRelease: Float, committed: Boolean, share: Float = 1f): Float {
        if (!committed) return gestureProgress(progress, share)
        val released = gestureProgress(progressAtRelease, share)
        return released + (1f - released) *
            spatial.transform(FloatingSurfaceMotion.releaseFraction(progress, progressAtRelease))
    }
}

/**
 * A spring's step response, normalised so a 0..1 fraction of a transition's linear clock maps onto
 * the spring's whole life. Sampled once, so evaluating it per frame allocates nothing.
 */
internal class SpringProgress(spec: FiniteAnimationSpec<Float>) {
    private val samples: FloatArray

    init {
        val vectorized = spec.vectorize(Float.VectorConverter)
        val start = AnimationVector1D(0f)
        val end = AnimationVector1D(1f)
        val duration = vectorized.getDurationNanos(start, end, start)
        samples = FloatArray(Resolution + 1) { i ->
            vectorized.getValueFromNanos(duration * i / Resolution, start, end, start).value
        }
        samples[Resolution] = 1f
    }

    fun transform(fraction: Float): Float {
        val position = fraction.coerceIn(0f, 1f) * Resolution
        val index = position.toInt().coerceAtMost(Resolution - 1)
        val low = samples[index]
        return low + (samples[index + 1] - low) * (position - index)
    }

    private companion object {
        const val Resolution = 96
    }
}
