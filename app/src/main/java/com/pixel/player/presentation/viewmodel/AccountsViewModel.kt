package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.listenbrainz.InvalidServerUrlException
import com.pixel.player.data.listenbrainz.ListenBrainzEndpoint
import com.pixel.player.data.listenbrainz.ListenBrainzProfileStats
import com.pixel.player.data.listenbrainz.ListenBrainzRepository
import com.pixel.player.data.navidrome.NavidromeAccountSummary
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.preferences.ListenBrainzPreferencesRepository
import com.pixel.player.data.stream.LocalNetworkAccess
import com.pixel.player.utils.UserText
import com.pixel.player.utils.userText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

private const val PROFILE_STATS_POLL_MS = 20_000L

enum class ExternalServiceAccount {
    NAVIDROME,
    JELLYFIN,
    LISTENBRAINZ
}

data class ExternalAccountUiModel(
    val service: ExternalServiceAccount,
    val title: String,
    /** Null while the service has not told the user's name. */
    val accountLabel: String?,
    val syncedContentLabel: UserText,
    val isLoggingOut: Boolean,
    /** The server refuses the saved sign-in; signing in again repairs it. */
    val needsSignIn: Boolean = false,
    /** Navidrome / Subsonic only: server type, version and extensions; null until known. */
    val serverCapabilities: ServerCapabilities? = null
)

data class ListenBrainzUiModel(
    val userName: String?,
    val pendingCount: Int,
    val needsReauth: Boolean,
    val serverUrl: String?,
    val statsState: ListenBrainzStatsUiState,
    val scrobbleLocal: Boolean,
    val scrobbleNavidrome: Boolean,
    val scrobbleJellyfin: Boolean,
    val scrobbleYouTube: Boolean
)

sealed interface ListenBrainzStatsUiState {
    /** First fetch is in flight — show skeleton placeholders. */
    data object Loading : ListenBrainzStatsUiState

    /** The connected server doesn't expose profile endpoints (Maloja) — show nothing. */
    data object Unavailable : ListenBrainzStatsUiState

    data class Loaded(val stats: ListenBrainzProfileStats) : ListenBrainzStatsUiState
}

sealed interface ListenBrainzConnectState {
    data object Idle : ListenBrainzConnectState
    data object Connecting : ListenBrainzConnectState
    data object Success : ListenBrainzConnectState

    /** The server is on the local network, which needs a permission first. */
    data class NeedsLocalNetwork(val token: String, val serverUrl: String) : ListenBrainzConnectState
    data class Failed(
        val invalidUrl: Boolean = false,
        val localNetworkDenied: Boolean = false
    ) : ListenBrainzConnectState
}

data class AccountsUiState(
    /** True until the accounts are read, so the screen doesn't claim there are none. */
    val isLoading: Boolean = true,
    val connectedAccounts: List<ExternalAccountUiModel> = emptyList(),
    val disconnectedServices: ImmutableList<ExternalServiceAccount> = persistentListOf(),
    val listenBrainz: ListenBrainzUiModel? = null
)

@HiltViewModel
class AccountsViewModel @Inject constructor(
    private val navidromeAccounts: NavidromeAccounts,
    private val jellyfinRepository: JellyfinRepository,
    private val listenBrainzRepository: ListenBrainzRepository,
    private val listenBrainzPreferences: ListenBrainzPreferencesRepository,
    private val localNetworkAccess: LocalNetworkAccess
) : ViewModel() {

    private val loggingOutServices = MutableStateFlow<Set<ExternalServiceAccount>>(emptySet())

    /** The saved Navidrome / Subsonic accounts and their playlists, all servers together. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val navidromeStateFlow = navidromeAccounts.repositories.flatMapLatest { repositories ->
        if (repositories.isEmpty()) {
            flowOf(emptyList<NavidromeAccountSummary>() to 0)
        } else {
            combine(repositories.map { repository -> repository.getPlaylists().map { it.size } }) { counts ->
                counts.sum()
            }.combine(navidromeAccounts.summaries) { playlistCount, summaries -> summaries to playlistCount }
        }
    }

    private data class JellyfinState(val connected: Boolean, val sessionExpired: Boolean, val playlistCount: Int)

    private val jellyfinStateFlow = combine(
        jellyfinRepository.isLoggedInFlow,
        jellyfinRepository.sessionExpiredFlow,
        jellyfinRepository.getPlaylists().map { it.size }
    ) { connected, sessionExpired, playlistCount -> JellyfinState(connected, sessionExpired, playlistCount) }

    /**
     * Re-fetched on a fixed cadence, but only while something downstream collects [uiState],
     * so the polling stops as soon as the Accounts screen goes away.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val listenBrainzStatsFlow = listenBrainzRepository.accountState
        .map { it.isConnected to it.userName }
        .distinctUntilChanged()
        .flatMapLatest { (connected, userName) ->
            if (!connected || userName.isNullOrBlank()) {
                flowOf(ListenBrainzStatsUiState.Unavailable)
            } else {
                flow<ListenBrainzStatsUiState> {
                    emit(ListenBrainzStatsUiState.Loading)
                    var lastLoaded: ListenBrainzProfileStats? = null
                    while (true) {
                        // A transient poll failure keeps showing the last good numbers
                        // instead of collapsing the section.
                        val stats = listenBrainzRepository.fetchProfileStats() ?: lastLoaded
                        if (stats != null) {
                            lastLoaded = stats
                            emit(ListenBrainzStatsUiState.Loaded(stats))
                        } else {
                            emit(ListenBrainzStatsUiState.Unavailable)
                        }
                        delay(PROFILE_STATS_POLL_MS)
                    }
                }
            }
        }

    private val listenBrainzStateFlow = combine(
        listenBrainzRepository.accountState,
        listenBrainzRepository.pendingListenCount,
        listenBrainzStatsFlow,
        listenBrainzPreferences.scrobbleLocalFlow,
        combine(
            listenBrainzPreferences.scrobbleNavidromeFlow,
            listenBrainzPreferences.scrobbleJellyfinFlow,
            listenBrainzPreferences.scrobbleYouTubeFlow
        ) { navidrome, jellyfin, youTube -> Triple(navidrome, jellyfin, youTube) }
    ) { account, pendingCount, statsState, local, remoteToggles ->
        if (account.isConnected) {
            ListenBrainzUiModel(
                userName = account.userName,
                pendingCount = pendingCount,
                needsReauth = account.needsReauth,
                serverUrl = account.serverUrl,
                statsState = statsState,
                scrobbleLocal = local,
                scrobbleNavidrome = remoteToggles.first,
                scrobbleJellyfin = remoteToggles.second,
                scrobbleYouTube = remoteToggles.third
            )
        } else {
            null
        }
    }

    private val _listenBrainzConnectState =
        MutableStateFlow<ListenBrainzConnectState>(ListenBrainzConnectState.Idle)
    val listenBrainzConnectState: StateFlow<ListenBrainzConnectState> =
        _listenBrainzConnectState.asStateFlow()

    val uiState: StateFlow<AccountsUiState> = combine(
        navidromeStateFlow,
        jellyfinStateFlow,
        listenBrainzStateFlow,
        loggingOutServices
    ) { navidromeState, jellyfinState, listenBrainz, activeLogouts ->
        val (navidromeSummaries, navidromePlaylistCount) = navidromeState
        val navidromeConnected = navidromeSummaries.isNotEmpty()

        val connectedAccounts = buildList {
            if (navidromeConnected) {
                add(
                    ExternalAccountUiModel(
                        service = ExternalServiceAccount.NAVIDROME,
                        title = "Navidrome / Subsonic",
                        accountLabel = navidromeSummaries.joinToString { it.displayName },
                        syncedContentLabel = userText(R.string.synced_playlists_count, navidromePlaylistCount),
                        isLoggingOut = ExternalServiceAccount.NAVIDROME in activeLogouts,
                        // Server details only describe a single server.
                        serverCapabilities = navidromeSummaries.singleOrNull()?.capabilities
                    )
                )
            }
            if (jellyfinState.connected) {
                add(
                    ExternalAccountUiModel(
                        service = ExternalServiceAccount.JELLYFIN,
                        title = "Jellyfin",
                        accountLabel = jellyfinRepository.username?.takeIf { it.isNotBlank() },
                        syncedContentLabel = userText(R.string.synced_playlists_count, jellyfinState.playlistCount),
                        isLoggingOut = ExternalServiceAccount.JELLYFIN in activeLogouts,
                        needsSignIn = jellyfinState.sessionExpired
                    )
                )
            }
            if (listenBrainz != null) {
                add(
                    ExternalAccountUiModel(
                        service = ExternalServiceAccount.LISTENBRAINZ,
                        title = "ListenBrainz",
                        accountLabel = listenBrainz.userName?.takeIf { it.isNotBlank() },
                        syncedContentLabel = if (listenBrainz.pendingCount > 0) {
                            userText(R.string.accounts_queued_listens_count, listenBrainz.pendingCount)
                        } else {
                            userText(R.string.accounts_scrobbling)
                        },
                        isLoggingOut = ExternalServiceAccount.LISTENBRAINZ in activeLogouts
                    )
                )
            }
        }

        val disconnectedServices = buildList {
            if (!navidromeConnected) add(ExternalServiceAccount.NAVIDROME)
            if (!jellyfinState.connected) add(ExternalServiceAccount.JELLYFIN)
            if (listenBrainz == null) add(ExternalServiceAccount.LISTENBRAINZ)
        }

        AccountsUiState(
            isLoading = false,
            connectedAccounts = connectedAccounts,
            disconnectedServices = disconnectedServices.toImmutableList(),
            listenBrainz = listenBrainz
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountsUiState())

    init {
        // An expired sign-in otherwise only shows once something of the server is played or synced.
        viewModelScope.launch { jellyfinRepository.checkSession() }
    }

    fun logout(service: ExternalServiceAccount) {
        if (service in loggingOutServices.value) return

        viewModelScope.launch {
            loggingOutServices.update { it + service }
            try {
                runCatching {
                    when (service) {
                        // Disconnecting the service removes every server.
                        ExternalServiceAccount.NAVIDROME -> navidromeAccounts.removeAll()
                        ExternalServiceAccount.JELLYFIN -> jellyfinRepository.logout()
                        ExternalServiceAccount.LISTENBRAINZ -> listenBrainzRepository.disconnect()
                    }
                }
            } finally {
                loggingOutServices.update { it - service }
            }
        }
    }

    fun connectListenBrainz(token: String, serverUrl: String) {
        if (_listenBrainzConnectState.value == ListenBrainzConnectState.Connecting) return
        viewModelScope.launch {
            _listenBrainzConnectState.value = ListenBrainzConnectState.Connecting
            _listenBrainzConnectState.value = listenBrainzRepository.connect(token, serverUrl).fold(
                onSuccess = { ListenBrainzConnectState.Success },
                onFailure = { error ->
                    val baseUrl = ListenBrainzEndpoint.parseBaseUrl(serverUrl)?.toString()
                    if (baseUrl != null && localNetworkAccess.explains(error, baseUrl)) {
                        ListenBrainzConnectState.NeedsLocalNetwork(token, serverUrl)
                    } else {
                        ListenBrainzConnectState.Failed(invalidUrl = error is InvalidServerUrlException)
                    }
                }
            )
        }
    }

    /** The user's answer to the request that [ListenBrainzConnectState.NeedsLocalNetwork] leads to. */
    fun onLocalNetworkAnswer(granted: Boolean) {
        val waiting = _listenBrainzConnectState.value as? ListenBrainzConnectState.NeedsLocalNetwork ?: return
        if (granted) {
            connectListenBrainz(waiting.token, waiting.serverUrl)
        } else {
            _listenBrainzConnectState.value = ListenBrainzConnectState.Failed(localNetworkDenied = true)
        }
    }

    fun resetListenBrainzConnectState() {
        _listenBrainzConnectState.value = ListenBrainzConnectState.Idle
    }

    fun setListenBrainzScrobbleLocal(enabled: Boolean) {
        viewModelScope.launch { listenBrainzPreferences.setScrobbleLocal(enabled) }
    }

    fun setListenBrainzScrobbleNavidrome(enabled: Boolean) {
        viewModelScope.launch { listenBrainzPreferences.setScrobbleNavidrome(enabled) }
    }

    fun setListenBrainzScrobbleJellyfin(enabled: Boolean) {
        viewModelScope.launch { listenBrainzPreferences.setScrobbleJellyfin(enabled) }
    }

    fun setListenBrainzScrobbleYouTube(enabled: Boolean) {
        viewModelScope.launch { listenBrainzPreferences.setScrobbleYouTube(enabled) }
    }
}
