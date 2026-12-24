package com.pixel.player.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExpressiveScrollBarMetricsTest {

    @Test
    fun resolveDragScrollTarget_mapsBottomProgressToLastItem() {
        assertEquals(
            DragScrollTarget(99, 0),
            resolveDragScrollTarget(1f, totalScrollablePx = 9000f, totalItemsCount = 100, itemsPerLine = 1) { it * 100f }
        )
    }

    @Test
    fun resolveDragScrollTarget_scrollsShortListsPartWay() {
        // Nine 100px rows in a 700px viewport scroll 200px; half way is row 1 scrolled 0px.
        assertEquals(
            DragScrollTarget(1, 0),
            resolveDragScrollTarget(0.5f, totalScrollablePx = 200f, totalItemsCount = 9, itemsPerLine = 1) { it * 100f }
        )
        assertEquals(
            DragScrollTarget(0, 50),
            resolveDragScrollTarget(0.25f, totalScrollablePx = 200f, totalItemsCount = 9, itemsPerLine = 1) { it * 100f }
        )
    }

    @Test
    fun resolveDragScrollTarget_targetsTheFirstItemOfAGridRow() {
        assertEquals(
            DragScrollTarget(6, 20),
            resolveDragScrollTarget(0.4f, totalScrollablePx = 550f, totalItemsCount = 20, itemsPerLine = 3) { it * 100f }
        )
    }

    @Test
    fun extractFastScrollGlyph_namesTheSectionTheNameIsSortedInto() {
        assertEquals("A", extractFastScrollGlyph("album"))
        assertEquals("C", extractFastScrollGlyph("Çiçek"))
        assertEquals("I", extractFastScrollGlyph("İstanbul"))
        assertEquals("E", extractFastScrollGlyph("Étoile"))
        assertEquals("#", extractFastScrollGlyph("1999"))
        assertEquals("#", extractFastScrollGlyph("...album"))
        assertNull(extractFastScrollGlyph(" "))
    }

    @Test
    fun distanceBeforeIndex_preservesObservedOutlierStrides() {
        val tracker = AxisObservationTracker()

        tracker.resetIfNeeded(totalItemsCount = 128, spacingPx = 8)
        tracker.observeRepresentativeSample(
            strideSamplePx = 100f,
            itemSizeSamplePx = 92f
        )
        tracker.observeStride(index = 0, stridePx = 14f)
        tracker.observeStride(index = 1, stridePx = 100f)
        tracker.observeStride(index = 2, stridePx = 100f)

        assertEquals(14f, tracker.distanceBeforeIndex(index = 1, representativeStridePx = 100f), 0.001f)
        assertEquals(114f, tracker.distanceBeforeIndex(index = 2, representativeStridePx = 100f), 0.001f)
        assertEquals(214f, tracker.distanceBeforeIndex(index = 3, representativeStridePx = 100f), 0.001f)
    }

    @Test
    fun resetIfNeeded_clearsPreviousContentObservations() {
        val tracker = AxisObservationTracker()

        tracker.resetIfNeeded(totalItemsCount = 32, spacingPx = 8)
        tracker.observeRepresentativeSample(
            strideSamplePx = 100f,
            itemSizeSamplePx = 92f
        )
        tracker.observeStride(index = 0, stridePx = 14f)
        tracker.observeItemSize(index = 0, sizePx = 6f)

        tracker.resetIfNeeded(totalItemsCount = 12, spacingPx = 8)

        assertEquals(100f, tracker.distanceBeforeIndex(index = 1, representativeStridePx = 100f), 0.001f)
        assertEquals(92f, tracker.itemSizePx(index = 0, representativeItemSizePx = 92f), 0.001f)
    }
}
