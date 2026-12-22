package com.lostf1sh.pixelplayeross.presentation.components.scoped

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.boundingRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import kotlin.math.floor

/** The pair of player card corners that a [PlayerCardClipShape] rounds. */
internal enum class PlayerCardCorners { Top, Bottom }

/**
 * One of the two clips that together cut the player card to the outline of [card].
 *
 * The card's top and bottom radii differ. A platform round-rect outline has a single radius and
 * Skia has no shader clip for two, so clipping to [card] directly makes HWUI rasterise a card-sized
 * mask on the CPU and upload it in every frame that resizes the card. Each of these shapes rounds
 * one pair of corners with one radius and reaches past the opposite edge, where the other shape
 * does the cutting.
 *
 * Smooth corners are an arbitrary path that cannot be split this way. The top shape then clips to
 * that path and the bottom shape clips nothing.
 *
 * @param card must return the same outline instance until its geometry changes; the clip outline is
 * cached against it.
 */
internal class PlayerCardClipShape(
    private val card: Shape,
    private val corners: PlayerCardCorners
) : Shape {
    private var cachedCardOutline: Outline? = null
    private var cachedOutline: Outline? = null

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val cardOutline = card.createOutline(size, layoutDirection, density)
        val existing = cachedOutline
        if (existing != null && cachedCardOutline === cardOutline) return existing

        val outline = when {
            cardOutline is Outline.Rounded -> {
                val clip = cardOutline.roundRect.singleRadiusClip(corners)
                if (clip === cardOutline.roundRect) cardOutline else Outline.Rounded(clip)
            }
            corners == PlayerCardCorners.Top -> cardOutline
            else -> Outline.Rectangle(size.toRect().inflate(1f))
        }

        cachedCardOutline = cardOutline
        cachedOutline = outline
        return outline
    }
}

/**
 * Returns the round rect that gives this card its [corners] with one radius in all four corners.
 * Intersecting the results for both pairs gives this round rect back, except that a radius of at
 * most one pixel next to a larger one becomes square.
 *
 * The clip with the larger radius reaches a full radius past the opposite edge. The clip with the
 * smaller one must reach less than its radius: Skia merges two round-rect clips whenever their
 * intersection is a round rect, which would restore the two-radius clip. Reaching less leaves the
 * card's corner outside the smaller clip's arc, which rules the merge out, and the larger radius
 * still hides that arc.
 */
internal fun RoundRect.singleRadiusClip(corners: PlayerCardCorners): RoundRect {
    val topRadius = topLeftCornerRadius.x
    val bottomRadius = bottomLeftCornerRadius.x
    val isTop = corners == PlayerCardCorners.Top
    if (topRadius == bottomRadius) {
        if (isTop) return this
        return RoundRect(boundingRect.inflate(1f), cornerRadius = CornerRadius.Zero)
    }

    // Skia shrinks all radii of a round rect together when they do not fit; apply the same factor
    // before the radii end up in separate, taller round rects.
    val fit = minOf(
        1f,
        height / (topRadius + bottomRadius),
        width / (2f * maxOf(topRadius, bottomRadius))
    )
    val ownRadius = (if (isTop) topRadius else bottomRadius) * fit
    val otherRadius = (if (isTop) bottomRadius else topRadius) * fit

    // Platform outlines have integer bounds, so the reach is a whole number of pixels.
    val radius: Float
    val reach: Float
    if (ownRadius > otherRadius) {
        radius = ownRadius
        reach = ceil(ownRadius)
    } else if (ownRadius > 1f) {
        radius = ownRadius
        reach = floor(ownRadius - 0.5f).coerceAtLeast(1f)
    } else {
        radius = 0f
        reach = 1f
    }

    return if (isTop) {
        RoundRect(left, top, right, bottom + reach, cornerRadius = CornerRadius(radius))
    } else {
        RoundRect(left, top - reach, right, bottom, cornerRadius = CornerRadius(radius))
    }
}
