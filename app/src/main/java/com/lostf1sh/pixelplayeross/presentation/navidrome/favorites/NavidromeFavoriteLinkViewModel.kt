package com.lostf1sh.pixelplayeross.presentation.navidrome.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeFavoriteLinkPreview
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeFavoriteSyncChoice
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeFavoriteSyncState
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.net.URI
import javax.inject.Inject

sealed interface FavoriteLinkPreviewUi {
    data object Loading : FavoriteLinkPreviewUi
    /** The server's songs aren't in the library yet, so nothing can be counted. */
    data object LibraryPending : FavoriteLinkPreviewUi
    data object Failed : FavoriteLinkPreviewUi
    data class Ready(val preview: NavidromeFavoriteLinkPreview) : FavoriteLinkPreviewUi
}

/** First-link question and on/off switch for syncing liked songs with Subsonic server stars. */
@HiltViewModel
class NavidromeFavoriteLinkViewModel @Inject constructor(
    private val repository: NavidromeRepository
) : ViewModel() {

    val syncState: StateFlow<NavidromeFavoriteSyncState> = repository.favoriteSync.state

    private val dismissedAccountKeys = MutableStateFlow<Set<String>>(emptySet())

    /** Ask once per server: while signed in without an answer, unless put off for that account this session. */
    val shouldPrompt: StateFlow<Boolean> = combine(
        repository.isLoggedInFlow,
        syncState,
        dismissedAccountKeys
    ) { loggedIn, state, dismissed ->
        loggedIn && state.needsChoice && state.accountKey !in dismissed
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _preview = MutableStateFlow<FavoriteLinkPreviewUi>(FavoriteLinkPreviewUi.Loading)
    val preview: StateFlow<FavoriteLinkPreviewUi> = _preview.asStateFlow()
    private var previewJob: Job? = null

    /** Host of the server, for the dialog text. */
    val serverName: String?
        get() = repository.serverUrl?.let { url -> runCatching { URI(url).host }.getOrNull() ?: url }

    fun loadPreview() {
        previewJob?.cancel()
        _preview.value = FavoriteLinkPreviewUi.Loading
        previewJob = viewModelScope.launch {
            _preview.value = repository.favoriteSync.previewFirstLink().fold(
                onSuccess = { preview ->
                    preview?.let(FavoriteLinkPreviewUi::Ready) ?: FavoriteLinkPreviewUi.LibraryPending
                },
                onFailure = { FavoriteLinkPreviewUi.Failed }
            )
        }
    }

    fun choose(choice: NavidromeFavoriteSyncChoice) {
        previewJob?.cancel()
        viewModelScope.launch {
            repository.favoriteSync.setChoice(choice)
            if (choice != NavidromeFavoriteSyncChoice.OFF) repository.syncFavorites()
        }
    }

    /** Closing the dialog without answering asks again on the next launch (or for a different server). */
    fun postpone() {
        previewJob?.cancel()
        syncState.value.accountKey?.let { key ->
            dismissedAccountKeys.value = dismissedAccountKeys.value + key
        }
    }
}
