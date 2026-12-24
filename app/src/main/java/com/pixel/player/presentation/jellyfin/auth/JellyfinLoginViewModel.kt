package com.pixel.player.presentation.jellyfin.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.jellyfin.model.JellyfinCredentials
import com.pixel.player.data.jellyfin.model.JellyfinLibrary
import com.pixel.player.data.stream.LocalNetworkAccess
import com.pixel.player.data.worker.JellyfinSyncWorker
import com.pixel.player.presentation.jellyfin.jellyfinErrorText
import com.pixel.player.utils.UserText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface JellyfinLoginState {
    data object Idle : JellyfinLoginState
    data object Loading : JellyfinLoginState

    /** The server is on the local network, which needs a permission first. */
    data object NeedsLocalNetwork : JellyfinLoginState

    /**
     * Authenticated, but the server exposes more than one music library —
     * ask which ones to sync before the first sync runs.
     */
    data class SelectLibraries(
        val username: String,
        val libraries: ImmutableList<JellyfinLibrary>
    ) : JellyfinLoginState

    data class Success(val username: String) : JellyfinLoginState
    data class Error(val message: UserText) : JellyfinLoginState
}

@HiltViewModel
class JellyfinLoginViewModel @Inject constructor(
    private val repository: JellyfinRepository,
    private val workManager: WorkManager,
    private val localNetworkAccess: LocalNetworkAccess
) : ViewModel() {

    /** The typed password. Kept here and not in saved state, which reaches the disk. */
    var password by mutableStateOf("")

    private val _state = MutableStateFlow<JellyfinLoginState>(JellyfinLoginState.Idle)
    val state: StateFlow<JellyfinLoginState> = _state.asStateFlow()

    /** The signed-in account's server and user name when its session is renewed, else null. */
    val savedServerUrl: String? = repository.serverUrl.takeIf { repository.isLoggedIn }
    val savedUsername: String? = repository.username.takeIf { repository.isLoggedIn }

    fun login(serverUrl: String, username: String, password: String) {
        if (_state.value is JellyfinLoginState.Loading) return
        val credentials = JellyfinCredentials(serverUrl, username, password)
        if (credentials.requiresLocalNetworkAccess && localNetworkAccess.isMissing) {
            _state.value = JellyfinLoginState.NeedsLocalNetwork
            return
        }
        _state.value = JellyfinLoginState.Loading

        viewModelScope.launch {
            try {
                _state.value = repository.login(serverUrl, username, password).fold(
                    onSuccess = { loggedInUser -> stateAfterLogin(loggedInUser) },
                    onFailure = { error ->
                        if (localNetworkAccess.explains(error, credentials.normalizedServerUrl)) {
                            JellyfinLoginState.NeedsLocalNetwork
                        } else {
                            JellyfinLoginState.Error(jellyfinErrorText(error, signingIn = true))
                        }
                    }
                )
            } catch (e: CancellationException) {
                // The screen closed once the account was saved: sync all its libraries.
                if (repository.needsFirstSync) enqueueSync()
                throw e
            }
        }
    }

    /**
     * Fetch the server's libraries right after the first login. With more than one music
     * library the user picks what to sync; otherwise the first sync starts
     * immediately with everything included. An account that only signed in again keeps its choice.
     */
    private suspend fun stateAfterLogin(username: String): JellyfinLoginState {
        if (repository.needsFirstSync) {
            val libraries = repository.getLibraries().getOrElse { emptyList() }
            if (libraries.count { it.isMusic } > 1) {
                return JellyfinLoginState.SelectLibraries(username, libraries.toImmutableList())
            }
        }
        enqueueSync()
        return JellyfinLoginState.Success(username)
    }

    fun confirmLibrarySelection(libraryIds: Set<String>) {
        val current = _state.value as? JellyfinLoginState.SelectLibraries ?: return
        viewModelScope.launch {
            repository.setSelectedLibraryIds(libraryIds, current.libraries)
            enqueueSync()
            _state.value = JellyfinLoginState.Success(current.username)
        }
    }

    /** Dismissing the picker keeps the default: sync every music library. */
    fun skipLibrarySelection() {
        val current = _state.value as? JellyfinLoginState.SelectLibraries ?: return
        enqueueSync()
        _state.value = JellyfinLoginState.Success(current.username)
    }

    override fun onCleared() {
        // Closed with the picker still open, which counts as dismissing it.
        if (_state.value is JellyfinLoginState.SelectLibraries) enqueueSync()
    }

    /** Replaces a sync of the previous sign-in, which would end with the session it started with. */
    private fun enqueueSync() {
        JellyfinSyncWorker.enqueue(workManager, ExistingWorkPolicy.REPLACE)
    }

    fun clearError() {
        if (_state.value is JellyfinLoginState.Error) {
            _state.value = JellyfinLoginState.Idle
        }
    }

    fun reset() {
        _state.value = JellyfinLoginState.Idle
    }
}
