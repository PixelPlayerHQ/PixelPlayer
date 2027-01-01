package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * Login state of the streaming providers for screens that only show it, such as Home's
 * provider sheet. The dashboard ViewModels call the server and may start a full library sync
 * as soon as they are created, which Home must not do on every launch.
 */
@HiltViewModel
class StreamingProviderLoginViewModel @Inject constructor(
    navidromeAccounts: NavidromeAccounts,
    jellyfinRepository: JellyfinRepository,
    youTubeMusicPreferences: YouTubeMusicPreferences,
) : ViewModel() {
    val isNavidromeLoggedIn: StateFlow<Boolean> = navidromeAccounts.hasEnabledAccountFlow
    val isJellyfinLoggedIn: StateFlow<Boolean> = jellyfinRepository.isLoggedInFlow
    val isYouTubeMusicEnabled: StateFlow<Boolean> = youTubeMusicPreferences.enabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
}
