package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn

/** Home's "Jump back in": the playlist the user last played, while it still exists. */
@HiltViewModel
class JumpBackInViewModel @Inject constructor(
    userPreferencesRepository: UserPreferencesRepository,
    playlistPreferencesRepository: PlaylistPreferencesRepository,
) : ViewModel() {

    val lastPlaylist: StateFlow<Playlist?> = combine(
        userPreferencesRepository.lastPlaylistIdFlow.distinctUntilChanged(),
        playlistPreferencesRepository.userPlaylistsFlow
    ) { playlistId, playlists ->
        playlistId?.let { id -> playlists.firstOrNull { it.id == id } }
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
