package com.pixel.player.presentation.equalizer.advanced

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.equalizer.AdvancedEffectsController
import com.pixel.player.data.equalizer.AudioEffectsSettings
import com.pixel.player.data.equalizer.CrossfeedLevel
import com.pixel.player.data.equalizer.GraphicEqController
import com.pixel.player.data.equalizer.HeadphoneCorrection
import com.pixel.player.data.equalizer.NightModePreset
import com.pixel.player.data.equalizer.ParametricEq
import com.pixel.player.data.equalizer.ParametricFilter
import com.pixel.player.data.preferences.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
    /** 0..1000; 0 is off. */
    val virtualizerStrength: Int = 0,
    /** Millibels, 0..1000; 0 is off. */
    val loudnessGainMb: Int = 0,
    /** Surround tracks play as they are, out of reach of the stereo-only effects. */
    val keepsSurround: Boolean = false,
)

private fun AudioEffectsSettings.toUiState(keepsSurround: Boolean) = AdvancedAudioUiState(
    parametricEq = parametricEq,
    headphoneCorrection = headphoneCorrection,
    crossfeedEnabled = crossfeedEnabled,
    crossfeedLevel = crossfeedLevel,
    nightModeEnabled = nightModeEnabled,
    nightModePreset = nightModePreset,
    virtualizerStrength = if (virtualizerEnabled) virtualizerStrength else 0,
    loudnessGainMb = if (loudnessEnabled) loudnessGainMb else 0,
    keepsSurround = keepsSurround,
)

@HiltViewModel
class AdvancedAudioViewModel @Inject constructor(
    private val controller: AdvancedEffectsController,
    private val graphicEq: GraphicEqController,
    userPreferences: UserPreferencesRepository,
) : ViewModel() {

    val uiState: StateFlow<AdvancedAudioUiState> =
        combine(controller.settings, userPreferences.audioOutputModeFlow) { settings, outputMode ->
            settings.toUiState(outputMode.keepsSurround)
        }
            .distinctUntilChanged()
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                controller.settings.value.toUiState(keepsSurround = false),
            )

    init {
        // The service normally restored already; this covers opening the screen before playback.
        viewModelScope.launch { controller.restore() }
    }

    fun beginEditing() = controller.beginEditing()

    fun endEditing() = controller.endEditing()

    private val parametric: ParametricEq get() = controller.settings.value.parametricEq

    /** A change plays that is not stored yet. */
    private var hasUncommittedParametric = false

    fun setParametricEnabled(enabled: Boolean) = controller.setParametricEq(parametric.copy(enabled = enabled))

    /** Live while dragging; [commitParametric] stores it. */
    fun setPreamp(db: Double) = previewParametric(parametric.copy(preampDb = db))

    /** Stores a previewed change. Without one it writes nothing, as the settings may not be loaded yet. */
    fun commitParametric() {
        if (!hasUncommittedParametric) return
        hasUncommittedParametric = false
        controller.persistParametricEq()
    }

    private fun previewParametric(eq: ParametricEq) {
        hasUncommittedParametric = true
        controller.setParametricEq(eq, persist = false)
    }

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
        previewParametric(eq.copy(filters = eq.filters.toMutableList().also { it[index] = filter }))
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

    /** Live while dragging; [commitVirtualizer] stores it. */
    fun setVirtualizer(strength: Int) = graphicEq.setVirtualizer(strength)

    fun commitVirtualizer() = graphicEq.storeVirtualizer()

    /** Live while dragging; [commitLoudness] stores it. */
    fun setLoudness(gainMb: Int) = graphicEq.setLoudness(gainMb)

    fun commitLoudness() = graphicEq.storeLoudness()

    fun setNightModeEnabled(enabled: Boolean) =
        controller.setNightMode(enabled, controller.settings.value.nightModePreset)

    /** Picking a strength also switches night mode on. */
    fun setNightModePreset(preset: NightModePreset) = controller.setNightMode(true, preset)
}
