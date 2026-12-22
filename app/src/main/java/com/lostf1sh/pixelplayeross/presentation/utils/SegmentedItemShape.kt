package com.lostf1sh.pixelplayeross.presentation.utils

import android.os.Build
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object SegmentedItemShapeDefaults {
    val InnerCornerRadius: Dp = 8.dp
    val LibraryOuterCornerRadius: Dp = 24.dp
    val SongOuterCornerRadius: Dp = LibraryOuterCornerRadius
    val CardOuterCornerRadius: Dp = 16.dp

    val LibraryContainerShape = RoundedCornerShape(LibraryOuterCornerRadius)

    val MiddleShape = RoundedCornerShape(InnerCornerRadius)

    val SongSingleShape = RoundedCornerShape(SongOuterCornerRadius)
    val SongTopShape = RoundedCornerShape(
        topStart = SongOuterCornerRadius,
        topEnd = SongOuterCornerRadius,
        bottomStart = InnerCornerRadius,
        bottomEnd = InnerCornerRadius
    )
    val SongBottomShape = RoundedCornerShape(
        topStart = InnerCornerRadius,
        topEnd = InnerCornerRadius,
        bottomStart = SongOuterCornerRadius,
        bottomEnd = SongOuterCornerRadius
    )

    val CardSingleShape = RoundedCornerShape(CardOuterCornerRadius)
    val CardTopShape = RoundedCornerShape(
        topStart = CardOuterCornerRadius,
        topEnd = CardOuterCornerRadius,
        bottomStart = InnerCornerRadius,
        bottomEnd = InnerCornerRadius
    )
    val CardBottomShape = RoundedCornerShape(
        topStart = InnerCornerRadius,
        topEnd = InnerCornerRadius,
        bottomStart = CardOuterCornerRadius,
        bottomEnd = CardOuterCornerRadius
    )

    private val cardGridShapes: Array<RoundedCornerShape> = Array(16) { mask ->
        RoundedCornerShape(
            topStart = if (mask and 1 != 0) CardOuterCornerRadius else InnerCornerRadius,
            topEnd = if (mask and 2 != 0) CardOuterCornerRadius else InnerCornerRadius,
            bottomStart = if (mask and 4 != 0) CardOuterCornerRadius else InnerCornerRadius,
            bottomEnd = if (mask and 8 != 0) CardOuterCornerRadius else InnerCornerRadius
        )
    }

    private val songGridShapes: Array<RoundedCornerShape> = Array(16) { mask ->
        RoundedCornerShape(
            topStart = if (mask and 1 != 0) SongOuterCornerRadius else InnerCornerRadius,
            topEnd = if (mask and 2 != 0) SongOuterCornerRadius else InnerCornerRadius,
            bottomStart = if (mask and 4 != 0) SongOuterCornerRadius else InnerCornerRadius,
            bottomEnd = if (mask and 8 != 0) SongOuterCornerRadius else InnerCornerRadius
        )
    }

    internal fun cardGridShape(mask: Int): RoundedCornerShape = cardGridShapes[mask]
    internal fun songGridShape(mask: Int): RoundedCornerShape = songGridShapes[mask]

    internal val SongSingleStartHalf = RoundedCornerShape(SongOuterCornerRadius, 0.dp, 0.dp, SongOuterCornerRadius)
    internal val SongSingleEndHalf = RoundedCornerShape(0.dp, SongOuterCornerRadius, SongOuterCornerRadius, 0.dp)
    internal val SongTopStartHalf = RoundedCornerShape(SongOuterCornerRadius, 0.dp, 0.dp, InnerCornerRadius)
    internal val SongTopEndHalf = RoundedCornerShape(0.dp, SongOuterCornerRadius, InnerCornerRadius, 0.dp)
    internal val SongBottomStartHalf = RoundedCornerShape(InnerCornerRadius, 0.dp, 0.dp, SongOuterCornerRadius)
    internal val SongBottomEndHalf = RoundedCornerShape(0.dp, InnerCornerRadius, SongOuterCornerRadius, 0.dp)
    internal val MiddleStartHalf = RoundedCornerShape(InnerCornerRadius, 0.dp, 0.dp, InnerCornerRadius)
    internal val MiddleEndHalf = RoundedCornerShape(0.dp, InnerCornerRadius, InnerCornerRadius, 0.dp)
}

/**
 * Segmented shape for an item of a [columns]-wide grid: the grid reads as one rectangle with
 * only its four outer corners rounded by [outerRadius]; every other corner gets [innerRadius].
 *
 * The bottom edge is per column, so with a partial last row the item above the empty cell
 * still closes its column and keeps the rectangle's bottom corner. A single item is rounded
 * on all four corners.
 */
fun getSegmentedGridItemShape(
    index: Int,
    count: Int,
    columns: Int,
    outerRadius: Dp,
    innerRadius: Dp = SegmentedItemShapeDefaults.InnerCornerRadius
): RoundedCornerShape {
    if (count <= 1 || columns <= 0) {
        return when (outerRadius) {
            SegmentedItemShapeDefaults.CardOuterCornerRadius -> SegmentedItemShapeDefaults.CardSingleShape
            SegmentedItemShapeDefaults.SongOuterCornerRadius -> SegmentedItemShapeDefaults.SongSingleShape
            else -> RoundedCornerShape(outerRadius)
        }
    }
    val column = index % columns
    val isTop = index < columns
    val isBottom = index + columns >= count
    val isLeft = column == 0
    val isRight = column == columns - 1
    if (innerRadius == SegmentedItemShapeDefaults.InnerCornerRadius) {
        val mask = (if (isTop && isLeft) 1 else 0) or
            (if (isTop && isRight) 2 else 0) or
            (if (isBottom && isLeft) 4 else 0) or
            (if (isBottom && isRight) 8 else 0)
        if (outerRadius == SegmentedItemShapeDefaults.CardOuterCornerRadius) {
            return SegmentedItemShapeDefaults.cardGridShape(mask)
        }
        if (outerRadius == SegmentedItemShapeDefaults.SongOuterCornerRadius) {
            return SegmentedItemShapeDefaults.songGridShape(mask)
        }
    }
    return RoundedCornerShape(
        topStart = if (isTop && isLeft) outerRadius else innerRadius,
        topEnd = if (isTop && isRight) outerRadius else innerRadius,
        bottomStart = if (isBottom && isLeft) outerRadius else innerRadius,
        bottomEnd = if (isBottom && isRight) outerRadius else innerRadius
    )
}

/**
 * Returns a [RoundedCornerShape] creating a segmented look for list items.
 *
 * - Single item (or count <= 1): all corners get [outerRadius].
 * - First item (index == 0): top corners get [outerRadius], bottom corners get [innerRadius].
 * - Last item (index == count - 1): top corners get [innerRadius], bottom corners get [outerRadius].
 * - Middle items: all corners get [innerRadius].
 *
 * The default radii return shared shape instances, so list items don't allocate a new shape
 * per composition.
 */
fun getSegmentedItemShape(
    index: Int,
    count: Int,
    outerRadius: Dp = SegmentedItemShapeDefaults.SongOuterCornerRadius,
    innerRadius: Dp = SegmentedItemShapeDefaults.InnerCornerRadius
): RoundedCornerShape {
    val usesDefaultInner = innerRadius == SegmentedItemShapeDefaults.InnerCornerRadius
    if (count <= 1) {
        return when (outerRadius) {
            SegmentedItemShapeDefaults.SongOuterCornerRadius -> SegmentedItemShapeDefaults.SongSingleShape
            SegmentedItemShapeDefaults.CardOuterCornerRadius -> SegmentedItemShapeDefaults.CardSingleShape
            else -> RoundedCornerShape(outerRadius)
        }
    }
    val isFirst = index == 0
    val isLast = index == count - 1

    return when {
        isFirst -> when {
            usesDefaultInner && outerRadius == SegmentedItemShapeDefaults.SongOuterCornerRadius ->
                SegmentedItemShapeDefaults.SongTopShape
            usesDefaultInner && outerRadius == SegmentedItemShapeDefaults.CardOuterCornerRadius ->
                SegmentedItemShapeDefaults.CardTopShape
            else -> RoundedCornerShape(
                topStart = outerRadius,
                topEnd = outerRadius,
                bottomStart = innerRadius,
                bottomEnd = innerRadius
            )
        }
        isLast -> when {
            usesDefaultInner && outerRadius == SegmentedItemShapeDefaults.SongOuterCornerRadius ->
                SegmentedItemShapeDefaults.SongBottomShape
            usesDefaultInner && outerRadius == SegmentedItemShapeDefaults.CardOuterCornerRadius ->
                SegmentedItemShapeDefaults.CardBottomShape
            else -> RoundedCornerShape(
                topStart = innerRadius,
                topEnd = innerRadius,
                bottomStart = outerRadius,
                bottomEnd = outerRadius
            )
        }
        usesDefaultInner -> SegmentedItemShapeDefaults.MiddleShape
        else -> RoundedCornerShape(innerRadius)
    }
}

/**
 * The start half of a segmented row shape: the row's start corners keep their radii and the
 * end corners are square, for a full-bleed piece that occupies the start of the row (the
 * album artwork in list view) and meets the next piece at a straight seam.
 *
 * Shaping each piece this way keeps the row's outer corners rounded even where the card's
 * own outline clip drops a side (see [clipCardCornersFallback]): a square piece drawn to the
 * row's edge would otherwise poke out past the corner the clip failed to cut.
 */
fun RoundedCornerShape.startHalfShape(): RoundedCornerShape = when {
    this === SegmentedItemShapeDefaults.MiddleShape -> SegmentedItemShapeDefaults.MiddleStartHalf
    this === SegmentedItemShapeDefaults.SongTopShape -> SegmentedItemShapeDefaults.SongTopStartHalf
    this === SegmentedItemShapeDefaults.SongBottomShape -> SegmentedItemShapeDefaults.SongBottomStartHalf
    this === SegmentedItemShapeDefaults.SongSingleShape -> SegmentedItemShapeDefaults.SongSingleStartHalf
    else -> RoundedCornerShape(
        topStart = topStart,
        topEnd = CornerSize(0.dp),
        bottomStart = bottomStart,
        bottomEnd = CornerSize(0.dp)
    )
}

/**
 * The end half of a segmented row shape: the row's end corners keep their radii and the
 * start corners are square, for a full-bleed piece that occupies the end of the row (the
 * title panel in album list view). See [startHalfShape].
 */
fun RoundedCornerShape.endHalfShape(): RoundedCornerShape = when {
    this === SegmentedItemShapeDefaults.MiddleShape -> SegmentedItemShapeDefaults.MiddleEndHalf
    this === SegmentedItemShapeDefaults.SongTopShape -> SegmentedItemShapeDefaults.SongTopEndHalf
    this === SegmentedItemShapeDefaults.SongBottomShape -> SegmentedItemShapeDefaults.SongBottomEndHalf
    this === SegmentedItemShapeDefaults.SongSingleShape -> SegmentedItemShapeDefaults.SongSingleEndHalf
    else -> RoundedCornerShape(
        topStart = CornerSize(0.dp),
        topEnd = topEnd,
        bottomStart = CornerSize(0.dp),
        bottomEnd = bottomEnd
    )
}

/**
 * For a card that already clips to [shape]: clips its non-uniform corners (segmented first/last
 * rows) where the card's own clip can't.
 *
 * Before API 33 a RenderNode can't clip to a non-uniform rounded outline, so the canvas is
 * clipped with the shape's path. From API 33 the card's outline clip handles every corner, and
 * any second clip around it (canvas path or layer) leaves the card's end side unclipped, which
 * squared the end corners of the first and last library rows, so nothing is added there.
 */
fun Modifier.clipCardCornersFallback(shape: Shape): Modifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) this else drawWithCache {
        val path = Path().apply {
            addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache))
        }
        onDrawWithContent { clipPath(path) { this@onDrawWithContent.drawContent() } }
    }
