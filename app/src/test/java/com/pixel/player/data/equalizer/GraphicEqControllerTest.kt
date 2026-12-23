package com.pixel.player.data.equalizer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GraphicEqControllerTest {

    /** Keeps every revision, so a half-written one cannot hide behind the next. */
    private class RecordingStore : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        val revisions = mutableListOf<Preferences>()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also {
                state.value = it
                revisions += it
            }
    }

    private val dispatcher = StandardTestDispatcher()
    private val store = RecordingStore()
    private val preferences = EqualizerPreferencesRepository(store, Json { ignoreUnknownKeys = true })
    private val manager = EqualizerManager(preferences)
    private val draft = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)

    private suspend fun TestScope.controller() =
        GraphicEqController(manager, preferences, CoroutineScope(dispatcher)).also {
            it.restore()
            advanceUntilIdle()
        }

    private val personal get() = manager.personalSettings.value

    @Test
    fun `an edit is stored once, together with the preset it leaves`() = runTest(dispatcher) {
        preferences.storeCurve("rock", draft)
        val controller = controller()
        store.revisions.clear()

        for (level in 6..12) controller.setBand(0, level)
        advanceUntilIdle()
        assertThat(store.revisions).isEmpty()

        controller.endGesture()
        advanceUntilIdle()
        // Edited bands next to "rock" would make a reader draw Rock over the edit.
        val written = store.revisions.single()
        assertThat(written[stringPreferencesKey("equalizer_preset")]).isEqualTo("custom")
        assertThat(preferences.equalizerCustomBandsFlow.first())
            .isEqualTo(listOf(12) + EqualizerPreset.ROCK.bandLevels.drop(1))
    }

    @Test
    fun `a shaping preset or custom curve turns the equalizer on, a flat one does not`() = runTest(dispatcher) {
        val controller = controller()

        controller.select(EqualizerPreset.FLAT)
        controller.select(EqualizerPreset.custom(emptyList()))
        assertThat(personal.equalizerEnabled).isFalse()

        controller.select(EqualizerPreset.ROCK)
        advanceUntilIdle()
        assertThat(personal.equalizerEnabled).isTrue()
        assertThat(preferences.equalizerEnabledFlow.first()).isTrue()
    }

    @Test
    fun `an unfinished edit survives switching presets`() = runTest(dispatcher) {
        preferences.storeCurve("custom", draft)
        val controller = controller()

        controller.setBand(0, -7)
        controller.select(EqualizerPreset.JAZZ)
        advanceUntilIdle()

        assertThat(preferences.equalizerCustomBandsFlow.first()).isEqualTo(listOf(-7) + draft.drop(1))
        assertThat(preferences.equalizerPresetFlow.first()).isEqualTo("jazz")
    }

    @Test
    fun `saving a curve selects and pins it`() = runTest(dispatcher) {
        preferences.storeCurve("custom", draft)
        val controller = controller()

        controller.saveAs(" Studio ")
        advanceUntilIdle()

        val saved = preferences.customPresetsFlow.first().single()
        assertThat(saved.displayName).isEqualTo("Studio")
        assertThat(saved.bandLevels).isEqualTo(draft)
        assertThat(controller.editor.value?.curve).isEqualTo(EqualizerCurve(saved.name, draft))
        assertThat(preferences.equalizerPresetFlow.first()).isEqualTo(saved.name)
        assertThat(preferences.pinnedPresetsFlow.first()).contains(saved.name)
    }

    @Test
    fun `a taken name keeps the unsaved curve playing`() = runTest(dispatcher) {
        preferences.saveCustomPreset(EqualizerPreset.saved("Studio", draft))
        preferences.storeCurve("custom", draft)
        val controller = controller()

        controller.saveAs("studio")
        advanceUntilIdle()

        assertThat(controller.editor.value?.curve?.presetId).isEqualTo("custom")
        assertThat(preferences.customPresetsFlow.first()).hasSize(1)
    }

    @Test
    fun `updating a saved preset stores the edited curve in it`() = runTest(dispatcher) {
        val saved = EqualizerPreset.saved("Car", List(10) { 3 })
        preferences.saveCustomPreset(saved)
        preferences.storeCurve(saved.name, draft)
        val controller = controller()

        controller.setBand(0, 9)
        controller.updateSaved(saved.name)
        advanceUntilIdle()

        val bands = listOf(9) + List(9) { 3 }
        assertThat(preferences.customPresetsFlow.first().single().bandLevels).isEqualTo(bands)
        assertThat(controller.editor.value?.curve).isEqualTo(EqualizerCurve(saved.name, bands))
    }

    @Test
    fun `a strength of zero stores the effect as off`() = runTest(dispatcher) {
        val controller = controller()

        controller.setBassBoost(400, persist = true)
        advanceUntilIdle()
        assertThat(personal.bassBoostEnabled).isTrue()
        assertThat(preferences.bassBoostEnabledFlow.first()).isTrue()

        controller.setBassBoost(0, persist = true)
        advanceUntilIdle()
        assertThat(personal.anyEnabled).isFalse()
        assertThat(preferences.bassBoostEnabledFlow.first()).isFalse()
    }

    @Test
    fun `reload plays what a restored backup stored`() = runTest(dispatcher) {
        val controller = controller()
        assertThat(personal.bandLevelsDb).isEqualTo(List(10) { 0 })

        preferences.storeCurve("custom", draft)
        preferences.setEqualizerEnabled(true)
        controller.reload()

        assertThat(manager.settings.value.equalizerEnabled).isTrue()
        assertThat(manager.settings.value.bandLevelsDb).isEqualTo(draft)
        assertThat(controller.editor.value?.curve).isEqualTo(EqualizerCurve("custom", draft))
    }
}
