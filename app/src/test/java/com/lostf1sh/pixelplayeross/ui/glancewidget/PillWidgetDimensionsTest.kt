package com.lostf1sh.pixelplayeross.ui.glancewidget

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PillWidgetDimensionsTest {

    @Test
    fun `tiny or zero launcher height clamps to positive pill and circle dimensions`() {
        listOf((-10).dp, 0.dp, 6.dp, 12.dp, 20.dp).forEach { height ->
            val dims = resolvePillDimensions(height)
            assertThat(dims.pillHeight).isEqualTo(36.dp)
            assertThat(dims.circleSize).isEqualTo(24.dp)
        }
    }

    @Test
    fun `normal height preserves size and derives inner circle diameter`() {
        val dims = resolvePillDimensions(56.dp)
        assertThat(dims.pillHeight).isEqualTo(56.dp)
        assertThat(dims.circleSize).isEqualTo(44.dp)
    }

    @Test
    fun `tall cell height caps pill at maximum height`() {
        val dims = resolvePillDimensions(120.dp)
        assertThat(dims.pillHeight).isEqualTo(64.dp)
        assertThat(dims.circleSize).isEqualTo(52.dp)
    }
}
