package com.lostf1sh.pixelplayeross.presentation.components.player.seekbar

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class WaveformDisplayLevelsTest {

    @Test
    fun `steady track keeps visible mid height bars`() {
        // A constant tone: every bucket within a hair of the loudest.
        val rms = FloatArray(200) { if (it % 2 == 0) 1f else 0.999f }

        val levels = displayLevels(rms, barCount = 60)

        assertThat(levels.min()).isAtLeast(0.5f)
        assertThat(levels.max()).isAtMost(0.7f)
    }

    @Test
    fun `dynamic track spans the full height`() {
        val rms = FloatArray(200) { 0.1f + 0.9f * (it % 20) / 19f }

        val levels = displayLevels(rms, barCount = 200)

        assertThat(levels.min()).isEqualTo(0f)
        assertThat(levels.max()).isEqualTo(1f)
    }

    @Test
    fun `loudness compressed master still shows its shape`() {
        val rms = FloatArray(200) { 0.8f + 0.2f * (it % 10) / 9f }

        val levels = displayLevels(rms, barCount = 200)

        assertThat(levels.max() - levels.min()).isGreaterThan(0.4f)
    }
}
