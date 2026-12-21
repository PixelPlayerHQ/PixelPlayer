package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ExpandingSearchFabWidthTest {
    @Test
    fun shrinkingExitSlotDoesNotThrowBelowTheCollapsedButtonWidth() {
        // AnimatedVisibility can measure the slot narrower than the collapsed FAB while exiting.
        assertEquals(24.dp, boundedSearchFabWidth(ExpandingSearchFabSize, 24.dp))
        assertEquals(0.dp, boundedSearchFabWidth(ExpandingSearchFabSize, 0.dp))
    }

    @Test
    fun springOvershootStaysInsideTheAvailablePhoneWidth() {
        assertEquals(320.dp, boundedSearchFabWidth(340.dp, 320.dp))
        assertEquals(ExpandingSearchFabSize, boundedSearchFabWidth((-8).dp, 320.dp))
        assertEquals(160.dp, boundedSearchFabWidth(160.dp, 320.dp))
    }
}
