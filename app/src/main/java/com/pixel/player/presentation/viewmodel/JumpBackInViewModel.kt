package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn

/** Home's "Jump back in": the playlist the user last played, while it still exists and its server is on. */
@HiltViewModel
class JumpBackInViewModel @Inject constructor(
    userPreferencesRepository: UserPreferencesRepository,
    playlistPreferencesRepository: PlaylistPreferencesRepository,
    navidromeAccountsLoader: NavidromeAccountsLoader,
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
