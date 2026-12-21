package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerManager
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerPreset
import com.lostf1sh.pixelplayeross.data.equalizer.PlaylistPresetOverride
import com.lostf1sh.pixelplayeross.data.preferences.EqualizerPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.di.AppScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

data class EqualizerUiState(
    val isEnabled: Boolean = false,
    val currentPreset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandLevels: ImmutableList<Int> = List(10) { 0 }.toImmutableList(),
    /** Id of the saved preset whose curve is being modified, until it is updated or saved anew. */
    val editingPresetId: String? = null,
    val bassBoostEnabled: Boolean = false,
    val bassBoostStrength: Float = 0f,
    val virtualizerEnabled: Boolean = false,
    val virtualizerStrength: Float = 0f,
    val loudnessEnhancerEnabled: Boolean = false,
    val loudnessEnhancerStrength: Float = 0f,
    val isBassBoostSupported: Boolean = true,
    val isVirtualizerSupported: Boolean = true,
    val isLoudnessEnhancerSupported: Boolean = true,
    val viewMode: UserPreferencesRepository.EqualizerViewMode = UserPreferencesRepository.EqualizerViewMode.SLIDERS,
    val isBassBoostDismissed: Boolean = false,
    val isVirtualizerDismissed: Boolean = false,
    val isLoudnessDismissed: Boolean = false,
    val customPresets: ImmutableList<EqualizerPreset> = persistentListOf(),
    val pinnedPresetsNames: ImmutableList<String> = persistentListOf(),
    val canUndo: Boolean = false,
    /** Playback hears the music without effects while the compare button is held. */
    val isComparingOriginal: Boolean = false,
) {
    val editingPresetLabel: String?
        get() = editingPresetId?.let { id -> customPresets.find { it.name == id }?.displayName }
    val accessiblePresets: ImmutableList<EqualizerPreset>
        get() {
            return pinnedPresetsNames.mapNotNull { name ->
                customPresets.find { it.name == name }
                    ?: EqualizerPreset.fromName(name)
            }.toImmutableList()
        }
        
    val allAvailablePresets: ImmutableList<EqualizerPreset>
        get() = (EqualizerPreset.ALL_PRESETS + customPresets).toImmutableList()
}

@HiltViewModel
class EqualizerViewModel @Inject constructor(
    private val equalizerManager: EqualizerManager,
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository,
    @param:AppScope private val appScope: CoroutineScope,
    @param:dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context
) : ViewModel() {
    
    companion object {
        private const val TAG = "EqualizerViewModel"
        private const val SLIDER_PERSIST_DEBOUNCE_MS = 150L
        private const val UNDO_LIMIT = 30
        private const val CUSTOM_PRESET_ID = "custom"
    }

    private val audioManager = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
    
    private val _uiState = MutableStateFlow(EqualizerUiState())
    val uiState: StateFlow<EqualizerUiState> = _uiState.asStateFlow()

    private val _systemVolume = MutableStateFlow(0f)
    val systemVolume: StateFlow<Float> = _systemVolume.asStateFlow()

    /** Preset of the playlist that is playing, which replaces the user's curve unless suspended. */
    val playlistPreset: StateFlow<PlaylistPresetOverride?> = equalizerManager.playlistPreset

    private var persistBandLevelsJob: Job? = null
    private var persistBassBoostJob: Job? = null
    private var persistVirtualizerJob: Job? = null
    private var persistLoudnessJob: Job? = null
    @Volatile
    private var hasLoadedPreferences = false

    /** What the editor plays: the active preset id with the curve and the saved preset it came from. */
    private data class EditState(val presetId: String, val bands: List<Int>, val editingPresetId: String?)

    /**
     * The user's Custom curve. Loaded once from preferences, then owned here: picking another
     * preset plays that preset without overwriting it.
     */
    private var customDraft: List<Int>? = null
    private val undoHistory = ArrayDeque<EditState>()
    private var editStart: EditState? = null
    
    init {
        initializeEqualizer()
        observeEqualizerState()
        loadSystemVolume()
    }
    
    private fun loadSystemVolume() {
        try {
            val current = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val max = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            _systemVolume.value = if (max > 0) current.toFloat() / max.toFloat() else 0.5f
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Failed to load system volume")
        }
    }

    fun setSystemVolume(percent: Float) {
        viewModelScope.launch {
            try {
                val max = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                val target = (percent * max).roundToInt().coerceIn(0, max)
                audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0)
                _systemVolume.value = percent
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Failed to set system volume")
            }
        }
    }
    
    private fun initializeEqualizer() {
        // The service normally restored already; this covers opening the screen before playback.
        viewModelScope.launch { equalizerManager.restoreFromPreferences() }
    }
    
    private fun observeEqualizerState() {
        viewModelScope.launch {
            combine(
                equalizerPreferencesRepository.equalizerEnabledFlow,
                equalizerPreferencesRepository.equalizerPresetFlow,
                equalizerPreferencesRepository.equalizerCustomBandsFlow,
                equalizerPreferencesRepository.bassBoostEnabledFlow,
                equalizerPreferencesRepository.bassBoostStrengthFlow,
                equalizerPreferencesRepository.virtualizerEnabledFlow,
                equalizerPreferencesRepository.virtualizerStrengthFlow,
                equalizerPreferencesRepository.loudnessEnhancerEnabledFlow,
                equalizerPreferencesRepository.loudnessEnhancerStrengthFlow,
                equalizerPreferencesRepository.bassBoostDismissedFlow,
                equalizerPreferencesRepository.virtualizerDismissedFlow,
                equalizerPreferencesRepository.loudnessDismissedFlow,
                equalizerPreferencesRepository.equalizerViewModeFlow,
                equalizerPreferencesRepository.customPresetsFlow,
                equalizerPreferencesRepository.pinnedPresetsFlow
            ) { it }.collect { values ->
                 val enabled = values[0] as Boolean
                 val presetName = values[1] as String
                 val customBands = (values[2] as? List<*>)
                     ?.mapNotNull { (it as? Number)?.toInt() }
                     ?: emptyList()
                 val bbEnabled = values[3] as Boolean
                 val bbStrength = values[4] as Int
                 val vEnabled = values[5] as Boolean
                 val vStrength = values[6] as Int
                 val lEnabled = values[7] as Boolean
                 val lStrength = values[8] as Int
                 val bbDismissed = values[9] as Boolean
                 val vDismissed = values[10] as Boolean
                 val lDismissed = values[11] as Boolean
                 val viewMode = values[12] as UserPreferencesRepository.EqualizerViewMode
                 val customPresets = (values[13] as? List<*>)?.filterIsInstance<EqualizerPreset>() ?: emptyList()
                 val pinnedPresets = (values[14] as? List<*>)?.filterIsInstance<String>() ?: emptyList()

                val currentPreset = EqualizerPreset.resolve(presetName, customBands, customPresets)

                if (customDraft == null) customDraft = customBands
                hasLoadedPreferences = true
                _uiState.update { current ->
                    current.copy(
                        isEnabled = enabled,
                        currentPreset = currentPreset,
                        bandLevels = (if (currentPreset.name == CUSTOM_PRESET_ID) customBands else currentPreset.bandLevels).toImmutableList(),
                        bassBoostEnabled = bbEnabled,
                        bassBoostStrength = bbStrength.toFloat(),
                        virtualizerEnabled = vEnabled,
                        virtualizerStrength = vStrength.toFloat(),
                        loudnessEnhancerEnabled = lEnabled,
                        loudnessEnhancerStrength = lStrength.toFloat(),
                        isBassBoostDismissed = bbDismissed,
                        isVirtualizerDismissed = vDismissed,
                        isLoudnessDismissed = lDismissed,
                        viewMode = viewMode,
                        customPresets = customPresets.toImmutableList(),
                        pinnedPresetsNames = pinnedPresets.toImmutableList(),
                    )
                }
            }
        }
    }

    fun cycleViewMode() {
        viewModelScope.launch {
            val currentMode = _uiState.value.viewMode
            val nextMode = when (currentMode) {
                UserPreferencesRepository.EqualizerViewMode.SLIDERS -> UserPreferencesRepository.EqualizerViewMode.GRAPH
                UserPreferencesRepository.EqualizerViewMode.GRAPH -> UserPreferencesRepository.EqualizerViewMode.HYBRID
                UserPreferencesRepository.EqualizerViewMode.HYBRID -> UserPreferencesRepository.EqualizerViewMode.SLIDERS
            }
            equalizerPreferencesRepository.setEqualizerViewMode(nextMode)
        }
    }
    
    /** Plays the user's own settings instead of the playlist preset until the playlist changes. */
    fun usePersonalSettings() = equalizerManager.setPlaylistPresetSuspended(true)

    fun resumePlaylistPreset() = equalizerManager.setPlaylistPresetSuspended(false)

    fun setEnabled(enabled: Boolean) {
        // Changing the equalizer means hearing the change, so a playlist preset steps aside.
        usePersonalSettings()
        equalizerManager.setEnabled(enabled)
        _uiState.update { current ->
            current.copy(isEnabled = enabled)
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setEqualizerEnabled(enabled)
        }
    }

    fun toggleEqualizer() {
        setEnabled(!_uiState.value.isEnabled)
    }
    
    /** Plays [preset]; picking Custom plays the user's own curve, which no other preset overwrites. */
    fun selectPreset(preset: EqualizerPreset) {
        selectPresetInternal(preset, persistToStore = true)
    }

    private fun selectPresetInternal(preset: EqualizerPreset, persistToStore: Boolean) {
        val draft = customDraft ?: return
        finishBandEdit()
        usePersonalSettings()
        val bands = if (preset.name == CUSTOM_PRESET_ID) draft else preset.bandLevels
        val before = currentEditState()
        val after = EditState(preset.name, bands, editingPresetId = null)
        if (after != before) rememberUndo(before)
        val resolved = if (preset.name == CUSTOM_PRESET_ID) null else preset
        applyEditState(after, resolvedPreset = resolved, persistToStore = persistToStore)
        // A curve that shapes the sound should be audible as soon as it is picked;
        // leaving the equalizer off made it look broken.
        if (EqualizerPreset.shouldEnableEqualizerForBands(bands, _uiState.value.isEnabled)) {
            setEnabled(true)
        }
    }

    fun setBandLevel(bandIndex: Int, level: Int) {
        val bands = equalizerManager.personalSettings.value.bandLevelsDb
        if (bandIndex !in bands.indices || customDraft == null) return
        val clampedLevel = level.coerceIn(-15, 15)
        if (bands[bandIndex] == clampedLevel) return

        beginBandEdit()
        usePersonalSettings()
        equalizerManager.setBandLevel(bandIndex, clampedLevel)
        val updatedBands = equalizerManager.personalSettings.value.bandLevelsDb
        customDraft = updatedBands
        _uiState.update { current ->
            val editingId = current.editingPresetId
                ?: current.currentPreset.name.takeIf { current.currentPreset.isCustom && it != CUSTOM_PRESET_ID }
            current.copy(
                currentPreset = EqualizerPreset.custom(updatedBands),
                bandLevels = updatedBands.toImmutableList(),
                editingPresetId = editingId
            )
        }

        persistBandLevelsJob?.cancel()
        persistBandLevelsJob = viewModelScope.launch {
            delay(SLIDER_PERSIST_DEBOUNCE_MS)
            persistCustomDraft(updatedBands)
        }
    }

    /** Groups the band changes until [finishBandEdit] into one undo step; called by [setBandLevel]. */
    private fun beginBandEdit() {
        if (editStart == null) editStart = currentEditState()
    }

    /** Ends a slider gesture: it becomes one undo step and the curve is stored right away. */
    fun finishBandEdit() {
        val start = editStart ?: return
        editStart = null
        if (start != currentEditState()) rememberUndo(start)
        if (persistBandLevelsJob?.isActive == true) {
            persistBandLevelsJob?.cancel()
            val bands = equalizerManager.personalSettings.value.bandLevelsDb
            persistBandLevelsJob = viewModelScope.launch { persistCustomDraft(bands) }
        }
    }

    fun resetBand(bandIndex: Int) {
        setBandLevel(bandIndex, 0)
        finishBandEdit()
    }

    fun resetCurve() {
        equalizerManager.personalSettings.value.bandLevelsDb.indices.forEach { setBandLevel(it, 0) }
        finishBandEdit()
    }

    fun undo() {
        finishBandEdit()
        val previous = undoHistory.removeLastOrNull() ?: return
        usePersonalSettings()
        applyEditState(previous)
    }

    /** While [comparing], playback hears the music without any effect. */
    fun setComparingOriginal(comparing: Boolean) {
        equalizerManager.setComparingOriginal(comparing)
        _uiState.update { it.copy(isComparingOriginal = comparing) }
    }

    private fun currentEditState(): EditState {
        val state = _uiState.value
        return EditState(state.currentPreset.name, equalizerManager.personalSettings.value.bandLevelsDb, state.editingPresetId)
    }

    private fun rememberUndo(state: EditState) {
        if (undoHistory.lastOrNull() != state) undoHistory.addLast(state)
        if (undoHistory.size > UNDO_LIMIT) undoHistory.removeFirst()
        _uiState.update { it.copy(canUndo = true) }
    }

    private fun applyEditState(
        state: EditState,
        resolvedPreset: EqualizerPreset? = null,
        persistToStore: Boolean = true
    ) {
        persistBandLevelsJob?.cancel()
        equalizerManager.applyPreset(EqualizerPreset.custom(state.bands))
        val bands = equalizerManager.personalSettings.value.bandLevelsDb
        if (state.presetId == CUSTOM_PRESET_ID) customDraft = bands
        val draft = customDraft
        _uiState.update { current ->
            val knownPresets = if (
                resolvedPreset != null &&
                resolvedPreset.name.startsWith(EqualizerPreset.SAVED_ID_PREFIX) &&
                current.customPresets.none { it.name == resolvedPreset.name }
            ) {
                (current.customPresets + resolvedPreset).toImmutableList()
            } else {
                current.customPresets
            }
            val currentPreset = resolvedPreset?.copy(bandLevels = bands)
                ?: EqualizerPreset.resolve(state.presetId, bands, knownPresets)
            current.copy(
                currentPreset = currentPreset,
                bandLevels = bands.toImmutableList(),
                customPresets = knownPresets,
                editingPresetId = state.editingPresetId,
                canUndo = undoHistory.isNotEmpty()
            )
        }
        if (persistToStore) {
            persistBandLevelsJob = viewModelScope.launch {
                // Stores the draft too, so a pending slider change to it is not lost.
                draft?.let { equalizerPreferencesRepository.setEqualizerCustomBands(it) }
                equalizerPreferencesRepository.setEqualizerPreset(state.presetId)
            }
        }
    }

    private suspend fun persistCustomDraft(bands: List<Int>) {
        equalizerPreferencesRepository.setEqualizerCustomBands(bands)
        equalizerPreferencesRepository.setEqualizerPreset(CUSTOM_PRESET_ID)
    }

    fun saveCurrentAsCustomPreset(name: String) {
        finishBandEdit()
        val preset = EqualizerPreset.saved(name, equalizerManager.personalSettings.value.bandLevelsDb)
        val draft = customDraft
        viewModelScope.launch {
            try {
                equalizerPreferencesRepository.savePinAndActivateCustomPreset(
                    preset = preset,
                    customDraft = draft
                )
            } catch (e: IllegalArgumentException) {
                Timber.tag(TAG).w(e, "Preset not saved")
                return@launch
            }
            selectPresetInternal(preset, persistToStore = false)
        }
    }

    fun deleteCustomPreset(preset: EqualizerPreset) {
        viewModelScope.launch {
            equalizerPreferencesRepository.deleteCustomPreset(preset.name)
            if (_uiState.value.currentPreset.name == preset.name) {
                finishBandEdit()
                applyEditState(EditState(EqualizerPreset.FLAT.name, EqualizerPreset.FLAT.bandLevels, editingPresetId = null))
            }
            // Undo never brings back a preset that no longer exists.
            undoHistory.removeAll { it.presetId == preset.name }
            undoHistory.replaceAll { if (it.editingPresetId == preset.name) it.copy(editingPresetId = null) else it }
            _uiState.update { current ->
                current.copy(
                    editingPresetId = current.editingPresetId.takeIf { it != preset.name },
                    canUndo = undoHistory.isNotEmpty()
                )
            }
        }
    }

    fun renameCustomPreset(presetId: String, newLabel: String) {
        viewModelScope.launch {
            try {
                equalizerPreferencesRepository.renameCustomPreset(presetId, newLabel)
            } catch (e: IllegalArgumentException) {
                Timber.tag(TAG).w(e, "Preset not renamed")
            }
        }
    }

    /** Stores the curve being edited into the saved preset [presetId] and plays that preset. */
    fun updateCustomPresetBands(presetId: String) {
        finishBandEdit()
        val bands = equalizerManager.personalSettings.value.bandLevelsDb
        val preset = _uiState.value.customPresets.find { it.name == presetId } ?: return
        viewModelScope.launch {
            equalizerPreferencesRepository.updateCustomPresetBands(presetId, bands)
            selectPreset(preset.copy(bandLevels = bands))
        }
    }

    fun setBassBoostEnabled(enabled: Boolean) {
        equalizerManager.setBassBoostEnabled(enabled)
        _uiState.update { current ->
            current.copy(bassBoostEnabled = enabled)
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setBassBoostEnabled(enabled)
        }
    }
    
    fun setBassBoostStrength(strength: Int) {
        val clampedStrength = strength.coerceIn(0, 1000)
        equalizerManager.setBassBoostStrength(clampedStrength)
        _uiState.update { current ->
            current.copy(bassBoostStrength = clampedStrength.toFloat())
        }

        persistBassBoostJob?.cancel()
        persistBassBoostJob = viewModelScope.launch {
            delay(SLIDER_PERSIST_DEBOUNCE_MS)
            equalizerPreferencesRepository.setBassBoostStrength(clampedStrength)
        }
    }

    fun setVirtualizerEnabled(enabled: Boolean) {
        equalizerManager.setVirtualizerEnabled(enabled)
        _uiState.update { current ->
            current.copy(virtualizerEnabled = enabled)
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setVirtualizerEnabled(enabled)
        }
    }
    
    fun setVirtualizerStrength(strength: Int) {
        val clampedStrength = strength.coerceIn(0, 1000)
        equalizerManager.setVirtualizerStrength(clampedStrength)
        _uiState.update { current ->
            current.copy(virtualizerStrength = clampedStrength.toFloat())
        }

        persistVirtualizerJob?.cancel()
        persistVirtualizerJob = viewModelScope.launch {
            delay(SLIDER_PERSIST_DEBOUNCE_MS)
            equalizerPreferencesRepository.setVirtualizerStrength(clampedStrength)
        }
    }

    fun setLoudnessEnhancerEnabled(enabled: Boolean) {
        equalizerManager.setLoudnessEnhancerEnabled(enabled)
        _uiState.update { current ->
            current.copy(loudnessEnhancerEnabled = enabled)
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setLoudnessEnhancerEnabled(enabled)
        }
    }

    fun setLoudnessEnhancerStrength(strength: Int) {
        val clampedStrength = strength.coerceIn(0, 1000)
        equalizerManager.setLoudnessEnhancerStrength(clampedStrength)
        _uiState.update { current ->
            current.copy(loudnessEnhancerStrength = clampedStrength.toFloat())
        }

        persistLoudnessJob?.cancel()
        persistLoudnessJob = viewModelScope.launch {
            delay(SLIDER_PERSIST_DEBOUNCE_MS)
            equalizerPreferencesRepository.setLoudnessEnhancerStrength(clampedStrength)
        }
    }

    fun setBassBoostDismissed(dismissed: Boolean) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setBassBoostDismissed(dismissed)
        }
    }

    fun setVirtualizerDismissed(dismissed: Boolean) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setVirtualizerDismissed(dismissed)
        }
    }

    fun setLoudnessDismissed(dismissed: Boolean) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setLoudnessDismissed(dismissed)
        }
    }
    
    fun updatePinnedPresetsOrder(newOrder: List<String>) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setPinnedPresets(newOrder)
        }
    }
    
    fun resetPinnedPresetsToDefault() {
        viewModelScope.launch {
            val defaultOrder = EqualizerPreset.ALL_PRESETS.map { it.name }
            equalizerPreferencesRepository.setPinnedPresets(defaultOrder)
        }
    }
    
    fun togglePinPreset(presetName: String) {
        viewModelScope.launch {
            val currentPinned = _uiState.value.pinnedPresetsNames.toMutableList()
            if (currentPinned.contains(presetName)) {
                currentPinned.remove(presetName)
            } else {
                currentPinned.add(presetName)
            }
            equalizerPreferencesRepository.setPinnedPresets(currentPinned)
        }
    }
    
    private fun persistLatestStateAsync() {
        if (!hasLoadedPreferences) return
        val latest = _uiState.value
        val draft = customDraft
        appScope.launch {
            runCatching {
                equalizerPreferencesRepository.setEqualizerEnabled(latest.isEnabled)
                equalizerPreferencesRepository.setEqualizerPreset(latest.currentPreset.name)
                draft?.let { equalizerPreferencesRepository.setEqualizerCustomBands(it) }
                equalizerPreferencesRepository.setBassBoostEnabled(latest.bassBoostEnabled)
                equalizerPreferencesRepository.setBassBoostStrength(latest.bassBoostStrength.toInt().coerceIn(0, 1000))
                equalizerPreferencesRepository.setVirtualizerEnabled(latest.virtualizerEnabled)
                equalizerPreferencesRepository.setVirtualizerStrength(latest.virtualizerStrength.toInt().coerceIn(0, 1000))
                equalizerPreferencesRepository.setLoudnessEnhancerEnabled(latest.loudnessEnhancerEnabled)
                equalizerPreferencesRepository.setLoudnessEnhancerStrength(latest.loudnessEnhancerStrength.toInt().coerceIn(0, 1000))
            }.onFailure { error ->
                Timber.tag(TAG).w(error, "Failed to flush equalizer state during onCleared")
            }
        }
    }
    
    override fun onCleared() {
        equalizerManager.setComparingOriginal(false)
        persistBandLevelsJob?.cancel()
        persistBassBoostJob?.cancel()
        persistVirtualizerJob?.cancel()
        persistLoudnessJob?.cancel()
        persistLatestStateAsync()
        super.onCleared()
        Timber.tag(TAG).d("ViewModel cleared")
    }
}
