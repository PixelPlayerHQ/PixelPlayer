package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.ExpressiveNavBarPreferences
import com.pixel.player.data.preferences.ExpressiveNavBarPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ExpressiveNavBarSettingsViewModel @Inject constructor(
    private val repository: ExpressiveNavBarPreferencesRepository
) : ViewModel() {

    val preferences: StateFlow<ExpressiveNavBarPreferences> = repository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ExpressiveNavBarPreferences())

    fun setPreferences(value: ExpressiveNavBarPreferences) {
        viewModelScope.launch { repository.setPreferences(value) }
    }
}
