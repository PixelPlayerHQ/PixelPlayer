package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DetailLayoutModeTest {

    private fun modeFor(widthDp: Int, heightDp: Int): DetailLayoutMode =
        resolveDetailLayoutMode(
            windowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp, heightDp),
            isLandscape = widthDp > heightDp
        )

    @Test
    fun phonesKeepThePhoneLayoutInBothOrientations() {
        assertEquals(DetailLayoutMode.Phone, modeFor(411, 915))
        assertEquals(DetailLayoutMode.Phone, modeFor(915, 411))
    }

    @Test
    fun shortLargeScreenWindowsKeepThePhoneLayout() {
        // A tablet split top/bottom: wide but too short for the header.
        assertEquals(DetailLayoutMode.Phone, modeFor(1280, 400))
    }

    @Test
    fun wideLandscapeWindowsSplitIntoTwoPanes() {
        assertEquals(DetailLayoutMode.TwoPane, modeFor(1280, 800))
        assertEquals(DetailLayoutMode.TwoPane, modeFor(841, 673))
    }

    @Test
    fun portraitTabletsAndUnfoldedFoldablesUseTheColumn() {
        assertEquals(DetailLayoutMode.TabletColumn, modeFor(800, 1280))
        assertEquals(DetailLayoutMode.TabletColumn, modeFor(1024, 1366))
        assertEquals(DetailLayoutMode.TabletColumn, modeFor(673, 841))
    }

    @Test
    fun mediumLandscapeWindowsUseTheColumn() {
        // Landscape, but not wide enough for both panes.
        assertEquals(DetailLayoutMode.TabletColumn, modeFor(700, 500))
    }

    @Test
    fun columnPaddingCentresAReadableColumn() {
        assertEquals(240.dp, detailColumnSidePadding(DetailLayoutMode.TabletColumn, 1200.dp))
        assertEquals(24.dp, detailColumnSidePadding(DetailLayoutMode.TabletColumn, 700.dp))
    }

    @Test
    fun otherModesKeepThePhonePadding() {
        assertEquals(16.dp, detailColumnSidePadding(DetailLayoutMode.Phone, 1200.dp))
        assertEquals(16.dp, detailColumnSidePadding(DetailLayoutMode.TwoPane, 1200.dp))
    }
}
