package com.lostf1sh.pixelplayeross.presentation.equalizer.advanced

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.equalizer.AdvancedEffectsController
import com.lostf1sh.pixelplayeross.data.equalizer.AudioEffectsSettings
import com.lostf1sh.pixelplayeross.data.equalizer.CrossfeedLevel
import com.lostf1sh.pixelplayeross.data.equalizer.HeadphoneCorrection
import com.lostf1sh.pixelplayeross.data.equalizer.NightModePreset
import com.lostf1sh.pixelplayeross.data.equalizer.ParametricEq
import com.lostf1sh.pixelplayeross.data.equalizer.ParametricFilter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class AdvancedAudioUiState(
    val parametricEq: ParametricEq = ParametricEq(),
    val headphoneCorrection: HeadphoneCorrection = HeadphoneCorrection(),
    val crossfeedEnabled: Boolean = false,
    val crossfeedLevel: CrossfeedLevel = CrossfeedLevel.DEFAULT,
    val nightModeEnabled: Boolean = false,
    val nightModePreset: NightModePreset = NightModePreset.DEFAULT,
)

private fun AudioEffectsSettings.toUiState() = AdvancedAudioUiState(
    parametricEq = parametricEq,
    headphoneCorrection = headphoneCorrection,
    crossfeedEnabled = crossfeedEnabled,
    crossfeedLevel = crossfeedLevel,
    nightModeEnabled = nightModeEnabled,
    nightModePreset = nightModePreset,
)

@HiltViewModel
class AdvancedAudioViewModel @Inject constructor(
    private val controller: AdvancedEffectsController,
) : ViewModel() {

    val uiState: StateFlow<AdvancedAudioUiState> = controller.settings
        .map { it.toUiState() }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), controller.settings.value.toUiState())

    init {
        // The service normally restored already; this covers opening the screen before playback.
        viewModelScope.launch { controller.restore() }
    }

    private val parametric: ParametricEq get() = controller.settings.value.parametricEq

    fun setParametricEnabled(enabled: Boolean) = controller.setParametricEq(parametric.copy(enabled = enabled))

    /** Live while dragging; [commitParametric] stores it. */
    fun setPreamp(db: Double) = controller.setParametricEq(parametric.copy(preampDb = db), persist = false)

    fun commitParametric() = controller.persistParametricEq()

    /** Adds a neutral peaking filter, switches the parametric EQ on and returns its index. */
    fun addFilter(): Int? {
        val eq = parametric
        if (eq.filters.size >= ParametricEq.MAX_FILTERS) return null
        controller.setParametricEq(eq.copy(enabled = true, filters = eq.filters + ParametricFilter(q = 1.0)))
        return eq.filters.size
    }

    /** Live while editing; [commitParametric] stores it. */
    fun updateFilter(index: Int, filter: ParametricFilter) {
        val eq = parametric
        if (index !in eq.filters.indices) return
        controller.setParametricEq(
            eq.copy(filters = eq.filters.toMutableList().also { it[index] = filter }),
            persist = false,
        )
    }

    fun removeFilter(index: Int) {
        val eq = parametric
        if (index !in eq.filters.indices) return
        controller.setParametricEq(eq.copy(filters = eq.filters.filterIndexed { i, _ -> i != index }))
    }

    fun resetParametric() = controller.setParametricEq(parametric.copy(preampDb = 0.0, filters = emptyList()))

    fun setHeadphoneCorrectionEnabled(enabled: Boolean) {
        val correction = controller.settings.value.headphoneCorrection
        if (correction.profile == null) return
        controller.setHeadphoneCorrection(correction.copy(enabled = enabled))
    }

    fun setCrossfeedEnabled(enabled: Boolean) =
        controller.setCrossfeed(enabled, controller.settings.value.crossfeedLevel)

    /** Picking a level also switches crossfeed on. */
    fun setCrossfeedLevel(level: CrossfeedLevel) = controller.setCrossfeed(true, level)

    fun setNightModeEnabled(enabled: Boolean) =
        controller.setNightMode(enabled, controller.settings.value.nightModePreset)

    /** Picking a strength also switches night mode on. */
    fun setNightModePreset(preset: NightModePreset) = controller.setNightMode(true, preset)
}
