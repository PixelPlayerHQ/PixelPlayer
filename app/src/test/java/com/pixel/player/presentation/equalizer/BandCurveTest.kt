package com.pixel.player.presentation.equalizer

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.equalizer.EqualizerPreset
import org.junit.jupiter.api.Test

class BandCurveTest {

    @Test
    fun `the curve stays between the two bands it connects`() {
        val curves = EqualizerPreset.ALL_PRESETS.map { it.bandLevels } +
            listOf(listOf(0, 0, 15, 0, 0, 0, 0, 0, 0, 0), listOf(5, -15, 0, 0, 0, 15, -15, 15, 14, 0))
        curves.forEach { bands ->
            val ys = FloatArray(10) { bands[it].toFloat() }
            val slopes = FloatArray(10)
            monotoneSlopes(ys, 1f, slopes)
            for (i in 0 until 9) for (step in 0..20) {
                val y = hermite(ys[i], slopes[i], ys[i + 1], slopes[i + 1], step / 20f)
                assertThat(y).isAtLeast(minOf(ys[i], ys[i + 1]) - 1e-3f)
                assertThat(y).isAtMost(maxOf(ys[i], ys[i + 1]) + 1e-3f)
            }
        }
    }

    @Test
    fun `a dragged handle holds at zero a little longer and stops at the limits`() {
        assertThat(listOf(0.7f, -0.7f, 0.8f, -0.8f, 3.4f, 40f, -40f).map(::levelFor))
            .containsExactly(0, 0, 1, -1, 3, 15, -15).inOrder()
    }

    private fun hermite(y0: Float, m0: Float, y1: Float, m1: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        return (2 * t3 - 3 * t2 + 1) * y0 + (t3 - 2 * t2 + t) * m0 + (-2 * t3 + 3 * t2) * y1 + (t3 - t2) * m1
    }
}
