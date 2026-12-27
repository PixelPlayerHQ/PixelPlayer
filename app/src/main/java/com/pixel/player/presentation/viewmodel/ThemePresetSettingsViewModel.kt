package com.pixel.player.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.data.preferences.ThemePreset
import com.pixel.player.ui.theme.themePresetSchemePair
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class ThemePresetSettingsState(
    val preset: String,
    /** The color picked last, or null if there was none yet. */
    val customColor: Int?,
    val themeMode: String,
    val nowPlayingThemeEnabled: Boolean
)

@HiltViewModel
class ThemePresetSettingsViewModel @Inject constructor(
    private val themePreferences: ThemePreferencesRepository
) : ViewModel() {

    /** Null until the settings are read and the colors of all presets are generated. */
    val uiState: StateFlow<ThemePresetSettingsState?> = combine(
        themePreferences.themePresetFlow,
        themePreferences.customThemeColorFlow,
        themePreferences.appThemeModeFlow,
        themePreferences.globalNowPlayingThemeEnabledFlow,
        ::ThemePresetSettingsState
    )
        .distinctUntilChanged()
        .onEach { state ->
            ThemePreset.named.keys.forEach { themePresetSchemePair(it) }
            state.customColor?.let { themePresetSchemePair(ThemePreset.custom(it)) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    fun setPreset(preset: String) {
        viewModelScope.launch { themePreferences.setThemePreset(preset) }
    }
}
