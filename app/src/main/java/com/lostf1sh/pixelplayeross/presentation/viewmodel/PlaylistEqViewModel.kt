package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerPreset
import com.lostf1sh.pixelplayeross.data.equalizer.PlaylistEqAssignments
import com.lostf1sh.pixelplayeross.data.preferences.EqualizerPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Backs the playlist equalizer sheet: which preset a playlist plays with. */
@HiltViewModel
class PlaylistEqViewModel @Inject constructor(
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository
) : ViewModel() {

    private val assignments: StateFlow<PlaylistEqAssignments> =
        equalizerPreferencesRepository.playlistEqAssignmentsFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaylistEqAssignments())

    /** Built-in presets followed by the user's saved ones. */
    val availablePresets: StateFlow<ImmutableList<EqualizerPreset>> = assignments
        .map { (EqualizerPreset.ALL_PRESETS + it.customPresets).toImmutableList() }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            EqualizerPreset.ALL_PRESETS.toImmutableList()
        )

    /** Playlist id to assigned preset name. */
    val presetNames: StateFlow<Map<String, String>> = assignments
        .map { it.presetNames }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun setPlaylistPreset(playlistId: String, presetName: String?) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setPlaylistEqPreset(playlistId, presetName)
        }
    }
}
