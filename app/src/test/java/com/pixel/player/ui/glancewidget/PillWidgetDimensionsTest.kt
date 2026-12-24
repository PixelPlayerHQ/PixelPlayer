package com.pixel.player.ui.glancewidget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PillWidgetDimensionsTest {

    @Test
    fun `tiny or zero launcher sizes clamp to positive pill and circle dimensions`() {
        listOf((-10).dp, 0.dp, 6.dp, 12.dp, 20.dp).forEach { side ->
            val dims = resolvePillDimensions(DpSize(side, side))
            assertThat(dims.pillHeight).isEqualTo(36.dp)
            assertThat(dims.circleSize).isEqualTo(24.dp)
        }
    }

    @Test
    fun `normal height preserves size and derives inner circle diameter`() {
        val dims = resolvePillDimensions(DpSize(280.dp, 56.dp))
        assertThat(dims.pillHeight).isEqualTo(56.dp)
        assertThat(dims.circleSize).isEqualTo(44.dp)
    }

    @Test
    fun `tall cell height caps pill at maximum height`() {
        val dims = resolvePillDimensions(DpSize(280.dp, 120.dp))
        assertThat(dims.pillHeight).isEqualTo(64.dp)
        assertThat(dims.circleSize).isEqualTo(52.dp)
    }

    @Test
    fun `two cells leave out the cover so that the title fits`() {
        listOf(110.dp, 138.dp, 160.dp).forEach { width ->
            assertThat(resolvePillDimensions(DpSize(width, 102.dp)).showCover).isFalse()
        }
    }
}
