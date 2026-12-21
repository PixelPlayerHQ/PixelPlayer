package com.lostf1sh.pixelplayeross.presentation.components.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.roundToInt

class PlayerControlsToolbarLayoutTest {

    /** ButtonGroup's fit loop: how many fixed-width items it shows, and the total width it uses. */
    private fun buttonGroupDecision(
        available: Int,
        count: Int,
        itemWidth: Int,
        gap: Int,
        overflowWidth: Int
    ): Pair<Int, Int> {
        val desired = count * itemWidth + (count - 1) * gap
        if (desired <= available) return count to desired
        var remaining = available - overflowWidth
        var shown = 0
        while (shown < count && itemWidth <= remaining) {
            remaining -= itemWidth + gap
            shown++
        }
        return shown to (shown * (itemWidth + gap) + overflowWidth)
    }

    @Test
    fun `ButtonGroup shows exactly the computed items without overlap from 280dp to 900dp`() {
        for (density in listOf(1f, 2f, 2.625f, 3f, 3.5f)) {
            val gap = (2 * density).roundToInt()
            val min = (48 * density).roundToInt()
            val max = (72 * density).roundToInt()
            for (dp in 280..900) {
                val available = (dp * density).toInt()
                val layout = computeToolbarLayout(available, 7, gap, min, max, overflowWidthPx = min)
                val (shown, used) = buttonGroupDecision(available, 7, layout.itemWidthPx, gap, min)

                assertThat(shown).isEqualTo(layout.visibleCount)
                assertThat(used).isAtMost(available)
                assertThat(layout.itemWidthPx).isAtLeast(min)
            }
        }
    }

    @Test
    fun `all seven items fit in a 1025px tablet player column`() {
        val layout = computeToolbarLayout(1025, 7, gapPx = 4, minItemWidthPx = 96, maxItemWidthPx = 144, overflowWidthPx = 96)

        assertThat(layout.visibleCount).isEqualTo(7)
        assertThat(7 * layout.itemWidthPx + 6 * 4).isAtMost(1025)
    }

    @Test
    fun `narrow row reserves the overflow indicator`() {
        // 280dp at 2x: 560px fits four 96px items plus gaps and the indicator.
        val layout = computeToolbarLayout(560, 7, gapPx = 4, minItemWidthPx = 96, maxItemWidthPx = 144, overflowWidthPx = 96)

        assertThat(layout.visibleCount).isEqualTo(4)
        assertThat(4 * (layout.itemWidthPx + 4) + 96).isAtMost(560)
    }
}
