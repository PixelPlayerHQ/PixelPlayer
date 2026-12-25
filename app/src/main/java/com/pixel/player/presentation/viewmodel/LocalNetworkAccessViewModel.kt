package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.listenbrainz.ListenBrainzRepository
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.stream.LocalNetworkAccess
import com.pixel.player.data.worker.JellyfinSyncWorker
import com.pixel.player.data.worker.NavidromeSyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Tells whether a saved server can't be reached for want of the local network permission. */
@HiltViewModel
class LocalNetworkAccessViewModel @Inject constructor(
    private val access: LocalNetworkAccess,
    private val navidromeAccounts: NavidromeAccounts,
    private val jellyfinRepository: JellyfinRepository,
    private val listenBrainzRepository: ListenBrainzRepository,
    private val workManager: WorkManager
) : ViewModel() {

    private val rechecks = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val isMissing: StateFlow<Boolean> = combine(
        navidromeAccounts.summaries,
        jellyfinRepository.isLoggedInFlow,
        listenBrainzRepository.accountState,
        rechecks
    ) { accounts, isJellyfinConnected, listenBrainz, _ ->
        accounts.filter { it.enabled }.map { it.serverUrl } + listOfNotNull(
            jellyfinRepository.serverUrl.takeIf { isJellyfinConnected },
            listenBrainz.serverUrl
        )
    }.mapLatest(access::isMissingFor)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Checks again, and catches up with the servers that can be reached now. */
    fun recheck() {
        rechecks.update { it + 1 }
        if (access.takeGrant()) viewModelScope.launch { syncLocalServers() }
    }

    private suspend fun syncLocalServers() {
        navidromeAccounts.summaries.value
            .filter { it.enabled && access.isLocalServer(it.serverUrl) }
            .forEach { NavidromeSyncWorker.requestAllSync(workManager, it.id) }
        val jellyfinUrl = jellyfinRepository.serverUrl
        if (jellyfinRepository.isLoggedIn && jellyfinUrl != null && access.isLocalServer(jellyfinUrl)) {
            JellyfinSyncWorker.enqueue(workManager, ExistingWorkPolicy.REPLACE, expedited = true)
        }
        if (listenBrainzRepository.isAuthorized()) listenBrainzRepository.scheduleFlush()
    }
}
