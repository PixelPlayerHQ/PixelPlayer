package com.pixel.player.desktop.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/** Corner radii. Like in CSS, all of them shrink by the same factor when two don't fit on an edge. */
@Immutable
data class Corners(val topStart: Dp, val topEnd: Dp, val bottomEnd: Dp, val bottomStart: Dp) {
    constructor(all: Dp) : this(all, all, all, all)

    val isUniform get() = topStart == topEnd && topEnd == bottomEnd && bottomEnd == bottomStart

    internal fun Density.addTo(path: Path, size: Size, inset: Float = 0f) {
        val topStart = topStart.toPx()
        val topEnd = topEnd.toPx()
        val bottomEnd = bottomEnd.toPx()
        val bottomStart = bottomStart.toPx()
        val fit = minOf(
            1f,
            min(size.width / (topStart + topEnd), size.width / (bottomStart + bottomEnd)),
            min(size.height / (topStart + bottomStart), size.height / (topEnd + bottomEnd)),
        )
        fun radius(value: Float) = CornerRadius((value * fit - inset).coerceAtLeast(0f))
        path.addRoundRect(
            RoundRect(
                inset, inset, size.width - inset, size.height - inset,
                radius(topStart), radius(topEnd), radius(bottomEnd), radius(bottomStart),
            ),
        )
    }

    companion object {
        val Pill = Corners(1000.dp)
        val LeadingTab = Corners(24.dp, 7.dp, 7.dp, 24.dp)
        val TrailingTab = Corners(7.dp, 24.dp, 24.dp, 7.dp)
    }
}

/** Draws [Corners] of one size again and again without building its path each time. */
internal class CornersCache {
    private val fill = Path()
    private val ring = Path()
    private var size = Size.Unspecified
    private var corners: Corners? = null

    fun fill(density: Density, corners: Corners, size: Size): Path = fill.also { prepare(density, corners, size) }

    /** The middle of a line of 2 dp inside the edge. */
    fun ring(density: Density, corners: Corners, size: Size): Path = ring.also { prepare(density, corners, size) }

    private fun prepare(density: Density, corners: Corners, size: Size) {
        if (this.size == size && this.corners == corners) return
        this.size = size
        this.corners = corners
        fill.rewind()
        ring.rewind()
        with(corners) {
            density.addTo(fill, size)
            density.addTo(ring, size, with(density) { 1.dp.toPx() })
        }
    }
}

