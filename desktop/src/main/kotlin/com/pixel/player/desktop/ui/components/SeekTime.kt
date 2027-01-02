package com.pixel.player.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.ui.Strings

/**
 * The time that a click at [pointerX] would seek to, in a small label above the thumb of a seek bar.
 * It draws outside of the element, so it must come before any modifier that clips.
 */
@Composable
internal fun Modifier.seekTime(pointerX: FloatState, durationMs: Long, thumb: Dp): Modifier {
    val palette = LocalPalette.current
    val measurer = rememberTextMeasurer(cacheSize = 1)
    return drawWithCache {
        var shownSecond = -1L
        var text: TextLayoutResult? = null
        val line = Stroke(1.dp.toPx())
        val radius = CornerRadius(8.dp.toPx())
        val side = 8.dp.toPx()
        val above = 5.dp.toPx()
        val bottom = size.height / 2 - thumb.toPx() / 2 - 8.dp.toPx()
        onDrawWithContent {
            drawContent()
            val x = pointerX.floatValue.coerceIn(0f, size.width)
            val second = (x / size.width * durationMs).toLong() / 1000
            val layout = text?.takeIf { second == shownSecond }
                ?: measurer.measure(Strings.time(second * 1000), Type.SmallTime).also {
                    shownSecond = second
                    text = it
                }
            val box = Size(layout.size.width + side * 2, layout.size.height + above * 2)
            val corner = Offset(x - box.width / 2, bottom - box.height)
            drawRoundRect(palette[ColorRole.Popup], corner, box, radius)
            drawRoundRect(palette[ColorRole.Line], corner, box, radius, line)
            drawText(layout, palette[ColorRole.Ink], Offset(corner.x + side, corner.y + above))
        }
    }
}
