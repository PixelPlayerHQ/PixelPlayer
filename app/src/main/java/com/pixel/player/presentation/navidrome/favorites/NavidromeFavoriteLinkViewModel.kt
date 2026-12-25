package com.pixel.player.presentation.navidrome.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.navidrome.NavidromeFavoriteLinkPreview
import com.pixel.player.data.navidrome.NavidromeFavoriteSyncChoice
import com.pixel.player.data.navidrome.NavidromeFavoriteSyncState
import com.pixel.player.data.navidrome.NavidromeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface FavoriteLinkPreviewUi {
    data object Loading : FavoriteLinkPreviewUi
    /** The server's songs aren't in the library yet, so nothing can be counted. */
    data object LibraryPending : FavoriteLinkPreviewUi
    data object Failed : FavoriteLinkPreviewUi
    data class Ready(val preview: NavidromeFavoriteLinkPreview) : FavoriteLinkPreviewUi
}

/**
 * First-link question and on/off switch for syncing liked songs with Subsonic server stars, per
 * account. Unbound (the app-wide prompt) it asks the first switched-on account that has no answer
 * yet; [bindAccount] (the dashboard switch) ties it to one account.
 *
 * The app-wide prompt is part of the first frame, so the accounts open in the background, and not
 * at all while none is saved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NavidromeFavoriteLinkViewModel @Inject constructor(
    accountsLoader: NavidromeAccountsLoader
) : ViewModel() {

    private val boundAccountId = MutableStateFlow<String?>(null)

    /** Accounts whose question was put off until the next launch. */
    private val dismissedThisSession = MutableStateFlow<Set<String>>(emptySet())

    private val waitingAccount: Flow<NavidromeRepository?> = combine(
        accountsLoader.observe(emptyList<NavidromeRepository>()) { it.enabledRepositories }
            .flatMapLatest { repositories ->
                if (repositories.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(
                        repositories.map { repository ->
                            repository.favoriteSync.state.map { state -> repository.takeIf { state.needsChoice } }
                        }
                    ) { waiting -> waiting.filterNotNull() }
                }
            },
        dismissedThisSession
    ) { waiting, dismissed -> waiting.firstOrNull { it.accountId !in dismissed } }

    private val target: StateFlow<NavidromeRepository?> = combine(
        boundAccountId,
        waitingAccount,
        accountsLoader.observe(emptyList<NavidromeRepository>()) { it.repositories }
    ) { bound, waiting, repositories ->
        if (bound != null) repositories.firstOrNull { it.accountId == bound } else waiting
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The id of the account the dialog is currently targeting, or null when none. */
    val targetAccountId: StateFlow<String?> = target
        .map { it?.accountId }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val syncState: StateFlow<NavidromeFavoriteSyncState> = target
        .flatMapLatest { it?.favoriteSync?.state ?: flowOf(NavidromeFavoriteSyncState()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NavidromeFavoriteSyncState())

    /** Ask once per account: while it is switched on without an answer, unless put off until the next launch. */
    val shouldPrompt: StateFlow<Boolean> = combine(boundAccountId, waitingAccount) { bound, waiting ->
        bound == null && waiting != null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _preview = MutableStateFlow<FavoriteLinkPreviewUi>(FavoriteLinkPreviewUi.Loading)
    val preview: StateFlow<FavoriteLinkPreviewUi> = _preview.asStateFlow()
    private var previewJob: Job? = null

    /** The account and its server, for the dialog text. */
    val serverName: StateFlow<String?> = target
        .flatMapLatest { repository ->
            repository?.accountFlow?.map { summary ->
                summary?.let {
                    if (it.displayName == it.serverHost) it.serverHost else "${it.displayName} · ${it.serverHost}"
                }
            } ?: flowOf(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Ties the switch and dialog to [accountId] (null: back to the next account waiting for an answer). */
    fun bindAccount(accountId: String?) {
        boundAccountId.value = accountId
    }

    /** Counts what each option changes. Until that works, it is tried again as the account's sync gets on. */
    fun loadPreview() {
        val repository = target.value ?: return
        previewJob?.cancel()
        _preview.value = FavoriteLinkPreviewUi.Loading
        previewJob = viewModelScope.launch {
            repository.observeFavoriteLinkPreview()
                .map { result ->
                    result.fold(
                        onSuccess = { preview ->
                            preview?.let(FavoriteLinkPreviewUi::Ready) ?: FavoriteLinkPreviewUi.LibraryPending
                        },
                        onFailure = { FavoriteLinkPreviewUi.Failed }
                    )
                }
                .onEach { _preview.value = it }
                .firstOrNull { it is FavoriteLinkPreviewUi.Ready }
        }
    }

    fun choose(choice: NavidromeFavoriteSyncChoice) {
        val repository = target.value ?: return
        previewJob?.cancel()
        viewModelScope.launch {
            repository.favoriteSync.setChoice(choice)
            if (choice != NavidromeFavoriteSyncChoice.OFF) repository.syncFavorites()
        }
    }

    /** Closing the dialog without answering asks again on the next launch (or for a different server). */
    fun postpone() {
        previewJob?.cancel()
        target.value?.accountId?.let { accountId -> dismissedThisSession.update { it + accountId } }
    }
}
