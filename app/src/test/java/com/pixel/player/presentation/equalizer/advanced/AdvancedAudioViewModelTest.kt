package com.pixel.player.presentation.equalizer.advanced

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.equalizer.AdvancedEffectsController
import com.pixel.player.data.equalizer.EqualizerManager
import com.pixel.player.data.equalizer.GraphicEqController
import com.pixel.player.data.equalizer.ParametricEq
import com.pixel.player.data.equalizer.ParametricFilter
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class AdvancedAudioViewModelTest {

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

    @Test
    fun `an edited filter is stored once the change is committed`() = runTest(dispatcher) {
        preferences.setParametricEq(ParametricEq(enabled = true, filters = listOf(ParametricFilter(gainDb = 2.0))))
        val scope = CoroutineScope(dispatcher)
        val viewModel = AdvancedAudioViewModel(
            AdvancedEffectsController(manager, preferences, scope),
            GraphicEqController(manager, preferences, scope),
            mockk(relaxed = true),
        )
        advanceUntilIdle()

        viewModel.updateFilter(0, ParametricFilter(gainDb = 5.0))
        viewModel.commitParametric()
        advanceUntilIdle()

        assertThat(preferences.parametricEqFlow.first().filters.single().gainDb).isEqualTo(5.0)
    }
}
