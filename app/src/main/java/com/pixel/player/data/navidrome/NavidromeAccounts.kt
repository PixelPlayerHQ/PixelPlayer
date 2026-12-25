package com.pixel.player.data.navidrome

import android.content.Context
import androidx.work.WorkManager
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.image.RemoteArtworkCache
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.navidrome.playback.NavidromeScrobbleQueue
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.data.navidrome.sync.NavidromeSyncStateStore
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistIds
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.stream.CloudAccountCleanup
import com.pixel.player.data.stream.CloudAccountRef
import com.pixel.player.data.stream.ServerUrlException
import com.pixel.player.data.worker.NavidromeSyncWorker
import com.pixel.player.di.AppScope
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Creates the API client of one account; tests replace it to talk to a fake server. */
fun interface NavidromeApiFactory {
    fun create(): NavidromeApiService
}

/**
 * Every saved Navidrome / Subsonic account, each with its own [NavidromeRepository] and API
 * client. Adding, renaming, switching off and removing accounts goes through here.
 *
 * Songs, covers and playlists name their account ([NavidromeSongUri], [NavidromeCoverUri]); legacy
 * single-server URIs without one belong to the migrated account ([NavidromeAccountStore.legacyAccountId]).
 *
 * Creating this opens the encrypted store, so code that runs at start-up gets it from
 * [NavidromeAccountsLoader].
 */
@Singleton
class NavidromeAccounts internal constructor(
    private val store: NavidromeAccountStore,
    private val apiFactory: NavidromeApiFactory,
    private val repositoryFactory: (NavidromeAccountRecord, NavidromeApiService) -> NavidromeRepository,
    private val appScope: CoroutineScope,
    private val onAccountInvalidated: (String) -> Unit = {},
    private val cancelAccountSyncs: (String) -> Unit = {},
    private val enqueueSync: (String) -> Unit = {},
    private val onSongsHidden: suspend () -> Unit = {},
    private val onDataRemoved: suspend (CloudAccountRef) -> Unit = {}
) {
    @Inject
    constructor(
        store: NavidromeAccountStore,
        okHttpClient: OkHttpClient,
        dao: NavidromeDao,
        musicDao: MusicDao,
        favoritesDao: FavoritesDao,
        playlistPreferencesRepository: PlaylistPreferencesRepository,
        userPreferencesRepository: UserPreferencesRepository,
        playlistWriteBack: Lazy<NavidromePlaylistWriteBack>,
        @ApplicationContext context: Context,
        syncStateStore: NavidromeSyncStateStore,
        scrobbleQueue: NavidromeScrobbleQueue,
        streamProxy: Lazy<NavidromeStreamProxy>,
        workManager: Lazy<WorkManager>,
        cleanup: Lazy<CloudAccountCleanup>,
        @AppScope appScope: CoroutineScope
    ) : this(
        store = store,
        apiFactory = { NavidromeApiService(okHttpClient) },
        repositoryFactory = { record, api ->
            NavidromeRepository(
                account = record,
                accountStore = store,
                api = api,
                dao = dao,
                musicDao = musicDao,
                favoritesDao = favoritesDao,
                playlistPreferencesRepository = playlistPreferencesRepository,
                userPreferencesRepository = userPreferencesRepository,
                playlistWriteBack = playlistWriteBack.get(),
                context = context,
                syncStateStore = syncStateStore,
                scrobbleQueue = scrobbleQueue
            )
        },
        appScope = appScope,
        onAccountInvalidated = { accountId -> streamProxy.get().invalidateAccount(accountId) },
        cancelAccountSyncs = { accountId -> NavidromeSyncWorker.cancelAllSync(workManager.get(), accountId) },
        enqueueSync = { accountId -> NavidromeSyncWorker.enqueueAllSync(workManager.get(), accountId) },
        onSongsHidden = { cleanup.get().onAccountSwitchedOff() },
        onDataRemoved = { account -> cleanup.get().onAccountRemoved(account) }
    )

    private val lock = Any()

    /**
     * By account id: held while the account is switched on or off, removed, or saved after a
     * sign-in. The same server and user always make the same id, so a sign-in that did not wait
     * for the removal of its account would lose its new songs and downloads to it.
     */
    private val accountMutexes = ConcurrentHashMap<String, Mutex>()

    private fun mutexOf(accountId: String): Mutex = accountMutexes.getOrPut(accountId) { Mutex() }

    // This flow and the ones below start with the saved accounts: a background job that opens the
    // accounts reads them at once, and would take an empty list for "no account".
    private val _repositories = MutableStateFlow<List<NavidromeRepository>>(
        store.accounts.value.map { record -> repositoryFactory(record, apiFactory.create()) }
    )

    /** One repository per saved account, switched on or not, in the order they were added. */
    val repositories: StateFlow<List<NavidromeRepository>> = _repositories.asStateFlow()

    /** The accounts that are switched on: they sync, play and show their songs. */
    val enabledRepositories: StateFlow<List<NavidromeRepository>> = repositories
        .flatMapLatest { repos ->
            if (repos.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(repos.map { repo -> repo.isLoggedInFlow.map { enabled -> repo.takeIf { enabled } } }) { list ->
                    list.filterNotNull()
                }
            }
        }
        .stateIn(appScope, SharingStarted.Eagerly, repositories.value.filter { it.isLoggedIn })

    /** Whether at least one account is switched on. */
    val hasEnabledAccountFlow: StateFlow<Boolean> = enabledRepositories
        .map { it.isNotEmpty() }
        .stateIn(appScope, SharingStarted.Eagerly, enabledRepositories.value.isNotEmpty())

    /** Every saved account as shown on the accounts and dashboard screens. */
    val summaries: StateFlow<List<NavidromeAccountSummary>> = store.accounts
        .map { records -> records.map { it.toSummary() } }
        .stateIn(appScope, SharingStarted.Eagerly, store.accounts.value.map { it.toSummary() })

    /** The switched-on accounts, as shown on screens. */
    val enabledSummaries: StateFlow<List<NavidromeAccountSummary>> = summaries
        .map { list -> list.filter { it.enabled } }
        .stateIn(appScope, SharingStarted.Eagerly, summaries.value.filter { it.enabled })

    init {
        RemoteArtworkCache.legacyNavidromePartition = store.legacyAccountId
        appScope.launch {
            store.accounts.collect {
                reconcile()
                RemoteArtworkCache.legacyNavidromePartition = store.legacyAccountId
            }
        }
    }

    val hasEnabledAccount: Boolean
        get() = _repositories.value.any { it.isLoggedIn }

    val legacyAccountId: String?
        get() = store.legacyAccountId

    fun get(accountId: String?): NavidromeRepository? =
        accountId?.let { id -> _repositories.value.firstOrNull { it.accountId == id } }

    /** The switched-on account of [ref], or null when it is unknown or switched off. */
    fun forSong(ref: NavidromeSongRef?): NavidromeRepository? =
        ref?.resolveAccountId(store.legacyAccountId)?.let(::get)?.takeIf { it.isLoggedIn }

    fun forSongUri(uri: String?): NavidromeRepository? = forSong(NavidromeSongUri.parse(uri))

    fun forCover(ref: NavidromeCoverRef?): NavidromeRepository? =
        ref?.let { it.accountId ?: store.legacyAccountId }?.let(::get)?.takeIf { it.isLoggedIn }

    /** The account [ref] belongs to, given that legacy URIs belong to [legacyAccountId]. */
    fun accountIdOf(ref: NavidromeSongRef): String? = ref.resolveAccountId(store.legacyAccountId)

    /** Reads the store itself: a list read before the lock could bring a removed account back. */
    private fun reconcile() = synchronized(lock) {
        val current = _repositories.value.associateBy { it.accountId }
        val next = store.accounts.value.map { record ->
            current[record.id]?.also { it.onRecordChanged(record) }
                ?: repositoryFactory(record, apiFactory.create())
        }
        if (next.map { it.accountId } != _repositories.value.map { it.accountId }) {
            _repositories.value = next
        }
    }

    /**
     * Reads a server's type, version and extensions without credentials, for the login screen.
     */
    suspend fun probeServer(serverUrl: String): Result<ServerCapabilities> {
        val validationError = NavidromeCredentials(serverUrl, "", "").connectionValidationError()
        if (validationError != null) return Result.failure(ServerUrlException(validationError))
        return apiFactory.create().probeServer(serverUrl)
    }

    /**
     * Signs in with the method in [request] and saves the account, or updates the credentials of
     * the account it already is. A single `ping` checks the credentials; auth failures (Subsonic
     * 40/44) are returned as-is and never retried, since Navidrome locks the user out after
     * repeated failures. Token sign-in still falls back to password on error 41/42.
     */
    suspend fun login(request: NavidromeLoginRequest): Result<NavidromeAccountSummary> = withContext(Dispatchers.IO) {
        val api = apiFactory.create()
        try {
            var credentials = request.credentials
            Timber.d("NavidromeAccounts: Attempting ${request.authMethod} login to ${credentials.normalizedServerUrl}")

            val validationError = credentials.connectionValidationError()
            if (validationError != null) {
                return@withContext Result.failure(ServerUrlException(validationError))
            }
            val probed = request.probedCapabilities
            api.setCredentials(credentials, request.authMethod, probed)

            val pingResult = api.ping()
            if (pingResult.isFailure) {
                return@withContext Result.failure(pingResult.exceptionOrNull() ?: Exception("Connection failed"))
            }

            if (request.authMethod == NavidromeAuthMethod.API_KEY) {
                // The key's owner names the account; a typed username is only a fallback.
                val owner = api.getTokenInfoUsername().getOrNull()
                if (owner != null && owner != credentials.username) {
                    credentials = credentials.copy(username = owner)
                    api.setCredentials(credentials, NavidromeAuthMethod.API_KEY, api.cachedCapabilities)
                }
            }

            // Probed capabilities came without credentials; re-read only when they're missing
            // or the ping reported another server version.
            val capabilities = api.serverCapabilities(forceRefresh = probed == null)
                .onFailure { error -> Timber.w(error, "NavidromeAccounts: Could not read server capabilities after login") }
                .getOrNull()

            val fresh = NavidromeAccountRecord(
                credentials = credentials.copy(serverUrl = credentials.normalizedServerUrl),
                authMethod = api.activeAuthMethod,
                capabilities = capabilities
            )
            val saved = mutexOf(fresh.id).withLock {
                val existing = store.get(fresh.id)
                store.upsert(
                    existing?.copy(
                        credentials = fresh.credentials,
                        authMethod = fresh.authMethod,
                        capabilities = capabilities ?: existing.capabilities,
                        enabled = true
                    ) ?: fresh
                ).also { record ->
                    reconcile()
                    if (existing != null) onAccountInvalidated(record.id)
                    val repository = get(record.id) ?: error("The saved account has no repository")
                    repository.onSignedIn(record)
                }
            }
            Timber.d("NavidromeAccounts: Login successful for ${saved.toSummary().displayName}@${saved.credentials.normalizedServerUrl}")
            Result.success(saved.toSummary())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.e(e, "NavidromeAccounts: Login failed")
            Result.failure(e)
        }
    }

    fun rename(accountId: String, name: String?) {
        store.update(accountId) { it.copy(customName = name?.trim()?.takeIf { trimmed -> trimmed.isNotEmpty() }) }
    }

    /**
     * Whether [appPlaylistId] is a playlist of a switched-off account. Its songs are out of the
     * library and edits can't reach the server, so screens leave it out until the account is on again.
     */
    fun isSwitchedOffPlaylist(appPlaylistId: String): Boolean {
        val accountId = NavidromeAppPlaylistIds.parse(appPlaylistId)
            ?.let { it.accountId ?: store.legacyAccountId }
            ?: return false
        return store.get(accountId)?.enabled == false
    }

    /**
     * Switches [accountId] on or off. Off, it stops syncing and playing and its songs leave the
     * library (keeping their likes, lyrics and downloads); on again, they come back under the same
     * ids and a sync is queued.
     */
    suspend fun setEnabled(accountId: String, enabled: Boolean) = changeAccount(accountId) {
        val repository = get(accountId) ?: return@changeAccount
        store.update(accountId) { it.copy(enabled = enabled) }?.let(repository::onRecordChanged)
        if (enabled) {
            enqueueSync(accountId)
            repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        } else {
            cancelAccountSyncs(accountId)
            onAccountInvalidated(accountId)
            repository.hideFromLibrary()
            onSongsHidden()
        }
    }

    /** Takes the songs of [accountId] out of the library if the account is switched off now. */
    suspend fun hideIfSwitchedOff(accountId: String) {
        // Looked up under the lock: a repository from before would not know that its account was
        // removed and added again meanwhile, and would hide the new songs.
        mutexOf(accountId).withLock {
            get(accountId)?.takeUnless { it.isLoggedIn }?.hideFromLibrary()
        }
    }

    /**
     * Removes [accountId] and only its data, downloads included; the other accounts are untouched.
     * When a part of it can't be deleted, the account stays, switched off, to be removed again.
     */
    suspend fun remove(accountId: String) = changeAccount(accountId) {
        val repository = get(accountId) ?: return@changeAccount
        val account = refOf(accountId)
        // If the process ends before the account is forgotten, it comes back switched off and can
        // be removed again, instead of syncing everything anew.
        store.update(accountId) { it.copy(enabled = false) }?.let(repository::onRecordChanged)
        onAccountInvalidated(accountId)
        cancelAccountSyncs(accountId)
        try {
            repository.removeAccountData()
            onDataRemoved(account)
            store.remove(accountId, repository.accountKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "NavidromeAccounts: Could not delete everything of a removed account")
        } finally {
            // The cleared repository never works again: an account that is still saved because a
            // step failed gets a new one.
            synchronized(lock) { _repositories.value = _repositories.value.filterNot { it === repository } }
            reconcile()
        }
    }

    /** Removes every account, also when the caller goes away after the first one. */
    suspend fun removeAll() {
        appScope.async { repositories.value.forEach { remove(it.accountId) } }.await()
    }

    /** Runs [change] to its end even when the caller, a screen the user may leave, goes away. */
    private suspend fun changeAccount(accountId: String, change: suspend () -> Unit) {
        appScope.async { mutexOf(accountId).withLock { change() } }.await()
    }

    private fun refOf(accountId: String) =
        CloudAccountRef.Navidrome(accountId, ownsLegacyUris = store.legacyAccountId == accountId)
}
