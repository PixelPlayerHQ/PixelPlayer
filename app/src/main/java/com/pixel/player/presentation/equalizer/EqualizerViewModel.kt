package com.pixel.player.presentation.equalizer

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.equalizer.AudioEffectsSettings
import com.pixel.player.data.equalizer.EqualizerEditor
import com.pixel.player.data.equalizer.EqualizerManager
import com.pixel.player.data.equalizer.EqualizerPreset
import com.pixel.player.data.equalizer.EqualizerPresets
import com.pixel.player.data.equalizer.GraphicEqController
import com.pixel.player.data.equalizer.PlaylistPresetOverride
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Effects set on the advanced audio screen, which change the sound while the main curve is flat. */
enum class AdvancedEffect(@param:StringRes val labelRes: Int) {
    HEADPHONE_CORRECTION(R.string.headphone_correction_title),
    PARAMETRIC_EQ(R.string.parametric_eq_title),
    VIRTUALIZER(R.string.presentation_batch_d_eq_virtualizer),
    LOUDNESS(R.string.presentation_batch_d_eq_loudness),
    CROSSFEED(R.string.crossfeed_title),
    NIGHT_MODE(R.string.night_mode_title),
}

/** What playback hears; band levels are left out because they change with every step of a drag. */
@Immutable
data class SoundState(
    val isOn: Boolean = false,
    /** Nothing shapes the sound: the curve is flat, and no other effect is set. */
    val isUnchanged: Boolean = true,
    val isComparing: Boolean = false,
    val anyEffectOn: Boolean = false,
    val advanced: ImmutableList<AdvancedEffect> = persistentListOf(),
)

@Immutable
data class EqualizerUiState(
    val sound: SoundState = SoundState(),
    val activePresetId: String = EqualizerPreset.FLAT.name,
    /** Saved preset the unsaved curve was started from. */
    val editingPresetId: String? = null,
    val canUndo: Boolean = false,
    val hasCustomCurve: Boolean = false,
    val savedPresets: ImmutableList<EqualizerPreset> = persistentListOf(),
    val pinnedPresetIds: ImmutableList<String> = persistentListOf(),
    /** Preset of the playlist that is playing, whether in use or set aside for the user's curve. */
    val playlistPreset: PlaylistPresetOverride? = null,
) {
    val isPlaylistPresetPlaying: Boolean get() = playlistPreset?.suspended == false
    val isCustomActive: Boolean get() = activePresetId == EqualizerPreset.CUSTOM_ID

    val activePreset: EqualizerPreset
        get() = EqualizerPreset.resolve(activePresetId, emptyList(), savedPresets)
    val editingPreset: EqualizerPreset?
        get() = editingPresetId?.let { id -> savedPresets.find { it.name == id } }

    /** Flat, which is also the way to reset, then what the user pinned in their order. */
    val chipPresets: ImmutableList<EqualizerPreset> = (
        listOf(EqualizerPreset.FLAT) + pinnedPresetIds.mapNotNull { id ->
            savedPresets.find { it.name == id } ?: EqualizerPreset.ALL_PRESETS.find { it.name == id }
        }
        ).distinctBy { it.name }.toImmutableList()
}

@HiltViewModel
class EqualizerViewModel @Inject constructor(
    private val controller: GraphicEqController,
    private val manager: EqualizerManager,
) : ViewModel() {

    /** Curve that plays, in dB per band: the playlist's one while its preset is in use. */
    val levels: StateFlow<List<Int>> = manager.settings
        .map { it.bandLevelsDb }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), manager.settings.value.bandLevelsDb)

    /** Bass boost, 0..1000; 0 is off. */
    val bassStrength: StateFlow<Int> = manager.personalSettings
        .map { it.bassStrengthInUse }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), manager.personalSettings.value.bassStrengthInUse)

    val uiState: StateFlow<EqualizerUiState> = combine(
        manager.settings.map { it.toSoundState() }.distinctUntilChanged(),
        controller.editor.map { it.withoutLevels() }.distinctUntilChanged(),
        manager.playlistPreset,
        controller.presets,
        ::uiStateOf,
    ).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STOP_MS),
        // What plays right now, so the screen does not open on "off" and jump.
        uiStateOf(
            sound = manager.settings.value.toSoundState(),
            editor = controller.editor.value.withoutLevels(),
            playlistPreset = manager.playlistPreset.value,
            presets = controller.presets.value,
        ),
    )

    init {
        // The service normally restored already; this covers opening the screen before playback.
        viewModelScope.launch { controller.restore() }
    }

    fun beginEditing() = manager.beginEditing()

    fun endEditing() = manager.endEditing()

    fun setEnabled(enabled: Boolean) = controller.setEnabled(enabled)

    fun setBand(band: Int, db: Int) = controller.setBand(band, db)

    fun endGesture() = controller.endGesture()

    fun resetBand(band: Int) {
        controller.setBand(band, 0)
        controller.endGesture()
    }

    fun undo() = controller.undo()

    fun selectPreset(preset: EqualizerPreset) = controller.select(preset)

    fun selectCustom() = controller.select(EqualizerPreset.custom(emptyList()))

    fun saveAs(label: String) = controller.saveAs(label)

    fun updateEditedPreset() {
        controller.editor.value?.curve?.editingPresetId?.let(controller::updateSaved)
    }

    fun renamePreset(presetId: String, label: String) = controller.renameSaved(presetId, label)

    fun deletePreset(presetId: String) = controller.deleteSaved(presetId)

    fun setPinnedPresets(presetIds: List<String>) = controller.setPinnedPresets(presetIds)

    fun setPresetPinned(presetId: String, isPinned: Boolean) = controller.setPresetPinned(presetId, isPinned)

    /** Plays the user's own settings instead of the playlist preset until the playlist changes. */
    fun usePersonalSettings() = manager.setPlaylistPresetSuspended(true)

    fun resumePlaylistPreset() = manager.setPlaylistPresetSuspended(false)

    /** While [comparing], playback hears the music without any effect. */
    fun setComparing(comparing: Boolean) = manager.setComparingOriginal(comparing)

    fun setBassStrength(strength: Int) = controller.setBassBoost(strength)

    fun commitBassStrength() = controller.storeBassBoost()

    override fun onCleared() {
        manager.setComparingOriginal(false)
        controller.endGesture()
    }

    private companion object {
        const val STOP_MS = 5_000L
    }
}

private val AudioEffectsSettings.bassStrengthInUse: Int get() = if (bassBoostEnabled) bassBoostStrength else 0

private fun AudioEffectsSettings.toSoundState(): SoundState {
    val advanced = buildList {
        if (headphoneCorrection.isActive) add(AdvancedEffect.HEADPHONE_CORRECTION)
        if (parametricEq.isActive) add(AdvancedEffect.PARAMETRIC_EQ)
        if (virtualizerEnabled && virtualizerStrength > 0) add(AdvancedEffect.VIRTUALIZER)
        if (loudnessEnabled && loudnessGainMb > 0) add(AdvancedEffect.LOUDNESS)
        if (crossfeedEnabled) add(AdvancedEffect.CROSSFEED)
        if (nightModeEnabled) add(AdvancedEffect.NIGHT_MODE)
    }.toImmutableList()
    return SoundState(
        isOn = equalizerEnabled,
        isUnchanged = bandLevelsDb.all { it == 0 } && bassStrengthInUse == 0 && advanced.isEmpty(),
        isComparing = comparingOriginal,
        anyEffectOn = anyEnabled,
        advanced = advanced,
    )
}

private fun uiStateOf(
    sound: SoundState,
    editor: EqualizerUiState,
    playlistPreset: PlaylistPresetOverride?,
    presets: EqualizerPresets,
): EqualizerUiState = editor.copy(
    sound = sound,
    playlistPreset = playlistPreset,
    savedPresets = presets.saved,
    pinnedPresetIds = presets.pinned,
)

private fun EqualizerEditor?.withoutLevels(): EqualizerUiState = if (this == null) {
    EqualizerUiState()
} else {
    EqualizerUiState(
        activePresetId = curve.presetId,
        editingPresetId = curve.editingPresetId,
        canUndo = canUndo,
        hasCustomCurve = customDraft.any { it != 0 },
    )
}
