package com.pixel.player.presentation.components

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ExpressiveNavItemsGeometryTest {

    private val pillWidths = intArrayOf(120, 140, 160)

    private fun geometry(selection: (Int) -> Float) = ExpressiveNavItemsGeometry(3).apply {
        update(barWidth = 360f, itemMinWidth = 56f, selectionWidths = pillWidths, selection = selection)
    }

    @Test
    fun `the items fill the bar at rest and on the way to another tab`() {
        val selections = listOf(
            floatArrayOf(0f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0.7f, 0.3f, 0f)
        )
        for (selection in selections) {
            val geometry = geometry { selection[it] }
            assertThat(geometry.widths.sum()).isWithin(0.01f).of(360f)
            assertThat(geometry.starts[2] + geometry.widths[2]).isWithin(0.01f).of(360f)
        }
    }

    @Test
    fun `the pill rests in the middle of the selected item in its own width`() {
        for (selected in 0..2) {
            val geometry = geometry { if (it == selected) 1f else 0f }
            val start = geometry.selectionStart(selected.toFloat())
            val end = geometry.selectionEnd(selected.toFloat())
            assertThat(end - start).isWithin(0.01f).of(pillWidths[selected].toFloat())
            assertThat((start + end) / 2f)
                .isWithin(0.01f)
                .of(geometry.starts[selected] + geometry.widths[selected] / 2f)
        }
    }

    @Test
    fun `an edge between two items is between their places`() {
        val geometry = geometry { 0f }
        assertThat(geometry.selectionStart(1.5f))
            .isWithin(0.01f)
            .of((geometry.selectionStart(1f) + geometry.selectionStart(2f)) / 2f)
    }
}
