package com.pixel.player.presentation.components

import com.pixel.player.utils.foldText

/**
 * What the lines (list items or grid rows) seen so far measured. The visible ones are fed in again on
 * every scroll frame, in order: [startFrame], [addVisibleLine] for each, [finishFrame].
 */
internal class AxisObservationTracker {
    private var trackedTotalItemsCount = -1
    private var trackedSpacingPx = Int.MIN_VALUE

    /** The usual distance from one line to the next, 1 until a line has been seen. */
    var representativeStridePx = 1f
        private set

    /** The usual size of a line, 1 until one has been seen. */
    var representativeItemSizePx = 1f
        private set
    private var representativeStrideSampleCount = 0
    private var representativeItemSizeSampleCount = 0
    private val observedStridesPx = mutableMapOf<Int, Float>()
    private val observedItemSizesPx = mutableMapOf<Int, Float>()

    private val frameStridesPx = SampleBuffer()
    private val frameSizesPx = SampleBuffer()
    private var previousLine = -1
    private var previousOffsetPx = 0
    private var previousSizePx = 0

    fun startFrame(totalItemsCount: Int, spacingPx: Int) {
        resetIfNeeded(totalItemsCount, spacingPx)
        frameStridesPx.clear()
        frameSizesPx.clear()
        previousLine = -1
    }

    fun addVisibleLine(index: Int, offsetPx: Int, sizePx: Int) {
        if (previousLine >= 0 && index == previousLine + 1) {
            val stridePx = (offsetPx - previousOffsetPx).toFloat()
            observeStride(previousLine, stridePx)
            frameStridesPx.add(stridePx)
        }
        observeItemSize(index, sizePx.toFloat())
        frameSizesPx.add(sizePx.toFloat())
        previousLine = index
        previousOffsetPx = offsetPx
        previousSizePx = sizePx
    }

    fun finishFrame(lineCount: Int) {
        if (previousLine < 0) return
        if (previousLine < lineCount - 1) {
            observeStride(previousLine, (previousSizePx + trackedSpacingPx).toFloat())
        }
        val sizePx = frameSizesPx.medianOrNull()
        observeRepresentativeSample(
            strideSamplePx = frameStridesPx.medianOrNull() ?: sizePx?.plus(trackedSpacingPx),
            itemSizeSamplePx = sizePx
        )
    }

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

/** Positive samples of one scroll frame. The array is kept, so later frames allocate nothing. */
private class SampleBuffer {
    private var values = FloatArray(32)
    private var size = 0

    fun clear() {
        size = 0
    }

    fun add(value: Float) {
        if (value <= 0f) return
        if (size == values.size) values = values.copyOf(size * 2)
        values[size++] = value
    }

    fun medianOrNull(): Float? {
        if (size == 0) return null
        values.sort(0, size)
        val middleIndex = size / 2
        return if (size % 2 == 0) (values[middleIndex - 1] + values[middleIndex]) / 2f else values[middleIndex]
    }
}
