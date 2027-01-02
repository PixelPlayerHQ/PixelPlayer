package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.di.DispatcherProvider
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Login state of the streaming providers for screens that only show it, such as Home's
 * provider sheet. The dashboard ViewModels call the server and may start a full library sync
 * as soon as they are created, which Home must not do on every launch.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StreamingProviderLoginViewModel @Inject constructor(
    navidromeAccounts: NavidromeAccounts,
    jellyfinRepository: JellyfinRepository,
    youTubeMusicPreferences: YouTubeMusicPreferences,
    youTubeAccounts: Lazy<YouTubeAccounts>,
    dispatchers: DispatcherProvider,
) : ViewModel() {
    val isNavidromeLoggedIn: StateFlow<Boolean> = navidromeAccounts.hasEnabledAccountFlow
    val isJellyfinLoggedIn: StateFlow<Boolean> = jellyfinRepository.isLoggedInFlow
    val isYouTubeMusicEnabled: StateFlow<Boolean> = youTubeMusicPreferences.enabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * Null without an account that works. Home only reads it once the sheet is open, and it is read
     * again each time: the account may have signed out in between.
     */
    val youTubeAccountName: StateFlow<String?> = youTubeMusicPreferences.enabled
        .flatMapLatest { isOn -> if (isOn) youTubeAccounts.get().account else flowOf(null) }
        .map { account -> account?.takeUnless { it.isExpired }?.name }
        .flowOn(dispatchers.io)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), null)
}
