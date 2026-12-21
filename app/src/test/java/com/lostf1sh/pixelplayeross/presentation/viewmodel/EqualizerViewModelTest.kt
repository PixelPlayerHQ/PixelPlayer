package com.lostf1sh.pixelplayeross.presentation.viewmodel

import android.content.Context
import android.media.AudioManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.lostf1sh.pixelplayeross.MainCoroutineExtension
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerManager
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerPreset
import com.lostf1sh.pixelplayeross.data.preferences.EqualizerPreferencesRepository
import io.mockk.every
import io.mockk.mockk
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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class EqualizerViewModelTest {

    private class MemoryStore : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val dispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(dispatcher)

    private val preferences = EqualizerPreferencesRepository(MemoryStore(), Json { ignoreUnknownKeys = true })
    private val manager = EqualizerManager(preferences)
    private val context = mockk<Context> {
        every { getSystemService(Context.AUDIO_SERVICE) } returns mockk<AudioManager>(relaxed = true)
    }
    private val draft = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)

    private fun TestScope.viewModel(): EqualizerViewModel =
        EqualizerViewModel(manager, preferences, CoroutineScope(dispatcher), context).also { advanceUntilIdle() }

    private val bands get() = manager.personalSettings.value.bandLevelsDb

    @Test
    fun `picking a built-in preset plays it without overwriting the custom curve`() = runTest(dispatcher) {
        preferences.setEqualizerCustomBands(draft)
        preferences.setEqualizerPreset("custom")
        val viewModel = viewModel()

        viewModel.selectPreset(EqualizerPreset.ROCK)
        advanceUntilIdle()

        assertEquals(EqualizerPreset.ROCK.bandLevels, bands)
        assertEquals(EqualizerPreset.ROCK.name, preferences.equalizerPresetFlow.first())
        assertEquals(draft, preferences.equalizerCustomBandsFlow.first())

        // The Custom tab passes a placeholder curve; the stored one plays.
        viewModel.selectPreset(EqualizerPreset.custom(List(10) { 0 }))
        advanceUntilIdle()

        assertEquals(draft, bands)
        assertEquals("custom", preferences.equalizerPresetFlow.first())
    }

    @Test
    fun `picking a preset that shapes the sound turns the equalizer on`() = runTest(dispatcher) {
        preferences.setEqualizerCustomBands(List(10) { 0 })
        preferences.setEqualizerPreset("flat")
        val viewModel = viewModel()
        assertFalse(viewModel.uiState.value.isEnabled)

        viewModel.selectPreset(EqualizerPreset.FLAT)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isEnabled)

        // Custom resolves to the stored draft; a flat draft stays silent.
        viewModel.selectPreset(EqualizerPreset.custom(draft))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isEnabled)

        viewModel.selectPreset(EqualizerPreset.ROCK)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isEnabled)
        assertTrue(preferences.equalizerEnabledFlow.first())
    }

    @Test
    fun `picking Custom with a shaped draft turns the equalizer on`() = runTest(dispatcher) {
        preferences.setEqualizerCustomBands(draft)
        val viewModel = viewModel()

        viewModel.selectPreset(EqualizerPreset.custom(List(10) { 0 }))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isEnabled)
    }

    @Test
    fun `a custom edit still waiting to be stored survives switching presets`() = runTest(dispatcher) {
        preferences.setEqualizerCustomBands(draft)
        preferences.setEqualizerPreset("custom")
        val viewModel = viewModel()

        viewModel.setBandLevel(0, -7)
        viewModel.selectPreset(EqualizerPreset.JAZZ)
        advanceUntilIdle()

        assertEquals(listOf(-7) + draft.drop(1), preferences.equalizerCustomBandsFlow.first())
        viewModel.selectPreset(EqualizerPreset.custom(List(10) { 0 }))
        assertEquals(listOf(-7) + draft.drop(1), bands)
    }

    @Test
    fun `undo steps back through gestures and preset changes`() = runTest(dispatcher) {
        val viewModel = viewModel()
        val rock = EqualizerPreset.ROCK.bandLevels

        viewModel.selectPreset(EqualizerPreset.ROCK)
        viewModel.setBandLevel(0, 10)
        viewModel.setBandLevel(0, 12)
        viewModel.finishBandEdit()
        viewModel.resetBand(1)
        assertEquals(listOf(12, 0) + rock.drop(2), bands)

        viewModel.undo()
        assertEquals(listOf(12) + rock.drop(1), bands)
        viewModel.undo()
        assertEquals(rock, bands)
        assertEquals(EqualizerPreset.ROCK, viewModel.uiState.value.currentPreset)
        viewModel.undo()
        assertEquals(EqualizerPreset.FLAT.bandLevels, bands)
        assertFalse(viewModel.uiState.value.canUndo)

        advanceUntilIdle()
        assertEquals(EqualizerPreset.FLAT.name, preferences.equalizerPresetFlow.first())
    }

    @Test
    fun `undo keeps the last thirty steps`() = runTest(dispatcher) {
        val viewModel = viewModel()
        for (level in 1..35) {
            viewModel.setBandLevel(0, level % 16)
            viewModel.finishBandEdit()
        }

        var steps = 0
        while (viewModel.uiState.value.canUndo) {
            viewModel.undo()
            steps++
        }

        assertEquals(30, steps)
        assertEquals(5, bands[0])
    }

    @Test
    fun `reset curve is one undo step and editing a saved preset remembers it`() = runTest(dispatcher) {
        val saved = EqualizerPreset.saved("Car", List(10) { 3 })
        preferences.saveCustomPreset(saved)
        val viewModel = viewModel()

        viewModel.selectPreset(saved)
        viewModel.resetCurve()

        assertEquals(List(10) { 0 }, bands)
        assertEquals(saved.name, viewModel.uiState.value.editingPresetId)
        assertEquals("Car", viewModel.uiState.value.editingPresetLabel)
        viewModel.undo()
        assertEquals(saved.bandLevels, bands)
        assertEquals(null, viewModel.uiState.value.editingPresetId)
        assertTrue(viewModel.uiState.value.canUndo)
    }

    @Test
    fun `saving a custom preset immediately selects and pins it without falling back to flat`() = runTest(dispatcher) {
        preferences.setEqualizerCustomBands(draft)
        preferences.setEqualizerPreset("custom")
        val viewModel = viewModel()

        viewModel.saveCurrentAsCustomPreset("Studio")
        advanceUntilIdle()

        val saved = preferences.customPresetsFlow.first().single { it.displayName == "Studio" }
        assertEquals(saved.name, viewModel.uiState.value.currentPreset.name)
        assertEquals("Studio", viewModel.uiState.value.currentPreset.displayName)
        assertEquals(draft, viewModel.uiState.value.bandLevels)
        assertEquals(saved.name, preferences.equalizerPresetFlow.first())
        assertTrue(saved.name in preferences.pinnedPresetsFlow.first())
    }
}
