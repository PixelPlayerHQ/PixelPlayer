package com.pixel.player.presentation.components.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.roundToInt

class PlayerControlsToolbarLayoutTest {

    @Test
    fun `every place fits the row at a touchable width from 280dp to 900dp`() {
        for (density in listOf(1f, 2f, 2.625f, 3f, 3.5f)) {
            val gap = (2 * density).roundToInt()
            val min = (48 * density).roundToInt()
            val max = (72 * density).roundToInt()
            for (dp in 280..900) for (count in 1..7) for (hasMenuItems in listOf(false, true)) {
                val available = (dp * density).toInt()
                val layout = computeToolbarLayout(available, count, hasMenuItems, gap, min, max)
                val used = layout.slotCount * layout.itemWidthPx + (layout.slotCount - 1) * gap

                // The group would drop buttons that do not fit, since its own menu is not used.
                assertThat(used).isAtMost(available)
                assertThat(layout.itemWidthPx).isIn(min..max)
                val hasMenuButton = layout.slotCount > layout.visibleCount
                assertThat(hasMenuButton).isEqualTo(hasMenuItems || layout.visibleCount < count)
            }
        }
    }

    @Test
    fun `the default buttons and the menu share a phone row`() {
        // 400dp at 2x.
        val layout = computeToolbarLayout(800, 5, hasMenuItems = true, gapPx = 4, minItemWidthPx = 96, maxItemWidthPx = 144)

        assertThat(layout).isEqualTo(ToolbarLayout(visibleCount = 5, slotCount = 6, itemWidthPx = 130))
    }

    @Test
    fun `all seven buttons show without a menu when none is hidden`() {
        val layout = computeToolbarLayout(1025, 7, hasMenuItems = false, gapPx = 4, minItemWidthPx = 96, maxItemWidthPx = 144)

        assertThat(layout.visibleCount).isEqualTo(7)
        assertThat(layout.slotCount).isEqualTo(7)
    }

    @Test
    fun `a narrow row moves the last buttons to the menu`() {
        // 280dp at 2x: 560px fits five 96px places, and the menu button takes one of them.
        val layout = computeToolbarLayout(560, 7, hasMenuItems = false, gapPx = 4, minItemWidthPx = 96, maxItemWidthPx = 144)

        assertThat(layout.visibleCount).isEqualTo(4)
        assertThat(layout.slotCount).isEqualTo(5)
    }
}
