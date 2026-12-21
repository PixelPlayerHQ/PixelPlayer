package com.lostf1sh.pixelplayeross.data.navidrome

import android.content.Context
import androidx.work.WorkManager
import com.lostf1sh.pixelplayeross.data.database.FavoritesDao
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.image.RemoteArtworkCache
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeScrobbleQueue
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncStateStore
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.worker.NavidromeSyncWorker
import com.lostf1sh.pixelplayeross.di.AppScope
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import timber.log.Timber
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
 */
@Singleton
class NavidromeAccounts internal constructor(
    private val store: NavidromeAccountStore,
    private val apiFactory: NavidromeApiFactory,
    private val repositoryFactory: (NavidromeAccountRecord, NavidromeApiService) -> NavidromeRepository,
    private val legacyDataMigration: suspend () -> Unit,
    private val appScope: CoroutineScope,
    private val onAccountInvalidated: (String) -> Unit = {},
    private val cancelAccountSyncs: (String) -> Unit = {}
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
        legacyDataMigration: NavidromeLegacyDataMigration,
        scrobbleQueue: NavidromeScrobbleQueue,
        streamProxy: Lazy<NavidromeStreamProxy>,
        workManager: Lazy<WorkManager>,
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
                awaitDataReady = legacyDataMigration::ensureDone,
                scrobbleQueue = scrobbleQueue
            )
        },
        legacyDataMigration = legacyDataMigration::ensureDone,
        appScope = appScope,
        onAccountInvalidated = { accountId -> streamProxy.get().invalidateAccount(accountId) },
        cancelAccountSyncs = { accountId -> NavidromeSyncWorker.cancelAllSync(workManager.get(), accountId) }
    )

    private val lock = Any()
    private val _repositories = MutableStateFlow<List<NavidromeRepository>>(emptyList())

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
        .stateIn(appScope, SharingStarted.Eagerly, emptyList())

    /** Whether at least one account is switched on. */
    val hasEnabledAccountFlow: StateFlow<Boolean> = enabledRepositories
        .map { it.isNotEmpty() }
        .stateIn(appScope, SharingStarted.Eagerly, false)

    /** Every saved account as shown on the accounts and dashboard screens. */
    val summaries: StateFlow<List<NavidromeAccountSummary>> = store.accounts
        .map { records -> records.map { it.toSummary() } }
        .stateIn(appScope, SharingStarted.Eagerly, store.accounts.value.map { it.toSummary() })

    /** The switched-on accounts, as shown on screens. */
    val enabledSummaries: StateFlow<List<NavidromeAccountSummary>> = summaries
        .map { list -> list.filter { it.enabled } }
        .stateIn(appScope, SharingStarted.Eagerly, summaries.value.filter { it.enabled })

    init {
        reconcile(store.accounts.value)
        RemoteArtworkCache.legacyNavidromePartition = store.legacyAccountId
        if (store.pendingLegacyDataMigration != null) {
            appScope.launch(Dispatchers.IO) {
                runCatching { awaitDataReady() }
                    .onFailure { Timber.e(it, "NavidromeAccounts: eager legacy data migration failed") }
            }
        }
        appScope.launch {
            store.accounts.collect { records ->
                reconcile(records)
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

    /** The account [ref] belongs to, given that legacy URIs belong to the migrated account. */
    fun accountIdOf(ref: NavidromeSongRef): String? = ref.resolveAccountId(store.legacyAccountId)

    /** Runs the one-time move of the single-server data; every database user awaits it. */
    suspend fun awaitDataReady() = legacyDataMigration()

    private fun reconcile(records: List<NavidromeAccountRecord>) = synchronized(lock) {
        val current = _repositories.value.associateBy { it.accountId }
        val next = records.map { record ->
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
        if (validationError != null) return Result.failure(NavidromeServerUrlException(validationError))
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
                return@withContext Result.failure(NavidromeServerUrlException(validationError))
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
            val existing = store.get(fresh.id)
            val saved = store.upsert(
                existing?.copy(
                    credentials = fresh.credentials,
                    authMethod = fresh.authMethod,
                    capabilities = capabilities ?: existing.capabilities,
                    enabled = true
                ) ?: fresh
            )
            reconcile(store.accounts.value)
            if (existing != null) onAccountInvalidated(saved.id)
            val repository = get(saved.id) ?: error("The saved account has no repository")
            repository.onSignedIn(saved)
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
     * Switches [accountId] on or off. Off, it stops syncing and playing and its songs leave the
     * library (keeping their likes and lyrics); on again, they come back under the same ids.
     */
    suspend fun setEnabled(accountId: String, enabled: Boolean) {
        val repository = get(accountId) ?: return
        store.update(accountId) { it.copy(enabled = enabled) }?.let(repository::onRecordChanged)
        if (enabled) {
            repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        } else {
            onAccountInvalidated(accountId)
            repository.hideFromLibrary()
        }
    }

    /** Removes [accountId] and only its data; the other accounts are untouched. */
    suspend fun remove(accountId: String) {
        val repository = get(accountId) ?: return
        onAccountInvalidated(accountId)
        cancelAccountSyncs(accountId)
        repository.removeAccountData()
        store.remove(accountId, repository.accountKey)
        reconcile(store.accounts.value)
    }
}
