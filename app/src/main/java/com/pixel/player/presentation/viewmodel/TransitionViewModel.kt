package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Curve
import com.pixel.player.data.model.TransitionMode
import com.pixel.player.data.model.TransitionRule
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.TransitionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TransitionUiState(
    val rule: TransitionRule? = null,
    val globalSettings: TransitionSettings = TransitionSettings(),
    val isLoading: Boolean = true,
    val useGlobalDefaults: Boolean = false,
    val playlistId: String? = null,
    /** The switch for all playback. While it is off, neither the global nor a playlist's transition plays. */
    val isCrossfadeOn: Boolean = false
)

/** What saving the form stored. */
enum class TransitionSaveResult { SETTINGS_SAVED, PLAYLIST_FOLLOWS_GLOBAL }

@HiltViewModel
class TransitionViewModel @Inject constructor(
    private val transitionRepository: TransitionRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val playlistId: String? = savedStateHandle["playlistId"]

    /** A new server playlist gets another id once its server has it, also while this form is open. */
    private suspend fun storedPlaylistId(): String? =
        playlistId?.let { playlistPreferencesRepository.currentPlaylistId(it) }

    private val _uiState = MutableStateFlow(TransitionUiState(playlistId = playlistId))
    val uiState = _uiState.asStateFlow()

    private val _saveResults = Channel<TransitionSaveResult>(Channel.BUFFERED)

    /** One event for every save that finished, for a single collector. */
    val saveResults: Flow<TransitionSaveResult> = _saveResults.receiveAsFlow()

    init {
        viewModelScope.launch {
            loadSettings()
            userPreferencesRepository.isCrossfadeEnabledFlow.collect { isOn ->
                _uiState.update { it.copy(isCrossfadeOn = isOn, isLoading = false) }
            }
        }
    }

    /** Applies at once and to all playback, unlike the rest of the form. */
    fun setCrossfadeOn(isOn: Boolean) {
        viewModelScope.launch { userPreferencesRepository.setCrossfadeEnabled(isOn) }
    }

    private suspend fun loadSettings() {
        val playlistRule = storedPlaylistId()?.let { transitionRepository.getPlaylistDefaultRule(it).first() }
        val globalSettings = transitionRepository.getGlobalSettings().first()

        _uiState.update {
            it.copy(
                rule = playlistRule,
                globalSettings = globalSettings,
                useGlobalDefaults = playlistRule == null
            )
        }
    }

    private fun getCurrentSettings(): TransitionSettings {
        val state = _uiState.value
        return if (state.useGlobalDefaults) {
            state.globalSettings
        } else {
            state.rule?.settings ?: state.globalSettings
        }
    }

    fun updateDuration(durationMs: Int) {
        val currentSettings = getCurrentSettings()
        val newSettings = currentSettings.copy(durationMs = durationMs)
        updateRuleWithNewSettings(newSettings)
    }

    fun updateMode(mode: TransitionMode) {
        val currentSettings = getCurrentSettings()
        val newSettings = currentSettings.copy(mode = mode)
        updateRuleWithNewSettings(newSettings)
    }

    fun updateCurveIn(curve: Curve) {
        val currentSettings = getCurrentSettings()
        val newSettings = currentSettings.copy(curveIn = curve)
        updateRuleWithNewSettings(newSettings)
    }

    fun updateCurveOut(curve: Curve) {
        val currentSettings = getCurrentSettings()
        val newSettings = currentSettings.copy(curveOut = curve)
        updateRuleWithNewSettings(newSettings)
    }

    private fun updateRuleWithNewSettings(newSettings: TransitionSettings) {
        val ruleToUpdate = _uiState.value.rule ?: TransitionRule(
            playlistId = playlistId ?: "",
            settings = TransitionSettings()
        )
        _uiState.update {
            it.copy(
                rule = ruleToUpdate.copy(settings = newSettings),
                useGlobalDefaults = false
            )
        }
    }

    fun useGlobalDefaults() {
        if (playlistId == null) return
        _uiState.update {
            it.copy(
                rule = null,
                useGlobalDefaults = true
            )
        }
    }

    fun enablePlaylistOverride() {
        if (playlistId == null) return
        val baseSettings = getCurrentSettings()
        val rule = _uiState.value.rule ?: TransitionRule(
            playlistId = playlistId,
            settings = baseSettings
        )
        _uiState.update {
            it.copy(
                rule = rule.copy(settings = baseSettings),
                useGlobalDefaults = false
            )
        }
    }

    fun saveSettings() {
        viewModelScope.launch {
            val state = _uiState.value
            val rule = state.rule
            val playlistId = storedPlaylistId()
            val followsGlobal = playlistId != null && (state.useGlobalDefaults || rule == null)
            when {
                playlistId == null -> transitionRepository.saveGlobalSettings(getCurrentSettings())
                followsGlobal || rule == null -> transitionRepository.deletePlaylistDefaultRule(playlistId)
                // A rule without a transition is a choice too: it keeps the global one out of this playlist.
                else -> transitionRepository.saveRule(rule.copy(playlistId = playlistId))
            }
            _saveResults.send(
                if (followsGlobal) TransitionSaveResult.PLAYLIST_FOLLOWS_GLOBAL else TransitionSaveResult.SETTINGS_SAVED
            )
        }
    }
}
