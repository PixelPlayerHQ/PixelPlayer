package com.pixel.player.desktop.ui.folders

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Palette
import com.pixel.player.desktop.ui.components.Cover
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** A folder that leans open, with up to two covers between its back and its pocket. */
@Composable
internal fun FolderPicture(coverIds: List<Long>, isAccent: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Box(modifier.size(90.dp, 62.dp)) {
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val back = backPath(size)
                onDrawBehind { drawPath(back, palette[ColorRole.Tonal]) }
            },
        )
        coverIds.getOrNull(0)?.let { Cover(it, 53.dp, 6.dp, Modifier.offset(10.dp, 1.dp).rotate(-11f).size(53.dp)) }
        coverIds.getOrNull(1)?.let { Cover(it, 53.dp, 6.dp, Modifier.offset(33.dp, (-7).dp).rotate(9f).size(53.dp)) }
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val pocket = pocketPath(size)
                val color = palette[if (isAccent) ColorRole.Accent else ColorRole.Primary]
                // At 165 degrees, as in CSS.
                val angle = 165 * PI / 180
                val reach = Offset(sin(angle).toFloat(), -cos(angle).toFloat()) * (size.height * 0.4f)
                val centre = Offset(size.width / 2, size.height * 0.62f)
                val brush = Brush.linearGradient(listOf(lerp(color, Color.White, 0.17f), color), centre - reach, centre + reach)
                onDrawBehind {
                    drawPath(pocket.path, brush)
                    drawLine(Color.White, pocket.edgeStart, pocket.edgeEnd, 1.dp.toPx(), alpha = 0.27f)
                }
            },
        )
    }
}

/** The back with its tab, whose right side slopes. */
private fun Density.backPath(size: Size) = Path().apply {
    addRoundRect(
        RoundRect(
            0f, 0f, size.width, size.height,
            CornerRadius(6.dp.toPx()), CornerRadius(8.dp.toPx()), CornerRadius(12.dp.toPx()), CornerRadius(12.dp.toPx()),
        ),
    )
    val top = (-8).dp.toPx()
    val bottom = 7.dp.toPx()
    val end = 37.dp.toPx()
    val round = 7.dp.toPx()
    val slope = (bottom - top) * tan(26 * PI / 180).toFloat()
    val tab = Path().apply {
        moveTo(0f, bottom)
        lineTo(0f, top + round)
        quadraticTo(0f, top, round, top)
        lineTo(end - slope * 0.2f - round, top)
        quadraticTo(end - slope * 0.2f, top, end + slope * 0.1f, top + round * 0.8f)
        lineTo(end + slope, bottom)
        close()
    }
    addPath(tab)
}

private class Pocket(val path: Path, val edgeStart: Offset, val edgeEnd: Offset)

/** The front. It leans towards the viewer, so that it is wider at its top. */
private fun Density.pocketPath(size: Size): Pocket {
    val bottomInset = (-2).dp.toPx()
    val topInset = (-6).dp.toPx()
    val top = 14.dp.toPx()
    val bottom = size.height
    val upper = 8.dp.toPx()
    val lower = 12.dp.toPx()
    val side = (topInset - bottomInset) / (bottom - top)
    fun left(y: Float) = topInset - side * (y - top)
    val path = Path().apply {
        moveTo(topInset + upper, top)
        lineTo(size.width - topInset - upper, top)
        quadraticTo(size.width - topInset, top, size.width - left(top + upper), top + upper)
        lineTo(size.width - left(bottom - lower), bottom - lower)
        quadraticTo(size.width - bottomInset, bottom, size.width - bottomInset - lower, bottom)
        lineTo(bottomInset + lower, bottom)
        quadraticTo(bottomInset, bottom, left(bottom - lower), bottom - lower)
        lineTo(left(top + upper), top + upper)
        quadraticTo(topInset, top, topInset + upper, top)
        close()
    }
    val line = top + 0.5.dp.toPx()
    return Pocket(path, Offset(topInset + upper, line), Offset(size.width - topInset - upper, line))
}

/** The quiet fill of tiles on the library surface. */
internal fun wellColor(palette: Palette) = ColorProducer {
    lerp(palette[ColorRole.Surface], palette[ColorRole.Raised], if (palette.colors.isDark) 0.44f else 0.53f)
}
