package com.pixel.player.data.equalizer

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class EqualizerEditorTest {

    private val draft = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
    private val rock = EqualizerPreset.ROCK
    private val saved = EqualizerPreset.saved("Car", List(10) { 3 })

    private fun editor(preset: EqualizerPreset = EqualizerPreset.FLAT) =
        EqualizerEditor(EqualizerCurve(preset.name, preset.bandLevels), customDraft = draft)

    @Test
    fun `a preset plays without overwriting the custom curve`() {
        val onRock = editor().withPreset(rock.name, rock.bandLevels)
        assertThat(onRock.curve.bands).isEqualTo(rock.bandLevels)
        assertThat(onRock.customDraft).isEqualTo(draft)

        // Picking Custom plays the stored curve, whatever the caller passes.
        assertThat(onRock.withPreset("custom", emptyList()).curve.bands).isEqualTo(draft)
    }

    @Test
    fun `editing a preset turns the curve into Custom`() {
        val edited = editor(rock).withBand(0, 12)
        assertThat(edited.curve).isEqualTo(EqualizerCurve("custom", listOf(12) + rock.bandLevels.drop(1)))
        assertThat(edited.customDraft).isEqualTo(edited.curve.bands)
    }

    @Test
    fun `editing a saved preset remembers which one`() {
        val edited = editor(saved).withBand(0, 0).withBand(1, 0).withGestureEnded()
        assertThat(edited.curve.editingPresetId).isEqualTo(saved.name)
        assertThat(edited.undone().curve).isEqualTo(EqualizerCurve(saved.name, saved.bandLevels))
    }

    @Test
    fun `levels stay in range and an unchanged band changes nothing`() {
        val edited = editor().withBand(0, 99)
        assertThat(edited.curve.bands[0]).isEqualTo(EqualizerDsp.MAX_BAND_DB)
        assertThat(edited.withBand(0, 40)).isSameInstanceAs(edited)
        assertThat(edited.withBand(10, 1)).isSameInstanceAs(edited)
    }

    @Test
    fun `undo steps back through whole gestures and preset picks`() {
        var state = editor().withPreset(rock.name, rock.bandLevels)
        state = state.withBand(0, 10).withBand(0, 12).withGestureEnded()
        state = state.withBand(1, 0).withGestureEnded()

        state = state.undone()
        assertThat(state.curve.bands).isEqualTo(listOf(12) + rock.bandLevels.drop(1))
        state = state.undone()
        assertThat(state.curve).isEqualTo(EqualizerCurve(rock.name, rock.bandLevels))
        state = state.undone()
        assertThat(state.curve).isEqualTo(EqualizerCurve("flat", EqualizerPreset.FLAT.bandLevels))
        assertThat(state.canUndo).isFalse()
    }

    @Test
    fun `a gesture that ends where it began is not an undo step`() {
        val custom = EqualizerEditor(EqualizerCurve("custom", draft), customDraft = draft)
        assertThat(custom.withBand(0, 5).withBand(0, 1).withGestureEnded().canUndo).isFalse()
    }

    @Test
    fun `undo keeps the last thirty steps`() {
        var state = editor()
        for (level in 1..35) state = state.withBand(0, level % 16).withGestureEnded()
        var steps = 0
        while (state.canUndo) {
            state = state.undone()
            steps++
        }
        assertThat(steps).isEqualTo(30)
        assertThat(state.curve.bands[0]).isEqualTo(5)
    }

    @Test
    fun `undo after updating a saved preset does not show the old curve as that preset`() {
        val edited = editor(saved).withBand(0, -5).withGestureEnded()
        val updated = edited.withPresetUpdated(saved.name, edited.curve.bands)
        assertThat(updated.curve.presetId).isEqualTo(saved.name)

        val undone = updated.undone().undone()
        val oldCurve = undone.curve
        assertThat(oldCurve.bands).isEqualTo(saved.bandLevels)
        assertThat(oldCurve.presetId).isEqualTo("custom")
        assertThat(oldCurve.editingPresetId).isEqualTo(saved.name)
        // Playing Custom means playing the draft, so picking it again changes nothing.
        assertThat(undone.customDraft).isEqualTo(oldCurve.bands)
    }

    @Test
    fun `a deleted preset falls back to Flat and never returns through undo`() {
        val playing = editor(saved).withoutPreset(saved.name)
        assertThat(playing.curve).isEqualTo(EqualizerCurve("flat", EqualizerPreset.FLAT.bandLevels))

        val left = editor(saved).withBand(0, 0).withGestureEnded().withoutPreset(saved.name)
        assertThat(left.curve.editingPresetId).isNull()
        assertThat(left.canUndo).isFalse()
    }
}
