package com.pixel.player.presentation.components.scoped

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/**
 * Outline for the elevation shadow of a card whose top and bottom corners differ: a round rect
 * with the larger of the two radii in all corners.
 *
 * Skia keeps the blurred shadow of a single-radius round rect, but blurs the shadow of any other
 * outline again in every frame that redraws the window. With the smaller radius, a dark corner of
 * the shadow would show outside the card's rounder edge.
 *
 * Four corners of the larger radius do not fit a card less than twice as high. Next to a smaller
 * radius the card still draws that one larger than half its height, so the shadow then takes both.
 */
internal class CardShadowShape(
    private val topRadiusProvider: () -> Dp,
    private val bottomRadiusProvider: () -> Dp
) : Shape {
    private var cachedSize = Size.Unspecified
    private var cachedTopPx = Float.NaN
    private var cachedBottomPx = Float.NaN
    private var cachedOutline: Outline? = null

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val cardTopPx = with(density) { topRadiusProvider().toPx() }.coerceAtLeast(0f)
        val cardBottomPx = with(density) { bottomRadiusProvider().toPx() }.coerceAtLeast(0f)
        val largerPx = maxOf(cardTopPx, cardBottomPx)
        val halfPx = size.minDimension / 2f
        val needsBoth = largerPx > halfPx && cardTopPx != cardBottomPx
        val topPx = if (needsBoth) cardTopPx else minOf(largerPx, halfPx)
        val bottomPx = if (needsBoth) cardBottomPx else topPx

        val existing = cachedOutline
        if (existing != null &&
            cachedSize == size &&
            cachedTopPx == topPx &&
            cachedBottomPx == bottomPx
        ) {
            return existing
        }

        val topCorner = CornerRadius(topPx)
        val bottomCorner = CornerRadius(bottomPx)
        val outline = Outline.Rounded(
            RoundRect(
                rect = size.toRect(),
                topLeft = topCorner,
                topRight = topCorner,
                bottomRight = bottomCorner,
                bottomLeft = bottomCorner
            )
        )
        cachedSize = size
        cachedTopPx = topPx
        cachedBottomPx = bottomPx
        cachedOutline = outline
        return outline
    }
}
