@file:Suppress("DEPRECATION")
package com.lostf1sh.pixelplayeross.data.navidrome

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.database.AlbumEntity
import com.lostf1sh.pixelplayeross.data.database.ArtistEntity
import com.lostf1sh.pixelplayeross.data.database.FavoritesDao
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.database.NavidromeSongEntity
import com.lostf1sh.pixelplayeross.data.database.SongArtistCrossRef
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.SourceType
import com.lostf1sh.pixelplayeross.data.database.toSong
import com.lostf1sh.pixelplayeross.data.image.RemoteArtworkCache
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeMusicFolder
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeCatalogProgress
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeEmptyCatalogException
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeLibrarySync
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromePlaylistParseException
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromePlaylistSync
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromePlaylistSyncException
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSongCacheLock
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncProgress
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncStateStore
import com.lostf1sh.pixelplayeross.data.navidrome.sync.navidromeServerKey
import com.lostf1sh.pixelplayeross.data.navidrome.sync.navidromeServerKeyDigest
import com.lostf1sh.pixelplayeross.data.navidrome.sync.unifiedNavidromeLibraryState
import com.lostf1sh.pixelplayeross.data.network.navidrome.HttpStatusException
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.navidrome.playback.SubsonicStreamParams
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeResponseParser
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicException
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.stream.BulkSyncResult
import com.lostf1sh.pixelplayeross.data.stream.CloudMusicUtils
import androidx.work.WorkManager
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistCredit
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistParsingSettings
import com.lostf1sh.pixelplayeross.data.stream.resolveCloudSongArtists
import com.lostf1sh.pixelplayeross.data.worker.NavidromeSyncWorker
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.absoluteValue
import androidx.core.content.edit

/**
 * Repository for Navidrome/Subsonic music service.
 *
 * Manages authentication, playlist synchronization, and song caching.
 */
@Suppress("DEPRECATION")
@Singleton
class NavidromeRepository @Inject constructor(
    private val api: NavidromeApiService,
    private val dao: NavidromeDao,
    private val musicDao: MusicDao,
    favoritesDao: FavoritesDao,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playlistWriteBack: NavidromePlaylistWriteBack,
    private val workManager: Lazy<WorkManager>,
    @ApplicationContext private val context: Context,
    private val syncStateStore: NavidromeSyncStateStore = NavidromeSyncStateStore(context)
) {
    companion object {
        const val SYNC_THRESHOLD_MS = 24 * 60 * 60 * 1000L
        private const val TAG = "NavidromeRepo"
        private const val PREFS_NAME = "navidrome_prefs"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        private const val KEY_AUTH_METHOD = "auth_method"
        private const val KEY_SERVER_CAPABILITIES = "server_capabilities"
        private const val KEY_LAST_FULL_SYNC = "last_full_sync"

        private const val NAVIDROME_SONG_ID_OFFSET = 9_000_000_000_000L
        private const val NAVIDROME_ALBUM_ID_OFFSET = 10_000_000_000_000L
        private const val NAVIDROME_ARTIST_ID_OFFSET = 11_000_000_000_000L
        private const val NAVIDROME_PARENT_DIRECTORY = "/Cloud/Navidrome"
        private const val NAVIDROME_PLAYLIST_PREFIX = "navidrome_playlist:"
        const val LIBRARY_PLAYLIST_ID = "__library__"
    }

    private val prefs: SharedPreferences = createCredentialPrefs()

    private fun createEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun createCredentialPrefs(): SharedPreferences = try {
        createEncryptedPrefs()
    } catch (e: Exception) {
        Timber.e(e, "$TAG: EncryptedSharedPreferences unreadable, deleting and recreating")
        context.deleteSharedPreferences(PREFS_NAME)
        try {
            createEncryptedPrefs()
        } catch (e2: Exception) {
            Timber.e(e2, "$TAG: Encrypted prefs unavailable, falling back to plain")
            context.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE)
        }
    }

    private val _isLoggedInFlow = MutableStateFlow(false)
    val isLoggedInFlow: StateFlow<Boolean> = _isLoggedInFlow.asStateFlow()

    private val _account = MutableStateFlow<NavidromeAccountSummary?>(null)

    /** The signed-in account with its server type and capabilities; null when signed out. */
    val accountFlow: StateFlow<NavidromeAccountSummary?> = _account.asStateFlow()
    /** One library/playlist sync at a time, whichever job or screen started it. */
    private val syncMutex = Mutex()
    private val songCacheLock = NavidromeSongCacheLock(syncStateStore, ::currentServerKey)
    private val librarySync = NavidromeLibrarySync(api, dao, syncStateStore, songCacheLock)
    private val playlistSync = NavidromePlaylistSync(api, dao, syncStateStore, songCacheLock, playlistWriteBack)

    private val _lastSyncError = MutableStateFlow<String?>(null)

    /** The last failed sync's message for the signed-in server; null after a successful sync. */
    val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

    /**
     * Bumped on every credential/account/auth-method change so stream proxies drop cached URLs and
     * transcoding sessions from a prior account or auth method immediately.
     */
    private val _credentialEpoch = AtomicLong(0L)
    val credentialEpoch: Long
        get() = _credentialEpoch.get()

    /** The signed-in account's key for per-server sync state; null when signed out. */
    private fun currentServerKey(): String? {
        val server = prefs.getString(KEY_SERVER_URL, null)?.takeIf { it.isNotBlank() } ?: return null
        return navidromeServerKey(server, prefs.getString(KEY_USERNAME, null))
    }

    /** Covers are cached per server, since another server can use the same cover id for another image. */
    private fun onServerChanged() {
        _credentialEpoch.incrementAndGet()
        val serverKey = currentServerKey()
        RemoteArtworkCache.navidromeCachePartition = serverKey?.let(::navidromeServerKeyDigest)
        _lastSyncError.value = serverKey?.let { syncStateStore.read(it).lastError }
    }

    init {
        api.onAuthMethodChanged = { method ->
            if (api.getServerUrl() == prefs.getString(KEY_SERVER_URL, null)) {
                prefs.edit { putString(KEY_AUTH_METHOD, method.name) }
                _account.value = _account.value?.copy(authMethod = method)
                _credentialEpoch.incrementAndGet()
            }
        }
        api.onCapabilitiesChanged = { capabilities ->
            if (api.getServerUrl() == prefs.getString(KEY_SERVER_URL, null)) {
                prefs.edit { putString(KEY_SERVER_CAPABILITIES, capabilities.toJson()) }
                _account.value = _account.value?.copy(capabilities = capabilities)
            }
        }
        initFromSavedCredentials()
        if (isLoggedIn) playlistWriteBack.onLoggedIn(serverUrl, username)
    }

    /**
     * Initialize API from saved credentials, with the auth method they were saved with.
     */
    private fun initFromSavedCredentials() {
        val serverUrl = prefs.getString(KEY_SERVER_URL, null)
        if (serverUrl.isNullOrBlank()) return
        val stored = NavidromeStoredAccount.restore(
            serverUrl = serverUrl,
            username = prefs.getString(KEY_USERNAME, null),
            secret = prefs.getString(KEY_PASSWORD, null),
            authMethodKey = prefs.getString(KEY_AUTH_METHOD, null),
            capabilitiesJson = prefs.getString(KEY_SERVER_CAPABILITIES, null)
        )
        if (stored == null) {
            Timber.w("$TAG: Ignoring incomplete, insecure or invalid saved server credentials")
            api.clearCredentials()
            _isLoggedInFlow.value = false
            return
        }
        api.setCredentials(stored.credentials, stored.authMethod, stored.capabilities)
        _account.value = stored.toSummary()
        _isLoggedInFlow.value = true
        onServerChanged()
        Timber.d("$TAG: Restored ${stored.authMethod} credentials for ${stored.credentials.normalizedServerUrl}")
    }

    /**
     * Check if user is logged in.
     */
    val isLoggedIn: Boolean
        get() = _isLoggedInFlow.value

    /** Two-way sync of Liked songs with this account's server stars. */
    val favoriteSync = NavidromeFavoriteSync(
        api = api,
        musicDao = musicDao,
        favoritesDao = favoritesDao,
        prefs = prefs,
        currentAccountKey = {
            navidromeAccountKey(prefs.getString(KEY_SERVER_URL, null), prefs.getString(KEY_USERNAME, null))
        },
        isLoggedIn = { isLoggedIn }
    )

    /** Pushes queued like/unlike changes, then pulls the server's stars. A no-op until the user chose how to link. */
    suspend fun syncFavorites(): Result<Unit> = favoriteSync.sync()

    /**
     * Get the current server URL.
     */
    val serverUrl: String?
        get() = prefs.getString(KEY_SERVER_URL, null)

    /**
     * Get the current username.
     */
    val username: String?
        get() = prefs.getString(KEY_USERNAME, null)

    val selectedMusicFolderIdsFlow: Flow<Set<String>> =
        userPreferencesRepository.navidromeSelectedMusicFolderIdsFlow

    var lastFullSyncTime: Long
        get() = prefs.getLong(KEY_LAST_FULL_SYNC, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_FULL_SYNC, value) }

    /** Reads the signed-in server's capabilities if they aren't known yet (e.g. after an app update). */
    suspend fun loadServerCapabilitiesIfMissing() {
        if (!isLoggedIn || api.cachedCapabilities != null) return
        api.serverCapabilities().onFailure { Timber.w(it, "$TAG: Could not read server capabilities") }
    }

    /**
     * Reads a server's type, version and extensions without credentials, for the login screen.
     */
    suspend fun probeServer(serverUrl: String): Result<ServerCapabilities> {
        val validationError = NavidromeCredentials(serverUrl, "", "").connectionValidationError()
        if (validationError != null) return Result.failure(NavidromeServerUrlException(validationError))
        return api.probeServer(serverUrl)
    }

    /**
     * Signs in with the method in [request]. A single `ping` checks the credentials; auth
     * failures (Subsonic 40/44) are returned as-is and never retried, since Navidrome locks the
     * user out after repeated failures. Token sign-in still falls back to password on error 41/42.
     */
    suspend fun login(request: NavidromeLoginRequest): Result<NavidromeAccountSummary> {
        return withContext(Dispatchers.IO) {
            try {
                var credentials = request.credentials
                Timber.d("$TAG: Attempting ${request.authMethod} login to ${credentials.normalizedServerUrl}")

                val validationError = credentials.connectionValidationError()
                if (validationError != null) {
                    api.clearCredentials()
                    return@withContext Result.failure(NavidromeServerUrlException(validationError))
                }
                val probed = request.probedCapabilities
                api.setCredentials(credentials, request.authMethod, probed)

                val pingResult = api.ping()
                if (pingResult.isFailure) {
                    api.clearCredentials()
                    return@withContext Result.failure(
                        pingResult.exceptionOrNull() ?: Exception("Connection failed")
                    )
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
                    .onFailure { error -> Timber.w(error, "$TAG: Could not read server capabilities after login") }
                    .getOrNull()

                prefs.edit {
                    putString(KEY_SERVER_URL, credentials.normalizedServerUrl)
                    putString(KEY_USERNAME, credentials.username)
                    putString(KEY_PASSWORD, credentials.password)
                    putString(KEY_AUTH_METHOD, api.activeAuthMethod.name)
                    if (capabilities != null) {
                        putString(KEY_SERVER_CAPABILITIES, capabilities.toJson())
                    } else {
                        remove(KEY_SERVER_CAPABILITIES)
                    }
                }
                onServerChanged()
                favoriteSync.onAccountChanged()

                val account = NavidromeAccountSummary(
                    serverUrl = credentials.normalizedServerUrl,
                    username = credentials.username,
                    authMethod = api.activeAuthMethod,
                    capabilities = capabilities
                )
                _account.value = account
                _isLoggedInFlow.value = true
                playlistWriteBack.onLoggedIn(account.serverUrl, account.username)
                Timber.d("$TAG: Login successful for ${account.displayName}@${account.serverUrl}")
                Result.success(account)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.e(e, "$TAG: Login failed")
                api.clearCredentials()
                _isLoggedInFlow.value = false
                Result.failure(e)
            }
        }
    }

    /**
     * Logout and clear all cached data.
     */
    suspend fun logout() {
        Timber.d("$TAG: Logging out")
        workManager.get().cancelUniqueWork(NavidromeSyncWorker.WORK_NAME_ALL)
        playlistWriteBack.onLoggedOut()
        api.clearCredentials()
        prefs.edit { clear() }
        _account.value = null
        favoriteSync.onAccountChanged()

        val playlistsToDelete = dao.getAllPlaylistsList()
        playlistsToDelete.forEach { playlist ->
            deleteAppPlaylistForNavidromePlaylist(playlist.id)
        }

        songCacheLock.mutex.withLock {
            dao.clearAllSongs()
            musicDao.clearAllNavidromeSongs()
            dao.clearAllPlaylists()
        }
        syncStateStore.clearAll()
        onServerChanged()
        userPreferencesRepository.clearNavidromeSelectedMusicFolderIds()
        _isLoggedInFlow.value = false
    }

    suspend fun getMusicFolders(): Result<List<NavidromeMusicFolder>> {
        if (!isLoggedIn) {
            return Result.failure(Exception("Not logged in"))
        }

        return withContext(Dispatchers.IO) {
            api.getMusicFolders().map { folders ->
                NavidromeResponseParser.parseMusicFolders(folders)
                    .filter { it.id.isNotBlank() }
            }
        }
    }

    suspend fun setSelectedMusicFolderIds(folderIds: Set<String>) {
        userPreferencesRepository.setNavidromeSelectedMusicFolderIds(folderIds.filter { it.isNotBlank() }.toSet())
    }

    /**
     * Full sync, one at a time: the library (skipped while the server reports it unchanged, unless
     * [force]), the playlists that changed, then the unified library if its inputs changed.
     *
     * Fails with the first error. A failed library pass keeps the previous library;
     * [lastFullSyncTime] only moves when everything succeeded.
     */
    suspend fun syncAllPlaylistsAndSongs(
        force: Boolean = false,
        onProgress: ((NavidromeSyncProgress) -> Unit)? = null
    ): Result<BulkSyncResult> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val serverKey = currentServerKey()
            if (!isLoggedIn || serverKey == null) return@withLock Result.failure(IllegalStateException("Not logged in"))
            val progress: (NavidromeSyncProgress) -> Unit = onProgress ?: { _ -> }

            val libraryResult = runCatchingSync { runLibrarySync(serverKey, force, progress) }
            libraryResult.onFailure { Timber.w(it, "$TAG: Library sync failed") }

            progress(NavidromeSyncProgress(0.8f, context.getString(R.string.dash_status_fetching_playlists)))
            val playlistResult = runCatchingSync {
                playlistSync.syncAll(serverKey) { done, total ->
                    progress(
                        NavidromeSyncProgress(
                            0.8f + 0.15f * done / total,
                            context.getString(R.string.navidrome_sync_playlists_progress_format, done, total)
                        )
                    )
                }.also { applyAppPlaylistChanges(it) }
            }
            playlistResult.onFailure { Timber.w(it, "$TAG: Playlist sync failed") }

            progress(NavidromeSyncProgress(0.95f, context.getString(R.string.dash_status_updating_local)))
            val rebuildResult = runCatchingSync { rebuildUnifiedLibraryIfChanged() }
            rebuildResult.onFailure { Timber.e(it, "$TAG: Unified library update failed") }
            // Stars map through the unified ids, so they follow a successful rebuild. A favourite
            // sync failure is retried on the next sync and doesn't fail the library sync.
            if (rebuildResult.isSuccess) {
                syncFavorites().onFailure { Timber.w(it, "$TAG: Favourite sync failed") }
            }

            val playlists = playlistResult.getOrNull()
            val error = libraryResult.exceptionOrNull()
                ?: playlistResult.exceptionOrNull()
                ?: rebuildResult.exceptionOrNull()
                ?: playlists?.failures?.values?.firstOrNull()
                    ?.let { NavidromePlaylistSyncException(playlists.failures.size, it) }
            recordSyncResult(serverKey, error)
            if (error != null || playlists == null) {
                return@withLock Result.failure(error ?: IllegalStateException("Playlist sync failed"))
            }

            lastFullSyncTime = System.currentTimeMillis()
            progress(NavidromeSyncProgress(1f, context.getString(R.string.dash_status_sync_complete)))
            Result.success(
                BulkSyncResult(
                    playlistCount = playlists.playlists.size,
                    syncedSongCount = libraryResult.getOrThrow().songCount +
                        playlists.refreshed.sumOf { it.songs.size },
                    failedPlaylistCount = 0
                )
            )
        }
    }

    /**
     * Fetches one playlist (or, for [LIBRARY_PLAYLIST_ID], runs a forced library pass) and updates
     * the unified library.
     */
    suspend fun syncPlaylistSongs(playlistId: String): Result<Int> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val serverKey = currentServerKey()
            if (!isLoggedIn || serverKey == null) return@withLock Result.failure(IllegalStateException("Not logged in"))
            val result = runCatchingSync {
                val songCount = if (playlistId == LIBRARY_PLAYLIST_ID) {
                    runLibrarySync(serverKey, force = true, progress = {}).songCount
                } else if (playlistWriteBack.hasPendingChanges(playlistId)) {
                    Timber.d("$TAG: Playlist $playlistId has unsent edits, keeping the local copy")
                    0
                } else {
                    val refreshed = playlistSync.syncOne(serverKey, playlistId)
                    updateAppPlaylistForNavidromePlaylist(refreshed.id, refreshed.name, refreshed.songs)
                    refreshed.songs.size
                }
                rebuildUnifiedLibraryIfChanged()
                songCount
            }
            result.onFailure { Timber.w(it, "$TAG: Failed to sync playlist $playlistId") }
            result
        }
    }

    private suspend fun runLibrarySync(
        serverKey: String,
        force: Boolean,
        progress: (NavidromeSyncProgress) -> Unit
    ): NavidromeLibrarySync.Outcome {
        progress(NavidromeSyncProgress(0.02f, context.getString(R.string.navidrome_sync_checking_changes)))
        val outcome = librarySync.sync(
            serverKey = serverKey,
            folderIds = librarySyncFolderIds(),
            force = force,
            onCatalogPass = {
                progress(
                    NavidromeSyncProgress(0.05f, context.getString(R.string.dash_status_syncing_library), catalogPass = true)
                )
            },
            onProgress = { progress(catalogProgress(it)) }
        )
        val message = when (outcome) {
            is NavidromeLibrarySync.Outcome.Unchanged -> R.string.navidrome_sync_library_unchanged
            is NavidromeLibrarySync.Outcome.Committed -> R.string.dash_status_library_sync_complete
        }
        progress(NavidromeSyncProgress(0.78f, context.getString(message)))
        return outcome
    }

    private fun catalogProgress(progress: NavidromeCatalogProgress): NavidromeSyncProgress = when (progress) {
        is NavidromeCatalogProgress.Songs -> {
            val expected = progress.expected?.takeIf { it > 0L }
            NavidromeSyncProgress(
                fraction = 0.05f + 0.7f * (expected?.let { (progress.fetched.toFloat() / it).coerceAtMost(1f) } ?: 0f),
                message = if (expected != null) {
                    context.getString(R.string.navidrome_sync_fetched_songs_of_format, progress.fetched, expected)
                } else {
                    context.getString(R.string.navidrome_sync_fetched_songs_format, progress.fetched)
                },
                catalogPass = true
            )
        }
        is NavidromeCatalogProgress.Albums -> NavidromeSyncProgress(
            fraction = 0.05f + 0.7f * progress.done / progress.total,
            message = context.getString(R.string.navidrome_sync_fetched_albums_format, progress.done, progress.total),
            catalogPass = true
        )
    }

    /** The music folders a catalog pass covers; `listOf(null)` for the whole library. */
    private suspend fun librarySyncFolderIds(): List<String?> {
        val savedFolderIds = userPreferencesRepository.navidromeSelectedMusicFolderIdsFlow.first()
        if (savedFolderIds.isEmpty()) return listOf(null)
        // A subset was chosen: syncing everything because the folder list failed would pull in
        // folders the user left out, so the failure fails the sync.
        val folders = getMusicFolders().getOrThrow()
        val selected = selectedNavidromeMusicFolderIds(folders, savedFolderIds)
        return if (selected.isNotEmpty() && selected.size < folders.size) selected.sorted() else listOf(null)
    }

    private suspend fun applyAppPlaylistChanges(outcome: NavidromePlaylistSync.Outcome) {
        outcome.removedIds.forEach { deleteAppPlaylistForNavidromePlaylist(it) }
        outcome.refreshed.forEach { updateAppPlaylistForNavidromePlaylist(it.id, it.name, it.songs) }
    }

    private fun recordSyncResult(serverKey: String, error: Throwable?) {
        if (currentServerKey() != serverKey) return
        val message = error?.let(::syncErrorMessage)
        syncStateStore.update(serverKey) { it.copy(lastError = message) }
        _lastSyncError.value = message
    }

    /** A message for the dashboard and the failed job's output. */
    fun syncErrorMessage(error: Throwable): String = when (error) {
        is NavidromeEmptyCatalogException -> context.getString(R.string.navidrome_sync_error_empty_library)
        is NavidromePlaylistParseException -> context.getString(R.string.navidrome_sync_error_playlists_unreadable)
        is NavidromePlaylistSyncException -> context.resources.getQuantityString(
            R.plurals.navidrome_sync_error_playlist_failures, error.failedCount, error.failedCount
        )
        is SubsonicException -> context.getString(R.string.navidrome_sync_error_subsonic_format, error.serverMessage)
        is HttpStatusException -> context.getString(R.string.navidrome_sync_error_server_format, error.status)
        is IOException -> context.getString(R.string.navidrome_sync_error_network)
        else -> error.message ?: context.getString(R.string.navidrome_sync_error_generic)
    }

    /** Like [runCatching], but cancellation still cancels. */
    private inline fun <T> runCatchingSync(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Result.failure(e)
    }

    /**
     * Get all playlists as Flow.
     */
    fun getPlaylists(): Flow<List<NavidromePlaylistEntity>> = dao.getAllPlaylists()
        .combine(dao.getLibrarySongCount()) { playlists, librarySongCount ->
            navidromePlaylistsWithLibraryFallback(
                playlists = playlists,
                librarySongCount = librarySongCount,
                libraryName = context.getString(R.string.dash_library_playlist_title)
            )
        }

    /**
     * Get songs in a playlist as Flow of Song.
     */
    fun getPlaylistSongs(playlistId: String): Flow<List<Song>> {
        return dao.getSongsByPlaylist(playlistId).map { entities ->
            entities.map { it.toSong() }
        }
    }

    /**
     * Get all Navidrome songs as Flow.
     */
    fun getAllSongs(): Flow<List<Song>> {
        return dao.getAllNavidromeSongs().map { entities ->
            entities.map { it.toSong() }
        }
    }

    /**
     * Search for songs on the server.
     */
    suspend fun searchSongs(query: String, limit: Int = 30): Result<List<Song>> {
        if (!isLoggedIn) {
            return Result.failure(Exception("Not logged in"))
        }

        return withContext(Dispatchers.IO) {
            try {
                val result = api.searchSongs(query, count = limit)
                if (result.isFailure) {
                    return@withContext Result.failure(
                        result.exceptionOrNull() ?: Exception("Search failed")
                    )
                }

                val jsonObjects = result.getOrThrow()
                val navidromeSongs = NavidromeResponseParser.parseSongs(jsonObjects)
                val songs = navidromeSongs.map { it.toSong() }

                Result.success(songs)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.e(e, "$TAG: Search failed")
                Result.failure(e)
            }
        }
    }

    /**
     * Search local cached songs.
     */
    fun searchLocalSongs(query: String): Flow<List<Song>> {
        return dao.searchSongs(query).map { entities ->
            entities.map { it.toSong() }
        }
    }

    /**
     * Get the streaming URL for a song.
     *
     * @param songId The Navidrome song ID
     * @param params Transcoding and offset parameters; the default streams the original file
     * @return The streaming URL
     */
    fun getStreamUrl(songId: String, params: SubsonicStreamParams = SubsonicStreamParams.ORIGINAL): String =
        api.getStreamUrl(
            songId = songId,
            maxBitRate = params.maxBitRate,
            format = params.format,
            estimateContentLength = params.estimateContentLength,
            timeOffsetSeconds = params.timeOffsetSeconds
        )

    /**
     * Get the cover art URL for a song/album/artist.
     *
     * @param coverArtId The cover art ID
     * @param size Desired size in pixels
     * @return The cover art URL
     */
    fun getCoverArtUrl(coverArtId: String?, size: Int = 500): String? {
        if (coverArtId.isNullOrBlank()) return null
        return api.getCoverArtUrl(coverArtId, size)
    }

    /**
     * [syncUnifiedLibrarySongsFromNavidrome], skipped while nothing it reads has changed since the
     * last rebuild. Every local library scan calls this; a rebuild rewrites every Navidrome row and
     * reloads the app's song lists.
     */
    suspend fun syncUnifiedLibrarySongsFromNavidromeIfChanged() = withContext(Dispatchers.IO) {
        rebuildUnifiedLibraryIfChanged()
    }

    /** Rebuilds the Navidrome part of the unified library from the cached songs. */
    suspend fun syncUnifiedLibrarySongsFromNavidrome() = withContext(Dispatchers.IO) {
        songCacheLock.mutex.withLock {
            rebuildAndSaveState(
                currentServerKey(),
                userPreferencesRepository.groupByAlbumArtistFlow.first(),
                CloudArtistParsingSettings.read(userPreferencesRepository)
            )
        }
    }

    private suspend fun rebuildUnifiedLibraryIfChanged() = songCacheLock.mutex.withLock {
        val serverKey = currentServerKey()
        val groupByAlbumArtist = userPreferencesRepository.groupByAlbumArtistFlow.first()
        val artistSettings = CloudArtistParsingSettings.read(userPreferencesRepository)
        if (serverKey != null) {
            val state = syncStateStore.read(serverKey)
            val current = unifiedNavidromeLibraryState(
                songCacheRevision = state.songCacheRevision,
                groupByAlbumArtist = groupByAlbumArtist,
                artistSettings = artistSettings.stateValue(),
                unifiedSongCount = musicDao.getNavidromeSongCount()
            )
            if (state.unifiedLibraryState == current) return@withLock
        }
        rebuildAndSaveState(serverKey, groupByAlbumArtist, artistSettings)
    }

    /** Runs under [songCacheLock], so the revision read here describes the rows the rebuild reads. */
    private suspend fun rebuildAndSaveState(
        serverKey: String?,
        groupByAlbumArtist: Boolean,
        artistSettings: CloudArtistParsingSettings
    ) {
        val state = serverKey?.let(syncStateStore::read)
        rebuildUnifiedLibrary(
            groupByAlbumArtist = groupByAlbumArtist,
            artistSettings = artistSettings,
            // Songs missing from the cache only leave the unified library (with their favourites,
            // lyrics and playlist entries) when the cached library is the server's complete catalog.
            deletionsAllowed = state?.catalogComplete == true,
            albumCoverArt = serverKey?.let(syncStateStore::readAlbumCoverArt).orEmpty(),
            artistCredits = serverKey?.let(syncStateStore::readArtistCredits).orEmpty()
        )
        if (serverKey != null && state != null) {
            val rebuiltState = unifiedNavidromeLibraryState(
                songCacheRevision = state.songCacheRevision,
                groupByAlbumArtist = groupByAlbumArtist,
                artistSettings = artistSettings.stateValue(),
                unifiedSongCount = musicDao.getNavidromeSongCount()
            )
            syncStateStore.update(serverKey) { it.copy(unifiedLibraryState = rebuiltState) }
        }
    }

    private suspend fun rebuildUnifiedLibrary(
        groupByAlbumArtist: Boolean,
        artistSettings: CloudArtistParsingSettings,
        deletionsAllowed: Boolean,
        albumCoverArt: Map<String, String>,
        artistCredits: Map<String, CloudArtistCredit>
    ) {
        val navidromeSongs = dao.getDistinctNavidromeSongs(LIBRARY_PLAYLIST_ID)
        val existingUnifiedIds = musicDao.getAllNavidromeSongIds()

        if (navidromeSongs.isEmpty()) {
            if (existingUnifiedIds.isNotEmpty() && deletionsAllowed) {
                musicDao.clearAllNavidromeSongs()
            }
            return
        }

        val songs = ArrayList<SongEntity>(navidromeSongs.size)
        val artists = LinkedHashMap<Long, ArtistEntity>()
        val albums = LinkedHashMap<Long, AlbumEntity>()
        val crossRefs = mutableListOf<SongArtistCrossRef>()

        navidromeSongs.forEach { navidromeSong ->
            val songId = toUnifiedSongId(navidromeSong.navidromeId)
            val songArtists = resolveCloudSongArtists(
                artist = navidromeSong.artist,
                albumArtist = navidromeSong.albumArtist,
                title = navidromeSong.title,
                credit = artistCredits[navidromeSong.navidromeId],
                settings = artistSettings
            )
            val artistNames = songArtists.artistNames
            val primaryArtistName = artistNames.first()
            val primaryArtistId = toUnifiedArtistId(primaryArtistName)

            val albumArtistCredit = navidromeSong.albumArtist?.trim()?.takeIf { it.isNotBlank() }
            // The Artists tab groups under the credit's first artist; albums keep the full credit.
            val effectiveAlbumArtistName = songArtists.albumArtistName ?: primaryArtistName
            val albumArtistId = toUnifiedArtistId(effectiveAlbumArtistName)
            artists.putIfAbsent(
                albumArtistId,
                ArtistEntity(
                    id = albumArtistId,
                    name = effectiveAlbumArtistName,
                    trackCount = 0,
                    imageUrl = null
                )
            )
            val albumDisplayArtistName =
                if (groupByAlbumArtist) albumArtistCredit ?: primaryArtistName else primaryArtistName
            val albumDisplayArtistId = if (groupByAlbumArtist) albumArtistId else primaryArtistId

            artistNames.forEachIndexed { index, artistName ->
                val artistId = toUnifiedArtistId(artistName)
                artists.putIfAbsent(
                    artistId,
                    ArtistEntity(
                        id = artistId,
                        name = artistName,
                        trackCount = 0,
                        imageUrl = null
                    )
                )
                crossRefs.add(
                    SongArtistCrossRef(
                        songId = songId,
                        artistId = artistId,
                        isPrimary = index == 0
                    )
                )
            }

            val albumId = toUnifiedAlbumId(navidromeSong.albumId, navidromeSong.album)
            val albumName = navidromeSong.album.ifBlank { "Unknown Album" }
            albums.putIfAbsent(
                albumId,
                AlbumEntity(
                    id = albumId,
                    title = albumName,
                    artistName = albumDisplayArtistName,
                    artistId = albumDisplayArtistId,
                    songCount = 0,
                    dateAdded = navidromeSong.dateAdded,
                    year = navidromeSong.year,
                    // The album's own cover, not a track's (Navidrome gives tracks with embedded
                    // art their own `mf-` ids), so an album caches one image.
                    albumArtUriString = (navidromeSong.albumId?.let(albumCoverArt::get) ?: navidromeSong.coverArtId)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "navidrome_cover://$it" },
                    albumArtist = navidromeSong.albumArtist?.takeIf { it.isNotBlank() }
                )
            )

            songs.add(
                SongEntity(
                    id = songId,
                    title = navidromeSong.title,
                    artistName = navidromeSong.artist.ifBlank { primaryArtistName },
                    artistId = primaryArtistId,
                    albumArtist = navidromeSong.albumArtist?.takeIf { it.isNotBlank() },
                    albumArtistId = albumArtistId,
                    albumName = albumName,
                    albumId = albumId,
                    contentUriString = NavidromeSongUri.build(navidromeSong.navidromeId),
                    albumArtUriString = navidromeSong.coverArtId?.takeIf { it.isNotBlank() }
                        ?.let { "navidrome_cover://$it" },
                    duration = navidromeSong.duration,
                    // The parser prefers OpenSubsonic `genres` (in server order, first = primary);
                    // a song without one stores no genre, like local songs.
                    genre = navidromeSong.genre,
                    filePath = navidromeSong.path,
                    parentDirectoryPath = NAVIDROME_PARENT_DIRECTORY,
                    isFavorite = false,
                    lyrics = null,
                    trackNumber = navidromeSong.trackNumber,
                    discNumber = CloudMusicUtils.normalizeDiscNumber(navidromeSong.discNumber),
                    year = navidromeSong.year,
                    dateAdded = navidromeSong.dateAdded.takeIf { it > 0 }
                        ?: System.currentTimeMillis(),
                    mimeType = navidromeSong.mimeType,
                    bitrate = navidromeSong.bitRate?.let { it * 1000 },
                    sampleRate = null,
                    sourceType = SourceType.NAVIDROME
                )
            )
        }

        val albumCounts = songs.groupingBy { it.albumId }.eachCount()
        val finalAlbums = albums.values.map { album ->
            album.copy(songCount = albumCounts[album.id] ?: 0)
        }

        val deletedUnifiedIds = if (deletionsAllowed) {
            val currentUnifiedIds = songs.mapTo(HashSet(songs.size)) { it.id }
            existingUnifiedIds.filter { it !in currentUnifiedIds }
        } else {
            emptyList()
        }

        musicDao.incrementalSyncMusicData(
            songs = songs,
            albums = finalAlbums,
            artists = artists.values.toList(),
            crossRefs = crossRefs,
            deletedSongIds = deletedUnifiedIds
        )
    }

    /** The unified library id of server song [navidromeId]. */
    fun unifiedSongIdFor(navidromeId: String): Long = toUnifiedSongId(navidromeId)

    private fun toUnifiedSongId(navidromeId: String): Long {
        return -(NAVIDROME_SONG_ID_OFFSET + navidromeId.hashCode().toLong().absoluteValue)
    }

    private fun toUnifiedAlbumId(albumId: String?, albumName: String): Long {
        val normalized = if (!albumId.isNullOrBlank()) {
            albumId.hashCode().toLong().absoluteValue
        } else {
            albumName.lowercase().hashCode().toLong().absoluteValue
        }
        return -(NAVIDROME_ALBUM_ID_OFFSET + normalized)
    }

    private fun toUnifiedArtistId(artistName: String): Long {
        return -(NAVIDROME_ARTIST_ID_OFFSET + artistName.lowercase().hashCode().toLong().absoluteValue)
    }

    private fun getAppPlaylistIdForNavidrome(navidromePlaylistId: String): String {
        return "$NAVIDROME_PLAYLIST_PREFIX$navidromePlaylistId"
    }

    private suspend fun updateAppPlaylistForNavidromePlaylist(
        navidromePlaylistId: String,
        playlistName: String,
        navidromeEntities: List<NavidromeSongEntity>
    ) {
        try {
            val unifiedSongIds = navidromeEntities.map { entity ->
                toUnifiedSongId(entity.navidromeId).toString()
            }

            val appPlaylistId = getAppPlaylistIdForNavidrome(navidromePlaylistId)
            val allPlaylists = playlistPreferencesRepository.userPlaylistsFlow
            val existingPlaylist = withContext(Dispatchers.IO) {
                allPlaylists.map { playlists ->
                    playlists.find { it.id == appPlaylistId }
                }.first()
            }

            if (existingPlaylist != null) {
                playlistPreferencesRepository.updatePlaylist(
                    existingPlaylist.copy(
                        name = playlistName,
                        songIds = unifiedSongIds,
                        lastModified = System.currentTimeMillis(),
                        source = "NAVIDROME"
                    )
                )
                Timber.d("$TAG: Updated app playlist for Navidrome playlist $navidromePlaylistId")
            } else {
                playlistPreferencesRepository.createPlaylist(
                    name = playlistName,
                    songIds = unifiedSongIds,
                    customId = appPlaylistId,
                    source = "NAVIDROME"
                )
                Timber.d("$TAG: Created app playlist for Navidrome playlist $navidromePlaylistId")
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.e(e, "$TAG: Failed to update app playlist for Navidrome playlist $navidromePlaylistId")
        }
    }

    private suspend fun deleteAppPlaylistForNavidromePlaylist(navidromePlaylistId: String) {
        try {
            val appPlaylistId = getAppPlaylistIdForNavidrome(navidromePlaylistId)
            playlistPreferencesRepository.deletePlaylist(appPlaylistId)
            Timber.d("$TAG: Deleted app playlist for Navidrome playlist $navidromePlaylistId")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.w(e, "$TAG: Failed to delete app playlist for Navidrome playlist $navidromePlaylistId")
        }
    }

    /** Deletes the playlist here and on the server; read-only playlists stay. */
    suspend fun deletePlaylist(playlistId: String) {
        if (playlistId == LIBRARY_PLAYLIST_ID) return
        if (!playlistWriteBack.enqueueDelete(playlistId)) return
        val serverKey = currentServerKey() ?: return

        songCacheLock.write(serverKey) {
            dao.applyPlaylistSync(emptyList(), listOf(playlistId), emptyMap())
        }
        syncStateStore.update(serverKey) { it.copy(playlistFingerprints = it.playlistFingerprints - playlistId) }
        deleteAppPlaylistForNavidromePlaylist(playlistId)
        rebuildUnifiedLibraryIfChanged()
    }
}

internal fun navidromePlaylistsWithLibraryFallback(
    playlists: List<NavidromePlaylistEntity>,
    librarySongCount: Int,
    libraryName: String,
    nowMs: Long = System.currentTimeMillis()
): List<NavidromePlaylistEntity> {
    if (playlists.isNotEmpty() || librarySongCount <= 0) return playlists

    return listOf(
        NavidromePlaylistEntity(
            id = NavidromeRepository.LIBRARY_PLAYLIST_ID,
            name = libraryName,
            comment = null,
            owner = null,
            coverArtId = null,
            songCount = librarySongCount,
            duration = 0L,
            public = false,
            lastSyncTime = nowMs
        )
    )
}

internal fun selectedNavidromeMusicFolderIds(
    availableFolders: List<NavidromeMusicFolder>,
    savedFolderIds: Set<String>
): Set<String> {
    val availableIds = availableFolders.map { it.id }.filter { it.isNotBlank() }.toSet()
    if (availableIds.isEmpty()) return emptySet()

    val validSavedIds = savedFolderIds.intersect(availableIds)
    return validSavedIds.ifEmpty { availableIds }
}

/**
 * Convert a NavidromeSong to a Song model.
 */
fun NavidromeSong.toSong(): Song {
    return Song(
        id = "navidrome_$id",
        title = title,
        artist = artist,
        artistId = -1L,
        album = album,
        albumId = -1L,
        path = path,
        contentUriString = NavidromeSongUri.build(id),
        albumArtUriString = coverArt?.let { "navidrome_cover://$it" },
        duration = duration,
        genre = genre,
        mimeType = resolvedMimeType,
        bitrate = bitRate?.let { it * 1000 },
        sampleRate = null,
        year = year,
        trackNumber = trackNumber,
        discNumber = CloudMusicUtils.normalizeDiscNumber(discNumber),
        dateAdded = dateAddedOr(System.currentTimeMillis()),
        isFavorite = false,
        navidromeId = id
    )
}
