package com.pixel.player.presentation.components

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.equalizer.EqualizerPreset
import org.junit.jupiter.api.Test

class EqualizerPresetLabelTest {

    @Test
    fun `every built-in preset has its own translated name`() {
        val builtIns = EqualizerPreset.ALL_PRESETS + EqualizerPreset.custom(emptyList())

        val labels = builtIns.map { builtInPresetLabelRes(it.name) }

        assertThat(labels).doesNotContain(null)
        assertThat(labels).containsNoDuplicates()
    }

    @Test
    fun `a saved preset keeps the name the user gave it`() {
        assertThat(builtInPresetLabelRes(EqualizerPreset.saved("Rock", emptyList()).name)).isNull()
    }
}
