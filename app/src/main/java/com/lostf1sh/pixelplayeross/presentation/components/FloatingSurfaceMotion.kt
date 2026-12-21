package com.lostf1sh.pixelplayeross.presentation.components

/** Geometry shared by the floating card and full-screen navigation surfaces. */
internal object FloatingSurfaceMotion {
    const val CornerRadiusDp = 26f
    const val SwipeTravelDp = 20f

    fun scale(reveal: Float, backProgress: Float): Float =
        .94f + .06f * reveal - .08f * backProgress

    fun verticalTravel(reveal: Float, backProgress: Float): Float =
        .4f * (1f - reveal) + .12f * backProgress

    /** Continue closing from the last sought frame without jumping when the stack pops. */
    fun releaseFraction(progress: Float, progressAtRelease: Float): Float =
        if (progressAtRelease >= 1f) 1f
        else ((progress - progressAtRelease) / (1f - progressAtRelease)).coerceIn(0f, 1f)
}
