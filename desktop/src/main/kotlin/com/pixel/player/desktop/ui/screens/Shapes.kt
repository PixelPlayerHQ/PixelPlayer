package com.pixel.player.desktop.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Path
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The twelve-sided cookie in a square of [side] pixels. Build it once per size. */
internal fun cookiePath(side: Float) = Path().apply {
    for (step in 0 until COOKIE_STEPS) {
        val angle = 2 * PI * step / COOKIE_STEPS
        val radius = 0.479 + 0.021 * cos(12 * angle)
        val x = (side * (0.5 + sin(angle) * radius)).toFloat()
        val y = (side * (0.5 + cos(angle) * radius)).toFloat()
        if (step == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** The role at [alpha], for a fill that lets the surface below show. */
@Composable
internal fun ColorRole.producer(alpha: Float): ColorProducer {
    val palette = LocalPalette.current
    return remember(palette, this, alpha) { ColorProducer { palette[this].copy(alpha = alpha) } }
}

/** Quiet fill of buttons on a coloured surface. */
internal const val SHADE_ALPHA = 0.08f

private const val COOKIE_STEPS = 480
