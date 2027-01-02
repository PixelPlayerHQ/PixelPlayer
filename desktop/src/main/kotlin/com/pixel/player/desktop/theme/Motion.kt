package com.pixel.player.desktop.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween as composeTween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Durations in milliseconds and the one easing that everything but the wave uses. */
object Motion {
    private val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** The setting of the system. States then change at once, and the seek wave stands still. */
    var isReduced: Boolean by mutableStateOf(false)

    /** One of the durations below with the easing of the app, or no animation at all. */
    fun <T> tween(durationMs: Int): FiniteAnimationSpec<T> =
        if (isReduced) snap() else composeTween(durationMs, easing = easing)

    /** Hover, focus and checked states: fill and foreground only. */
    const val STATE = 140
    const val THUMB = 130
    const val ALBUM_HOVER = 200
    const val PLAY_SHAPE = 220
    const val PANEL = 220
    /** A new song or the expanded player: artwork and colours. */
    const val TRACK = 280
    const val LYRIC = 240
    /** The seek wave moves by one wavelength in this time. */
    const val WAVE = 1600
}
