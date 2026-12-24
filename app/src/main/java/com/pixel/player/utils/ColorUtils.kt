package com.pixel.player.utils

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Luminance at which black and white have the same WCAG contrast. */
private const val EqualContrastLuminance = 0.179f

/** Black or white, whichever has the higher contrast on [color]. */
fun getContrastColor(color: Color): Color =
    if (color.luminance() > EqualContrastLuminance) Color.Black else Color.White
