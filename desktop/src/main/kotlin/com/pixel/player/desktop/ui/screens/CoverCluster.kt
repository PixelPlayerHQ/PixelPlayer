package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Palette
import com.pixel.player.desktop.ui.components.Glyph

/**
 * Five drawn covers in the shapes of the design, for a library that has none yet: a sunset over
 * waves, a record, a note, a mixer and a window. Flat and still, in the colours of the theme.
 */
@Composable
internal fun CoverCluster(modifier: Modifier) {
    val palette = LocalPalette.current
    Spacer(
        modifier.drawWithCache {
            val side = size.minDimension
            val sunset = Tile(side, 0.14f, 0.29f, 0.70f, 0.38f, -42f) { roundRect(it, it.height / 2) }
            val record = Tile(side, 0.04f, 0.03f, 0.25f, 0.25f, 13f) { addPath(cookiePath(it.width)) }
            val note = Tile(side, 0.80f, 0.48f, 0.20f, 0.20f, 0f) { addOval(Rect(Offset.Zero, it)) }
            val mixer = Tile(side, 0.61f, 0.74f, 0.24f, 0.24f, -14f) {
                val round = CornerRadius(it.width / 2)
                addRoundRect(RoundRect(0f, 0f, it.width, it.height, CornerRadius(it.width / 4), round, round, round))
            }
            val arcs = Tile(side, 0.04f, 0.77f, 0.20f, 0.20f, -19f) { roundRect(it, it.width * 0.22f) }
            val waves = List(3) { wavePath(sunset.size, it) }
            onDrawBehind {
                sunset.draw(this) { drawSunset(palette, it, waves) }
                record.draw(this) { drawRecord(palette, it) }
                note.draw(this) { drawNote(palette, it) }
                mixer.draw(this) { drawMixer(palette, it) }
                arcs.draw(this) { drawArcs(palette, it) }
            }
        },
    )
}

/** A shape at a place in the cluster, all in parts of its side, turned around its centre. */
private class Tile(side: Float, x: Float, y: Float, width: Float, height: Float, private val degrees: Float, outline: Path.(Size) -> Unit) {
    val size = Size(width * side, height * side)
    private val topLeft = Offset(x * side, y * side)
    private val path = Path().apply { outline(size) }

    /** [motif] gets the size of the tile, since that of its scope is the whole cluster. */
    inline fun draw(scope: DrawScope, motif: DrawScope.(Size) -> Unit) {
        val tile = size
        scope.withTransform({
            translate(topLeft.x, topLeft.y)
            rotate(degrees, Offset(tile.width / 2, tile.height / 2))
        }) {
            clipPath(path) { motif(tile) }
        }
    }
}

private fun Path.roundRect(size: Size, radius: Float) = addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(radius)))

/** One band of the sea. Every [row] is lower, starts elsewhere in the wave and covers the end of the one before. */
private fun wavePath(size: Size, row: Int) = Path().apply {
    val length = size.width / 2.6f
    val height = size.height * 0.05f
    var x = -length * (0.35f + row * 0.24f)
    val y = size.height * (0.58f + row * 0.145f)
    val end = if (row == 2) size.height else y + size.height * 0.28f
    moveTo(x, y)
    var direction = -1f
    while (x < size.width + length) {
        relativeQuadraticTo(length / 4, direction * height * 2, length / 2, 0f)
        direction = -direction
        x += length / 2
    }
    lineTo(x, end)
    lineTo(-length, end)
    close()
}

private fun DrawScope.drawSunset(palette: Palette, size: Size, waves: List<Path>) {
    drawRect(palette[ColorRole.Tonal], size = size)
    val sun = Offset(size.width * 0.66f, size.height * 0.46f)
    drawCircle(palette[ColorRole.Accent], size.height * 0.34f, sun, alpha = 0.22f)
    drawCircle(palette[ColorRole.Accent], size.height * 0.24f, sun)
    drawPath(waves[0], palette[ColorRole.Primary])
    drawPath(waves[1], palette[ColorRole.OnTonal])
    drawPath(waves[2], palette[ColorRole.Hero])
}

private fun DrawScope.drawRecord(palette: Palette, size: Size) {
    drawRect(palette[ColorRole.Accent], size = size)
    val centre = Offset(size.width / 2, size.height / 2)
    val dark = palette[ColorRole.OnAccent]
    drawCircle(dark, size.width * 0.37f, centre)
    val groove = Stroke(size.width * 0.012f)
    for (ring in 0..2) drawCircle(palette[ColorRole.Accent], size.width * (0.20f + ring * 0.05f), centre, alpha = 0.45f, style = groove)
    drawCircle(palette[ColorRole.Primary], size.width * 0.135f, centre)
    drawCircle(dark, size.width * 0.03f, centre)
}

private fun DrawScope.drawNote(palette: Palette, size: Size) {
    drawRect(palette[ColorRole.Primary], size = size)
    val side = size.width * 0.56f
    with(Glyph.Songs) { draw(palette[ColorRole.OnPrimary], side, Offset((size.width - side) / 2, (size.height - side) / 2)) }
}

private fun DrawScope.drawMixer(palette: Palette, size: Size) {
    drawRect(palette[ColorRole.Select], size = size)
    val width = size.width * 0.085f
    for (index in BarHeights.indices) {
        val x = size.width * (0.24f + index * 0.13f)
        val half = size.height * BarHeights[index] / 2
        drawLine(
            palette[if (index == 2) ColorRole.Accent else ColorRole.Primary],
            Offset(x, size.height / 2 - half),
            Offset(x, size.height / 2 + half),
            width,
            StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawArcs(palette: Palette, size: Size) {
    drawRect(palette[ColorRole.OnTonal], size = size)
    val corner = Offset(0f, size.height)
    drawCircle(palette[ColorRole.Primary], size.width * 0.86f, corner)
    drawCircle(palette[ColorRole.Tonal], size.width * 0.60f, corner)
    drawCircle(palette[ColorRole.Accent], size.width * 0.34f, corner)
}

private val BarHeights = floatArrayOf(0.20f, 0.42f, 0.56f, 0.34f, 0.16f)
