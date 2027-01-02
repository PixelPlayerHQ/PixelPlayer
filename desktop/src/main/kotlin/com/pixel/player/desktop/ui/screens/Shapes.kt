package com.pixel.player.desktop.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Path
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import kotlin.math.PI
import kotlin.math.abs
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

/** From the hero to the dock colour at an angle as in CSS. The dock colour is reached at [end] of the way. */
@Composable
internal fun Modifier.wash(degrees: Double, end: Float = 1f): Modifier {
    val palette = LocalPalette.current
    return drawWithCache {
        val angle = degrees * PI / 180
        val x = sin(angle).toFloat()
        val y = -cos(angle).toFloat()
        val reach = (abs(size.width * x) + abs(size.height * y)) / 2
        val centre = Offset(size.width / 2, size.height / 2)
        val step = Offset(x * reach, y * reach)
        val brush = Brush.linearGradient(0f to palette[ColorRole.Hero], end to palette[ColorRole.Dock], start = centre - step, end = centre + step)
        onDrawBehind { drawRect(brush) }
    }
}

/** Quiet fill of buttons on a coloured surface. */
internal const val SHADE_ALPHA = 0.08f

private const val COOKIE_STEPS = 480
