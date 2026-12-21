package com.lostf1sh.pixelplayeross.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** Characterization of the collapse math copied across settings/detail screens. */
class CollapsibleTopBarStateTest {

    private val min = 100f
    private val max = 300f

    @Test
    fun fractionIsZeroExpandedAndOneCollapsed() {
        assertEquals(0f, collapsibleTopBarFraction(max, min, max), 0.001f)
        assertEquals(1f, collapsibleTopBarFraction(min, min, max), 0.001f)
        assertEquals(0.5f, collapsibleTopBarFraction(200f, min, max), 0.001f)
    }

    @Test
    fun fractionClampsOutsideRange() {
        assertEquals(0f, collapsibleTopBarFraction(400f, min, max), 0.001f)
        assertEquals(1f, collapsibleTopBarFraction(0f, min, max), 0.001f)
    }

    @Test
    fun consumedClampsHeightAndReportsDelta() {
        assertEquals(250f to -50f, collapsibleTopBarConsumed(300f, -50f, min, max))
        assertEquals(100f to -50f, collapsibleTopBarConsumed(150f, -80f, min, max))
        assertEquals(300f to 20f, collapsibleTopBarConsumed(280f, 50f, min, max))
        assertEquals(100f to 0f, collapsibleTopBarConsumed(100f, -10f, min, max))
    }

    @Test
    fun snapTargetExpandsOnlyPastHalfwayAndWhenAllowed() {
        assertEquals(max, collapsibleTopBarSnapTarget(201f, min, max, canExpand = true), 0.001f)
        assertEquals(min, collapsibleTopBarSnapTarget(200f, min, max, canExpand = true), 0.001f)
        assertEquals(min, collapsibleTopBarSnapTarget(299f, min, max, canExpand = false), 0.001f)
    }
}
