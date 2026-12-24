package com.pixel.player.presentation.equalizer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.equalizer.EqualizerManager
import com.pixel.player.data.equalizer.EqualizerPreset
import com.pixel.player.data.equalizer.GraphicEqController
import com.pixel.player.data.equalizer.PlaylistEqAssignments
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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

    /** Collects like the screen does; the states it saw are in the returned list. */
    private fun TestScope.open(): Pair<EqualizerViewModel, List<EqualizerUiState>> {
        val viewModel = EqualizerViewModel(GraphicEqController(manager, preferences, CoroutineScope(dispatcher)), manager)
        val states = mutableListOf<EqualizerUiState>()
        backgroundScope.launch { viewModel.uiState.collect(states::add) }
        backgroundScope.launch { viewModel.levels.collect {} }
        advanceUntilIdle()
        return viewModel to states
    }

    @Test
    fun `dragging a band does not publish a new screen state for every step`() = runTest(dispatcher) {
        preferences.storeCurve("custom", List(10) { 2 })
        val (viewModel, states) = open()
        val before = states.size

        for (level in 3..12) {
            viewModel.setBand(0, level)
            advanceUntilIdle()
        }

        assertThat(viewModel.levels.value[0]).isEqualTo(12)
        assertThat(states).hasSize(before)
    }

    @Test
    fun `a playlist preset shows the curve that plays, and an edit returns to the user's own`() = runTest(dispatcher) {
        preferences.storeCurve("custom", List(10) { 2 })
        val (viewModel, _) = open()

        val player = mockk<Player>()
        val effects = manager.createPlayerEffects()
        manager.attach(effects, player)
        manager.present(player)
        manager.setPlaylistAssignments(PlaylistEqAssignments(mapOf("list" to EqualizerPreset.ROCK.name)))
        manager.setPlaylist(effects, "list")
        advanceUntilIdle()
        assertThat(viewModel.levels.value).isEqualTo(EqualizerPreset.ROCK.bandLevels)
        assertThat(viewModel.uiState.value.isPlaylistPresetPlaying).isTrue()
        assertThat(viewModel.uiState.value.sound.isOn).isTrue()

        viewModel.usePersonalSettings()
        advanceUntilIdle()
        assertThat(viewModel.levels.value).isEqualTo(List(10) { 2 })
        assertThat(viewModel.uiState.value.playlistPreset).isNotNull()
        assertThat(viewModel.uiState.value.sound.isOn).isFalse()
    }

    @Test
    fun `opening shows what plays right away`() = runTest(dispatcher) {
        preferences.storeCurve("rock", List(10) { 0 })
        preferences.setEqualizerEnabled(true)
        manager.restoreFromPreferences()

        val (viewModel, states) = open()

        assertThat(states.first().sound.isOn).isTrue()
        assertThat(viewModel.levels.value).isEqualTo(EqualizerPreset.ROCK.bandLevels)
        assertThat(viewModel.uiState.value.activePresetId).isEqualTo("rock")
    }

    @Test
    fun `reopening starts on the active saved preset with its name and chip`() = runTest(dispatcher) {
        val saved = EqualizerPreset.saved("Car", List(10) { 3 })
        preferences.saveCustomPreset(saved)
        preferences.setPinnedPresets(listOf("rock", saved.name))
        preferences.storeCurve(saved.name, List(10) { 0 })
        val controller = GraphicEqController(manager, preferences, CoroutineScope(dispatcher))
        controller.restore()
        advanceUntilIdle()

        val first = EqualizerViewModel(controller, manager).uiState.value

        assertThat(first.activePreset.displayName).isEqualTo("Car")
        assertThat(first.chipPresets.map { it.name }).containsExactly("flat", "rock", saved.name).inOrder()
    }

    @Test
    fun `chips lead with Flat and include pinned saved presets in the user's order`() {
        val saved = EqualizerPreset.saved("Car", List(10) { 3 })
        val state = EqualizerUiState(
            savedPresets = kotlinx.collections.immutable.persistentListOf(saved),
            pinnedPresetIds = kotlinx.collections.immutable.persistentListOf("rock", saved.name, "gone", "flat"),
        )
        assertThat(state.chipPresets.map { it.name }).containsExactly("flat", "rock", saved.name).inOrder()
    }
}
