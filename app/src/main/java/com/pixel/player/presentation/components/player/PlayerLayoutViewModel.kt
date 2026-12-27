package com.pixel.player.presentation.components.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.PlayerLayout
import com.pixel.player.data.preferences.PlayerLayoutPreferences
import com.pixel.player.data.preferences.PlayerLayoutPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class PlayerLayoutViewModel @Inject constructor(
    private val repository: PlayerLayoutPreferencesRepository
) : ViewModel() {

    /** Null until the preferences are read, so nothing animates from the defaults to the stored choice. */
    val preferences: StateFlow<PlayerLayoutPreferences?> =
        repository.preferencesFlow.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setLayout(layout: PlayerLayout) {
        viewModelScope.launch { repository.setLayout(layout) }
    }

    fun setSquareCover(enabled: Boolean) {
        viewModelScope.launch { repository.setSquareCover(enabled) }
    }
}
