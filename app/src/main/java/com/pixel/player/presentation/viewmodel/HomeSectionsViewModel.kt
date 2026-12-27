package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.HomeSection
import com.pixel.player.data.preferences.HomeSections
import com.pixel.player.data.preferences.HomeSectionsPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The sections Home draws. */
@HiltViewModel
class HomeSectionsViewModel @Inject constructor(
    repository: HomeSectionsPreferencesRepository
) : ViewModel() {

    /**
     * Null until the settings are read, so that no hidden section flashes up or loads its data.
     * Eagerly, so Home already has the new order when the user comes back from changing it.
     */
    val sections: StateFlow<HomeSections?> =
        repository.homeSectionsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

/** Edits the sections of Home. Changes show at once and are saved behind it. */
@HiltViewModel
class HomeSectionsSettingsViewModel @Inject constructor(
    private val repository: HomeSectionsPreferencesRepository
) : ViewModel() {

    // The only copy while the screen is open: following the saved value as well would undo a
    // change for a moment whenever an older one has just been written.
    private val _sections = MutableStateFlow<HomeSections?>(null)
    val sections: StateFlow<HomeSections?> = _sections.asStateFlow()

    init {
        viewModelScope.launch { _sections.value = repository.homeSectionsFlow.first() }
    }

    /** Shows a new order while a row is dragged; [save] keeps it once the row is dropped. */
    fun reorder(keys: List<String>) {
        _sections.value = _sections.value?.withOrder(keys)
    }

    fun setVisible(section: HomeSection, visible: Boolean) {
        _sections.value = _sections.value?.withVisibility(section, visible)
        save()
    }

    fun reset() {
        _sections.value = HomeSections.DEFAULT
        save()
    }

    fun save() {
        val sections = _sections.value ?: return
        viewModelScope.launch { repository.setHomeSections(sections) }
    }
}
