package com.pixel.player.presentation.navidrome.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.pixel.player.data.navidrome.NavidromeAccountSummary
import com.pixel.player.data.navidrome.NavidromeLoginError
import com.pixel.player.data.navidrome.NavidromeLoginRequest
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.loginAuthMethods
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.navidrome.model.NavidromeMusicFolder
import com.pixel.player.data.navidrome.authMethodAfterProbe
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.stream.LocalNetworkAccess
import com.pixel.player.data.worker.NavidromeSyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface NavidromeLoginState {
    data object Idle : NavidromeLoginState
    data object Loading : NavidromeLoginState

    /** The server is on the local network, which needs a permission first. */
    data object NeedsLocalNetwork : NavidromeLoginState

    /**
     * Authenticated, but the server exposes more than one music folder —
     * ask which ones to sync before the first sync runs.
     */
    data class SelectLibraries(
        val account: NavidromeAccountSummary,
        val musicFolders: ImmutableList<NavidromeMusicFolder>
    ) : NavidromeLoginState

    data class Success(val account: NavidromeAccountSummary) : NavidromeLoginState
    data class Error(val error: NavidromeLoginError) : NavidromeLoginState
}

/** What the login screen knows about the server behind the typed URL. */
sealed interface NavidromeServerProbeState {
    data object Idle : NavidromeServerProbeState
    data object Probing : NavidromeServerProbeState

    /** @property serverUrl The normalized URL the capabilities belong to. */
    data class Detected(val serverUrl: String, val capabilities: ServerCapabilities) : NavidromeServerProbeState
    data class Failed(val error: NavidromeLoginError) : NavidromeServerProbeState
}

/**
 * Server detection and sign-in method for the form being filled in. The address and user name stay
 * in the screen; one form adds one account, so an account list can reuse it unchanged.
 */
data class NavidromeLoginFormState(
    val probe: NavidromeServerProbeState = NavidromeServerProbeState.Idle,
    val authMethods: ImmutableList<NavidromeAuthMethod> = loginAuthMethods(null).toImmutableList(),
    val authMethod: NavidromeAuthMethod = NavidromeAuthMethod.TOKEN
) {
    val detectedCapabilities: ServerCapabilities?
        get() = (probe as? NavidromeServerProbeState.Detected)?.capabilities
}

@HiltViewModel
class NavidromeLoginViewModel @Inject constructor(
    private val accounts: NavidromeAccounts,
    private val workManager: WorkManager,
    private val localNetworkAccess: LocalNetworkAccess
) : ViewModel() {

    /** The typed password or API key. Kept here and not in saved state, which reaches the disk. */
    var secret by mutableStateOf("")

    private val _state = MutableStateFlow<NavidromeLoginState>(NavidromeLoginState.Idle)
    val state: StateFlow<NavidromeLoginState> = _state.asStateFlow()

    private val _form = MutableStateFlow(NavidromeLoginFormState())
    val form: StateFlow<NavidromeLoginFormState> = _form.asStateFlow()

    private var probeJob: Job? = null
    private var probedUrl: String? = null
    private var authMethodChosenByUser = false

    /**
     * Detects the server behind [serverUrl] after typing pauses. Skipped for a local server until
     * the local-network permission is granted, which signing in asks for.
     */
    fun onServerUrlChanged(serverUrl: String) {
        val credentials = NavidromeCredentials(serverUrl, "", "")
        val canProbe = !credentials.requiresLocalNetworkAccess || !localNetworkAccess.isMissing
        val normalizedUrl = credentials.normalizedServerUrl
        val probe = _form.value.probe
        val alreadyKnown = probe is NavidromeServerProbeState.Probing || probe is NavidromeServerProbeState.Detected
        if (normalizedUrl == probedUrl && alreadyKnown) return

        probeJob?.cancel()
        probedUrl = null
        if (serverUrl.isBlank() || !canProbe || credentials.connectionValidationError() != null) {
            applyProbe(NavidromeServerProbeState.Idle)
            return
        }
        probeJob = viewModelScope.launch {
            delay(PROBE_DEBOUNCE_MS)
            probedUrl = normalizedUrl
            applyProbe(NavidromeServerProbeState.Probing)
            applyProbe(
                accounts.probeServer(serverUrl).fold(
                    onSuccess = { NavidromeServerProbeState.Detected(normalizedUrl, it) },
                    onFailure = { NavidromeServerProbeState.Failed(NavidromeLoginError.from(it)) }
                )
            )
        }
    }

    fun selectAuthMethod(method: NavidromeAuthMethod) {
        if (method !in _form.value.authMethods) return
        authMethodChosenByUser = true
        _form.update { it.copy(authMethod = method) }
    }

    private fun applyProbe(probe: NavidromeServerProbeState) {
        _form.update { current ->
            // Keep the previous server's options while probing, so the selector doesn't jump.
            if (probe is NavidromeServerProbeState.Probing) return@update current.copy(probe = probe)
            val capabilities = (probe as? NavidromeServerProbeState.Detected)?.capabilities
            current.copy(
                probe = probe,
                authMethods = loginAuthMethods(capabilities).toImmutableList(),
                authMethod = authMethodAfterProbe(capabilities, current.authMethod, authMethodChosenByUser)
            )
        }
    }

    /** Signs in once. Credential errors are shown, never retried (Navidrome locks out repeated failures). */
    fun login(serverUrl: String, username: String, secret: String) {
        if (_state.value is NavidromeLoginState.Loading) return

        val form = _form.value
        val detected = form.probe as? NavidromeServerProbeState.Detected
        val request = NavidromeLoginRequest(
            serverUrl = serverUrl,
            username = username,
            secret = secret,
            authMethod = form.authMethod,
            probedCapabilities = detected?.capabilities?.takeIf {
                detected.serverUrl == NavidromeCredentials(serverUrl, "", "").normalizedServerUrl
            }
        )
        if (!request.isComplete) return
        val credentials = NavidromeCredentials(serverUrl, "", "")
        if (credentials.requiresLocalNetworkAccess && localNetworkAccess.isMissing) {
            _state.value = NavidromeLoginState.NeedsLocalNetwork
            return
        }

        viewModelScope.launch {
            _state.value = NavidromeLoginState.Loading

            val result = accounts.login(request)

            _state.value = result.fold(
                onSuccess = { account -> stateAfterLogin(account) },
                onFailure = { error ->
                    if (localNetworkAccess.explains(error, credentials.normalizedServerUrl)) {
                        NavidromeLoginState.NeedsLocalNetwork
                    } else {
                        NavidromeLoginState.Error(NavidromeLoginError.from(error))
                    }
                }
            )
        }
    }

    /**
     * Fetch the server's music folders right after login. With more than one
     * folder the user picks what to sync; otherwise the first sync starts
     * immediately with everything included.
     */
    private suspend fun stateAfterLogin(account: NavidromeAccountSummary): NavidromeLoginState {
        accountAwaitingSync = account.id
        val musicFolders = accounts.get(account.id)?.getMusicFolders()?.getOrNull().orEmpty()

        return if (musicFolders.size > 1) {
            NavidromeLoginState.SelectLibraries(account, musicFolders.toImmutableList())
        } else {
            enqueueInitialSync(account.id)
            NavidromeLoginState.Success(account)
        }
    }

    fun confirmLibrarySelection(folderIds: Set<String>) {
        val current = _state.value as? NavidromeLoginState.SelectLibraries ?: return
        accounts.get(current.account.id)?.setSelectedMusicFolderIds(folderIds, current.musicFolders)
        enqueueInitialSync(current.account.id)
        _state.value = NavidromeLoginState.Success(current.account)
    }

    /** Dismissing the picker keeps the default: sync every music folder. */
    fun skipLibrarySelection() {
        val current = _state.value as? NavidromeLoginState.SelectLibraries ?: return
        enqueueInitialSync(current.account.id)
        _state.value = NavidromeLoginState.Success(current.account)
    }

    /** The saved account whose first sync still waits for its folder list or the user's choice. */
    private var accountAwaitingSync: String? = null

    /** Closing the screen meanwhile keeps the default, like dismissing the picker. */
    override fun onCleared() {
        accountAwaitingSync?.let(::enqueueInitialSync)
    }

    private fun enqueueInitialSync(accountId: String) {
        accountAwaitingSync = null
        workManager.enqueueUniqueWork(
            NavidromeSyncWorker.allSyncWorkName(accountId),
            ExistingWorkPolicy.REPLACE,
            NavidromeSyncWorker.startAllSync(accountId)
        )
    }

    fun clearError() {
        if (_state.value is NavidromeLoginState.Error) {
            _state.value = NavidromeLoginState.Idle
        }
    }

    fun reset() {
        _state.value = NavidromeLoginState.Idle
    }

    private companion object {
        const val PROBE_DEBOUNCE_MS = 600L
    }
}
