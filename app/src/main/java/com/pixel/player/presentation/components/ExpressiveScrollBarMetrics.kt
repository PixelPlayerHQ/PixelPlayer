package com.pixel.player.presentation.components

import com.pixel.player.utils.foldText

internal class AxisObservationTracker {
    private var trackedTotalItemsCount = -1
    private var trackedSpacingPx = Int.MIN_VALUE
    private var representativeStridePx = 1f
    private var representativeItemSizePx = 1f
    private var representativeStrideSampleCount = 0
    private var representativeItemSizeSampleCount = 0
    private val observedStridesPx = mutableMapOf<Int, Float>()
    private val observedItemSizesPx = mutableMapOf<Int, Float>()

    fun resetIfNeeded(totalItemsCount: Int, spacingPx: Int) {
        if (trackedTotalItemsCount == totalItemsCount && trackedSpacingPx == spacingPx) {
            return
        }

        trackedTotalItemsCount = totalItemsCount
        trackedSpacingPx = spacingPx
        representativeStridePx = 1f
        representativeItemSizePx = 1f
        representativeStrideSampleCount = 0
        representativeItemSizeSampleCount = 0
        observedStridesPx.clear()
        observedItemSizesPx.clear()
    }

    fun observeRepresentativeSample(
        strideSamplePx: Float?,
        itemSizeSamplePx: Float?
    ) {
        val normalizedStrideSamplePx = strideSamplePx?.coerceAtLeast(1f)
        val normalizedItemSizeSamplePx = itemSizeSamplePx?.coerceAtLeast(1f)

        if (normalizedStrideSamplePx == null && normalizedItemSizeSamplePx == null) {
            return
        }

        normalizedStrideSamplePx?.let { sample ->
            val currentCount = representativeStrideSampleCount
            representativeStrideSampleCount = currentCount + 1
            representativeStridePx =
                if (currentCount == 0) {
                    sample
                } else {
                    ((representativeStridePx * currentCount) + sample) / representativeStrideSampleCount
                }
        }

        normalizedItemSizeSamplePx?.let { sample ->
            val currentCount = representativeItemSizeSampleCount
            representativeItemSizeSampleCount = currentCount + 1
            representativeItemSizePx =
                if (currentCount == 0) {
                    sample
                } else {
                    ((representativeItemSizePx * currentCount) + sample) / representativeItemSizeSampleCount
                }
        }
    }

    fun observeItemSize(index: Int, sizePx: Float) {
        observedItemSizesPx[index] = sizePx.coerceAtLeast(1f)
    }

    fun observeStride(index: Int, stridePx: Float) {
        observedStridesPx[index] = stridePx.coerceAtLeast(1f)
    }

    fun representativeStridePx(fallbackStridePx: Float): Float {
        return if (representativeStrideSampleCount > 0) {
            representativeStridePx
        } else {
            fallbackStridePx.coerceAtLeast(1f)
        }
    }

    fun representativeItemSizePx(fallbackItemSizePx: Float): Float {
        return if (representativeItemSizeSampleCount > 0) {
            representativeItemSizePx
        } else {
            fallbackItemSizePx.coerceAtLeast(1f)
        }
    }

    fun distanceBeforeIndex(index: Int, representativeStridePx: Float): Float {
        if (index <= 0) return 0f

        var correctionPx = 0f
        observedStridesPx.forEach { (observedIndex, observedStridePx) ->
            if (observedIndex < index) {
                correctionPx += observedStridePx - representativeStridePx
            }
        }

        return ((index * representativeStridePx) + correctionPx).coerceAtLeast(0f)
    }

    fun itemSizePx(index: Int, representativeItemSizePx: Float): Float {
        return observedItemSizesPx[index] ?: representativeItemSizePx.coerceAtLeast(1f)
    }
}

/** Where a fast-scroll drag puts the list: the first visible item and how far it is scrolled. */
internal data class DragScrollTarget(val index: Int, val offsetPx: Int)

/**
 * The scroll position for a thumb at [progress], in pixels rather than whole items, so a list
 * barely taller than the screen follows the thumb too. [distanceBeforeLine] is the same
 * distance the thumb position is computed from, so dragging and scrolling agree.
 */
internal fun resolveDragScrollTarget(
    progress: Float,
    totalScrollablePx: Float,
    totalItemsCount: Int,
    itemsPerLine: Int,
    distanceBeforeLine: (Int) -> Float
): DragScrollTarget {
    if (totalItemsCount <= 1) return DragScrollTarget(0, 0)
    val lastIndex = totalItemsCount - 1
    val clampedProgress = progress.coerceIn(0f, 1f)
    if (clampedProgress >= 1f) return DragScrollTarget(lastIndex, 0)

    val perLine = itemsPerLine.coerceAtLeast(1)
    val targetPx = clampedProgress * totalScrollablePx.coerceAtLeast(0f)
    // Last line that starts at or before the target.
    var low = 0
    var high = lastIndex / perLine
    while (low < high) {
        val mid = (low + high + 1) ushr 1
        if (distanceBeforeLine(mid) <= targetPx) low = mid else high = mid - 1
    }
    val offset = (targetPx - distanceBeforeLine(low)).coerceAtLeast(0f)
    return DragScrollTarget((low * perLine).coerceIn(0, lastIndex), offset.toInt())
}

/**
 * The section of an A to Z list that [value] is in. Lists are sorted by [foldText], so Ç is in the
 * section C, and names that start with a digit or a symbol come before A, in the section #.
 */
internal fun extractFastScrollGlyph(value: String?): String? {
    val firstChar = value?.trim()?.firstOrNull() ?: return null
    val sortedAs = foldText(firstChar.toString()).firstOrNull() ?: return null
    return if (sortedAs.isLetter()) sortedAs.uppercaseChar().toString() else "#"
}

internal fun medianOrNull(values: Iterable<Float>): Float? {
    val sorted = values
        .filter { it.isFinite() && it > 0f }
        .sorted()

    if (sorted.isEmpty()) return null

    val middleIndex = sorted.size / 2
    return if (sorted.size % 2 == 0) {
        (sorted[middleIndex - 1] + sorted[middleIndex]) / 2f
    } else {
        sorted[middleIndex]
    }
}
