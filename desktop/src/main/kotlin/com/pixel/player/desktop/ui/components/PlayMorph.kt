package com.pixel.player.desktop.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.hypot

/**
 * The triangle of play turning into the two bars of pause. The triangle is cut in two, and each of
 * its halves becomes a bar: top, outer, bottom and inner edge go to the same edge of the bar. Both
 * are one path, so that no line shows where they touch.
 */
internal class PlayMorph {
    private val path = Path().apply { fillType = PathFillType.NonZero }

    /** Into the square of [size] pixels at [topLeft], from play at 0 to pause at 1. */
    fun DrawScope.draw(color: Color, size: Float, topLeft: Offset, toPause: Float) {
        when {
            toPause <= 0f -> with(Glyph.Play) { draw(color, size, topLeft) }
            toPause >= 1f -> with(Glyph.Pause) { draw(color, size, topLeft) }
            else -> {
                path.rewind()
                for (half in Halves) half.addTo(path, toPause)
                withTransform({
                    translate(topLeft.x, topLeft.y)
                    scale(size / 24f, size / 24f, Offset.Zero)
                }) { drawPath(path, color) }
            }
        }
    }
}

/** The same number of points on both outlines, from the upper left corner clockwise. */
private class Half(private val play: List<Offset>, private val pause: List<Offset>) {
    fun addTo(path: Path, fraction: Float) {
        for (point in play.indices) {
            val x = play[point].x + (pause[point].x - play[point].x) * fraction
            val y = play[point].y + (pause[point].y - play[point].y) * fraction
            if (point == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }
}

private val Halves: List<Half> by lazy(LazyThreadSafetyMode.NONE) {
    val outline = Glyph.Play.path.outline()
    val apex = outline.maxBy { it.x }
    val left = outline.filter { it.x <= CUT }
    val upper = Offset(CUT, outline.filter { it.y < apex.y }.minBy { kotlin.math.abs(it.x - CUT) }.y)
    val lower = Offset(CUT, outline.filter { it.y > apex.y }.minBy { kotlin.math.abs(it.x - CUT) }.y)
    val leftTop = left.minBy { it.x + it.y }
    val leftBottom = left.minBy { it.x - it.y }
    listOf(
        Half(
            along(outline.between(leftTop, upper), listOf(upper, lower), outline.between(lower, leftBottom), outline.between(leftBottom, leftTop)),
            bar(6f, 9.8f),
        ),
        Half(
            along(outline.between(upper, apex), listOf(apex, apex), outline.between(apex, lower), listOf(lower, upper)),
            bar(14.2f, 18f),
        ),
    )
}

private fun bar(left: Float, right: Float): List<Offset> {
    val outline = Path().apply { addRoundRect(RoundRect(left, 3.8f, right, 20.2f, CornerRadius(1.9f))) }.outline()
    val topLeft = outline.minBy { it.x + it.y }
    val topRight = outline.maxBy { it.x - it.y }
    val bottomRight = outline.maxBy { it.x + it.y }
    val bottomLeft = outline.minBy { it.x - it.y }
    return along(
        outline.between(topLeft, topRight),
        outline.between(topRight, bottomRight),
        outline.between(bottomRight, bottomLeft),
        outline.between(bottomLeft, topLeft),
    )
}

/** Many points of the only contour, clockwise. */
private fun Path.outline(): List<Offset> {
    val measure = PathMeasure().also { it.setPath(this, forceClosed = true) }
    val points = List(OUTLINE) { measure.getPosition(measure.length * it / OUTLINE) }
    val area = points.indices.sumOf { at ->
        val next = points[(at + 1) % points.size]
        (points[at].x * next.y - next.x * points[at].y).toDouble()
    }
    return if (area > 0) points else points.reversed()
}

/** From the point next to [start] to the one next to [end], in the direction of the list. */
private fun List<Offset>.between(start: Offset, end: Offset): List<Offset> {
    fun indexOf(point: Offset) = indices.minBy { (this[it] - point).getDistanceSquared() }
    val first = indexOf(start)
    val count = (indexOf(end) - first).mod(size)
    return listOf(start) + List(count) { this[(first + it + 1) % size] } + end
}

/** [STEPS] points on each of the edges, as far from each other as they can be. */
private fun along(vararg edges: List<Offset>): List<Offset> = edges.flatMap { edge ->
    val lengths = edge.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }
    val total = lengths.sum()
    List(STEPS) { step ->
        var rest = total * step / STEPS
        val part = lengths.indexOfFirst { length -> (rest <= length).also { if (!it) rest -= length } }.coerceAtLeast(0)
        val length = lengths[part]
        if (length == 0f) edge[part] else edge[part] + (edge[part + 1] - edge[part]) * (rest / length)
    }
}

/** Where the triangle is cut, on the grid of the icons. */
private const val CUT = 11.5f
private const val STEPS = 12
private const val OUTLINE = 960
