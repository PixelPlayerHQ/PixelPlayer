package com.pixel.player.presentation.visualizer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.VisualizerPreferences
import com.pixel.player.data.preferences.VisualizerPreferencesRepository
import com.pixel.player.data.preferences.VisualizerStyle
import com.pixel.player.data.service.player.visualizer.VisualizerSession
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class VisualizerViewModel @Inject constructor(
    private val repository: VisualizerPreferencesRepository,
    /** The live signal, for the visualizer itself; the settings only show a made-up one. */
    val session: VisualizerSession
) : ViewModel() {

    /** Null until read, so that the screen never opens with the wrong style. */
    val preferences: StateFlow<VisualizerPreferences?> = repository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setStyle(style: VisualizerStyle) {
        viewModelScope.launch { repository.setStyle(style) }
    }

    fun setReactivityPercent(percent: Int) {
        viewModelScope.launch { repository.setReactivityPercent(percent) }
    }

    fun setShowCover(show: Boolean) {
        viewModelScope.launch { repository.setShowCover(show) }
    }

    fun setShowTitle(show: Boolean) {
        viewModelScope.launch { repository.setShowTitle(show) }
    }

    fun setReactToBeat(react: Boolean) {
        viewModelScope.launch { repository.setReactToBeat(react) }
    }
}
