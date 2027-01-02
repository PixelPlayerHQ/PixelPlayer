package com.pixel.player.desktop.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing

/** Durations in milliseconds and the one easing that everything but the wave uses. */
object Motion {
    val Easing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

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
