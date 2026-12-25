@file:Suppress("DEPRECATION")
package com.pixel.player.data.jellyfin

import android.content.Context
import android.content.SharedPreferences
import androidx.work.WorkManager
import com.pixel.player.BuildConfig
import com.pixel.player.R
import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.JellyfinDao
import com.pixel.player.data.database.JellyfinPlaylistEntity
import com.pixel.player.data.database.JellyfinSongEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.SourceType
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.database.toSong
import com.pixel.player.data.favorites.CloudFavoriteSync
import com.pixel.player.data.favorites.FavoriteFirstLinkMode
import com.pixel.player.data.favorites.FavoritePushOutcome
import com.pixel.player.data.favorites.FavoriteRemote
import com.pixel.player.data.jellyfin.model.JellyfinCredentials
import com.pixel.player.data.jellyfin.model.JellyfinLibrary
import com.pixel.player.data.jellyfin.model.JellyfinSong
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.model.Song
import com.pixel.player.data.network.jellyfin.JellyfinApiService
import com.pixel.player.data.network.jellyfin.JellyfinResponseParser
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.preferences.openCredentialPreferences
import com.pixel.player.data.stream.BulkSyncResult
import com.pixel.player.data.stream.CloudAccountCleanup
import com.pixel.player.data.stream.CloudAccountRef
import com.pixel.player.data.stream.CloudMusicUtils
import com.pixel.player.data.stream.ServerUrlException
import com.pixel.player.data.stream.CloudArtistParsingSettings
import com.pixel.player.data.stream.CloudLibrary
import com.pixel.player.data.stream.cloudArtistCreditOf
import com.pixel.player.data.stream.deleteLyricsFiles
import com.pixel.player.data.stream.resolveCloudSongArtists
import com.pixel.player.data.stream.writeCloudLibrary
import com.pixel.player.data.worker.JellyfinAccountRemovalWorker
import com.pixel.player.data.worker.JellyfinSyncWorker
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.foldedNameOrder
import com.pixel.player.utils.userText
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import timber.log.Timber
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.absoluteValue

@Suppress("DEPRECATION")
@Singleton
class JellyfinRepository @Inject constructor(
    private val api: JellyfinApiService,
    private val dao: JellyfinDao,
    private val musicDao: MusicDao,
    private val favoritesDao: FavoritesDao,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val artistCreditsStore: JellyfinArtistCreditsStore,
    private val playlistWriteBack: JellyfinPlaylistWriteBack,
    private val libraryStaging: JellyfinLibraryStaging,
    private val accountCleanup: Lazy<CloudAccountCleanup>,
    private val workManager: Lazy<WorkManager>,
    @ApplicationContext private val context: Context
) {
    private companion object {
        private const val TAG = "JellyfinRepo"
        private const val PREFS_NAME = "jellyfin_prefs"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_USERNAME = "username"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_DATA_OWNER = "data_owner"
        private const val KEY_LAST_FULL_SYNC = "last_full_sync"
        private const val KEY_SYNC_INCOMPLETE = "full_sync_incomplete"
        private const val KEY_SONG_CACHE_REVISION = "song_cache_revision"
        private const val KEY_UNIFIED_LIBRARY_STATE = "unified_library_state"
        private const val KEY_SESSION_EXPIRED = "session_expired"
        private const val KEY_REMOVAL_PENDING = "account_removal_pending"
        private const val KEY_SYNCED_LIBRARY_IDS = "synced_library_ids"
        private const val KEY_SEPARATE_SONG_IDS = "separate_song_ids"

        private const val JELLYFIN_SONG_ID_OFFSET = 12_000_000_000_000L
        private const val JELLYFIN_ALBUM_ID_OFFSET = 13_000_000_000_000L
        private const val JELLYFIN_PARENT_DIRECTORY = "/Cloud/Jellyfin"
        private const val JELLYFIN_GENRE = GenreParser.JELLYFIN_PLACEHOLDER
        private const val JELLYFIN_PLAYLIST_PREFIX = "jellyfin_playlist:"
        private const val LIBRARY_PLAYLIST_ID = "__library__"

        private const val LIBRARY_PAGE_SIZE = 500

        /** Ids per `IN (…)`, below SQLite's limit of 999 bound values. */
        private const val ID_BATCH_SIZE = 900

        /** How often a sync starts over when the server's library changes while it is read. */
        private const val MAX_LIBRARY_RESTARTS = 2

        // How a full sync's progress is split between its steps.
        private const val LIBRARY_PROGRESS_SHARE = 0.75f
        private const val PLAYLISTS_PROGRESS_SHARE = 0.2f
    }

    private val credentialPreferences = openCredentialPreferences(context, PREFS_NAME)
    private val prefs: SharedPreferences = credentialPreferences.prefs

    /**
     * The unencrypted file that takes the place of [prefs] while the encrypted one can't be opened.
     * It always names the user the data on this phone belongs to, so that a sign-in can tell then
     * too whether it replaces that user.
     */
    private val plainPrefs: SharedPreferences =
        context.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE)

    private val _isLoggedInFlow = MutableStateFlow(false)
    val isLoggedInFlow: StateFlow<Boolean> = _isLoggedInFlow.asStateFlow()

    private val _sessionExpired = MutableStateFlow(false)

    /**
     * Whether the server refuses the saved sign-in (a changed password, a removed device). The
     * account and its data stay; signing in again repairs it.
     */
    val sessionExpiredFlow: StateFlow<Boolean> = _sessionExpired.asStateFlow()

    /** Serializes signing in, signing out and what they delete. */
    private val accountMutex = Mutex()

    /** Counts the accounts signed in to; work started for an earlier one must not store its results. */
    private val sessionGeneration = AtomicLong()

    init {
        if (!credentialPreferences.isFallback) takeOverPlainPreferences()
        // An interrupted removal keeps the credentials until it is finished, but the account is gone.
        if (!prefs.getBoolean(KEY_REMOVAL_PENDING, false)) initFromSavedCredentials()
        if (isLoggedIn) {
            _sessionExpired.value = prefs.getBoolean(KEY_SESSION_EXPIRED, false)
            val userId = prefs.getString(KEY_USER_ID, null)
            playlistWriteBack.onLoggedIn(userId)
            if (plainPrefs.getString(KEY_DATA_OWNER, null) != userId) {
                plainPrefs.edit().putString(KEY_DATA_OWNER, userId).apply()
            }
        }
        api.onSessionChecked = ::onSessionChecked
    }

    /**
     * Moves what was saved while the encrypted file couldn't be opened into it. That is newer: a
     * sign-in then renewed the account in there or replaced it, see [removeAccount].
     */
    private fun takeOverPlainPreferences() {
        if (!plainPrefs.contains(KEY_USER_ID) && !plainPrefs.contains(KEY_REMOVAL_PENDING)) return
        val editor = prefs.edit()
        plainPrefs.all.forEach { (key, value) ->
            when (value) {
                is String -> if (key != KEY_DATA_OWNER) editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Long -> editor.putLong(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstanceTo(HashSet<String>()))
            }
        }
        if (editor.commit()) plainPrefs.edit().clear().commit()
    }

    /** The user whose songs, playlists and downloads are on this phone, or null when nobody's are. */
    private fun dataOwner(): String? =
        prefs.getString(KEY_USER_ID, null)?.takeIf { it.isNotBlank() } ?: plainPrefs.getString(KEY_DATA_OWNER, null)

    private fun onSessionChecked(accepted: Boolean) {
        if (!isLoggedIn || !_sessionExpired.compareAndSet(expect = accepted, update = !accepted)) return
        prefs.edit().putBoolean(KEY_SESSION_EXPIRED, !accepted).apply()
    }

    /** Asks the server whether the saved sign-in still works, updating [sessionExpiredFlow]. */
    suspend fun checkSession() {
        if (isLoggedIn) api.getUserViews()
    }

    private fun initFromSavedCredentials() {
        val serverUrl = prefs.getString(KEY_SERVER_URL, null)
        val username = prefs.getString(KEY_USERNAME, null)
        val accessToken = prefs.getString(KEY_ACCESS_TOKEN, null)
        val userId = prefs.getString(KEY_USER_ID, null)

        if (!serverUrl.isNullOrBlank() && !username.isNullOrBlank() &&
            !accessToken.isNullOrBlank() && !userId.isNullOrBlank()) {
            val credentials = JellyfinCredentials(serverUrl, username, "", accessToken, userId)
            val validationError = credentials.connectionValidationError()
            if (validationError != null) {
                Timber.w("$TAG: Ignoring invalid saved Jellyfin server URL: $validationError")
                api.clearCredentials()
                _isLoggedInFlow.value = false
                return
            }
            api.setCredentials(credentials)
            _isLoggedInFlow.value = true
            Timber.d("$TAG: Restored credentials for $username@${credentials.normalizedServerUrl}")
        }
    }

    val isLoggedIn: Boolean
        get() = _isLoggedInFlow.value

    val serverUrl: String?
        get() = prefs.getString(KEY_SERVER_URL, null)

    /** When the last complete library and playlist sync finished, or 0 if none has. */
    val lastFullSyncTime: Long
        get() = prefs.getLong(KEY_LAST_FULL_SYNC, 0L)

    /** Whether the last full sync is too old, or a later one didn't get everything. */
    val isFullSyncDue: Boolean
        get() = prefs.getBoolean(KEY_SYNC_INCOMPLETE, false) ||
            isJellyfinFullSyncDue(lastFullSyncTime, System.currentTimeMillis())

    /** Whether the signed-in account has never finished a full sync. */
    val needsFirstSync: Boolean
        get() = isLoggedIn && lastFullSyncTime == 0L

    /** One full sync at a time, whoever started it. */
    private val fullSyncMutex = Mutex()

    private val _syncState = MutableStateFlow(JellyfinSyncState())

    /** The running full sync and how the last one ended. */
    val syncState: StateFlow<JellyfinSyncState> = _syncState.asStateFlow()

    /** Counts writes to the cached Jellyfin songs, so a unified-library rebuild can tell it is due. */
    private val songCacheRevision: Long
        get() = prefs.getLong(KEY_SONG_CACHE_REVISION, 0L)

    /**
     * Held by every write to the cached Jellyfin songs and every unified-library rebuild, so a
     * rebuild never reads a write's new revision together with the rows from before it.
     */
    private val songCacheMutex = Mutex()

    /** Two-way sync of Liked songs with the account's Jellyfin favourites. */
    val favoriteSync = CloudFavoriteSync(
        tag = TAG,
        prefs = prefs,
        favoritesDao = favoritesDao,
        remote = JellyfinFavoriteRemote(),
        currentAccountKey = ::currentAccountKey,
        isLoggedIn = { isLoggedIn },
        activeMode = {
            if (userPreferencesRepository.jellyfinSyncFavoritesFlow.first()) FavoriteFirstLinkMode.MERGE else null
        },
        loadMappings = ::loadFavoriteMappings
    )

    private fun currentAccountKey(): String? {
        val server = prefs.getString(KEY_SERVER_URL, null)?.takeIf { it.isNotBlank() } ?: return null
        val user = prefs.getString(KEY_USER_ID, null)?.takeIf { it.isNotBlank() } ?: return null
        return "$server|$user"
    }

    /** @throws JellyfinSessionEndedException when the account [session] was read for is no longer signed in. */
    private fun ensureSession(session: Long) {
        if (!isLoggedIn || sessionGeneration.get() != session) throw JellyfinSessionEndedException()
    }

    /**
     * Runs a write that belongs to the account [session] was read for. Removing the account waits
     * for a write under way and then deletes what it wrote; a later write fails instead of
     * bringing the account's songs or playlists back.
     */
    private suspend fun <T> inSession(session: Long, write: suspend () -> T): T = songCacheMutex.withLock {
        ensureSession(session)
        write()
    }

    /**
     * Runs a write to the cached Jellyfin songs, see [inSession]. Without [changesLibrary] (see
     * [changesUnifiedSongs]) the unified library stays current.
     */
    private suspend fun <T> writeSongCache(
        session: Long,
        changesLibrary: suspend () -> Boolean = { true },
        write: suspend () -> T
    ): T = inSession(session) {
        if (!changesLibrary()) return@inSession write()
        val previousIds = dao.getAllDistinctJellyfinIds()
        withContext(Dispatchers.IO) {
            // Bumped first, and with commit rather than apply, so a write that outlives an
            // unsaved bump cannot leave the unified library looking current.
            prefs.edit().putLong(KEY_SONG_CACHE_REVISION, songCacheRevision + 1).commit()
        }
        write().also { separateCollidingSongIds(previousIds) }
    }

    /**
     * Whether replacing the songs of [playlistIds] with [newSongs] adds, changes or drops a song of
     * the unified library. It takes a song in the cached library from there, so only songs that
     * aren't matter.
     */
    private suspend fun changesUnifiedSongs(
        playlistIds: Collection<String>,
        newSongs: Collection<JellyfinSongEntity> = emptyList()
    ): Boolean = playlistIds.chunked(ID_BATCH_SIZE).any { dao.hasSongsOutsideLibrary(it) } ||
        newSongs.mapTo(LinkedHashSet()) { it.jellyfinId }.chunked(ID_BATCH_SIZE)
            .any { dao.countLibrarySongs(it) < it.size }

    fun getAuthorizationHeader(): String? = api.getAuthorizationHeader()

    val username: String?
        get() = prefs.getString(KEY_USERNAME, null)

    /**
     * Signs in. For the user who is already signed in this only renews the session, and the songs,
     * likes, lyrics and unsent playlist changes stay, also when the server's address changed: a
     * Jellyfin user id exists on one server only. Another user replaces the saved account and its
     * data. A failed sign-in changes nothing.
     */
    suspend fun login(serverUrl: String, username: String, password: String): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                Timber.d("$TAG: Attempting login to $serverUrl as $username")

                val credentials = JellyfinCredentials(serverUrl, username, password)
                val validationError = credentials.connectionValidationError()
                if (validationError != null) {
                    return@withContext Result.failure(ServerUrlException(validationError))
                }

                val (accessToken, userId) = api.authenticateByName(
                    credentials.normalizedServerUrl, username, password
                ).getOrElse { return@withContext Result.failure(it) }
                // Leaving the screen while the server checks the password gives up the sign-in;
                // from here on it is finished, so the account is never half replaced.
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    accountMutex.withLock {
                        saveSignIn(credentials.copy(password = "", accessToken = accessToken, userId = userId))
                    }
                }
                Timber.d("$TAG: Login successful for $username@$serverUrl")
                Result.success(username)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.e(e, "$TAG: Login failed")
                Result.failure(e)
            }
        }
    }

    /** Call with [accountMutex] held. */
    private suspend fun saveSignIn(credentials: JellyfinCredentials) {
        val dataOwner = dataOwner()
        val removalPending = prefs.getBoolean(KEY_REMOVAL_PENDING, false)
        if (removalPending || (dataOwner != null && dataOwner != credentials.userId)) {
            JellyfinAccountRemovalWorker.enqueue(workManager.get())
            removeAccount()
        }

        // Null for a new account; differs from the new key when only the server's address changed.
        val previousAccountKey = currentAccountKey()
        val accountKey = "${credentials.normalizedServerUrl}|${credentials.userId}"
        if (previousAccountKey == null) playlistWriteBack.awaitIdle()
        favoriteSync.withSyncLock {
            val editor = prefs.edit()
                .putString(KEY_SERVER_URL, credentials.normalizedServerUrl)
                .putString(KEY_USERNAME, credentials.username)
                .putString(KEY_ACCESS_TOKEN, credentials.accessToken)
                .putString(KEY_USER_ID, credentials.userId)
                .remove(KEY_SESSION_EXPIRED)
            if (previousAccountKey == null) {
                sessionGeneration.incrementAndGet()
                favoriteSync.beginNewSession()
                favoriteSync.removeStoredState(editor, accountKey)
            } else if (previousAccountKey != accountKey) {
                favoriteSync.renameStoredAccount(editor, previousAccountKey, accountKey)
            }
            api.setCredentials(credentials)
            editor.commit()
            plainPrefs.edit().putString(KEY_DATA_OWNER, credentials.userId).commit()

            _sessionExpired.value = false
            _isLoggedInFlow.value = true
            playlistWriteBack.onLoggedIn(credentials.userId)
        }
        // A failure of the expired session is settled.
        _syncState.update { it.copy(lastOutcome = null) }
    }

    /**
     * Signs out and deletes everything of the account from the phone: its songs with their likes
     * and lyrics, playlists, unsent playlist changes and downloads. Once started it runs to the
     * end, whatever happens to the caller; what fails is left to [JellyfinAccountRemovalWorker].
     */
    suspend fun logout() = withContext(NonCancellable + Dispatchers.IO) {
        Timber.d("$TAG: Logging out")
        accountMutex.withLock {
            try {
                JellyfinAccountRemovalWorker.enqueue(workManager.get())
                removeAccount()
            } catch (e: Exception) {
                Timber.e(e, "$TAG: Could not delete everything of the account yet")
            }
        }
    }

    /**
     * Finishes a removal that failed or ended with the app's process, which would leave songs that
     * can't play. Throws when it fails again.
     */
    suspend fun finishInterruptedRemoval() {
        if (!prefs.getBoolean(KEY_REMOVAL_PENDING, false)) return
        accountMutex.withLock {
            if (prefs.getBoolean(KEY_REMOVAL_PENDING, false)) removeAccount()
        }
    }

    /**
     * Ends the session, then deletes the account's data. The credentials go last, marked as being
     * removed, so an interrupted removal can tell whose data is left. Throws when a step fails;
     * unless that was saving the mark, the account counts as signed out all the same. Call with
     * [accountMutex] held.
     */
    private suspend fun removeAccount() {
        val userId = dataOwner()
        // The mark comes before anything the user can see, or a process death would undo the sign-out.
        if (!prefs.edit().putBoolean(KEY_REMOVAL_PENDING, true).commit()) {
            prefs.edit().remove(KEY_REMOVAL_PENDING).apply()
            throw IOException("Could not save that the account is being removed")
        }
        // Then the session ends, so a running sync or favourite push discards its results.
        sessionGeneration.incrementAndGet()
        favoriteSync.beginNewSession()
        _isLoggedInFlow.value = false
        _sessionExpired.value = false
        workManager.get().cancelUniqueWork(JellyfinSyncWorker.WORK_NAME_ALL)
        favoriteSync.withSyncLock { api.clearCredentials() }
        playlistWriteBack.onLoggedOut(userId)
        userPreferencesRepository.clearJellyfinSelectedLibraryIds()
        userPreferencesRepository.clearJellyfinSyncFavorites()

        songCacheMutex.withLock {
            // The files go before the rows that tell which ones they are.
            val songIds = musicDao.getAllJellyfinSongIds().toHashSet()
            dao.getAllDistinctJellyfinIds().mapTo(songIds, ::toUnifiedSongId)
            deleteLyricsFiles(context.filesDir, songIds)
            dao.getAllPlaylistsList().forEach { playlist -> deleteAppPlaylistForJellyfinPlaylist(playlist.id) }
            dao.clearAllSongs()
            artistCreditsStore.clear()
            musicDao.clearAllJellyfinSongs()
            dao.clearAllPlaylists()
        }
        libraryStaging.clear()
        accountCleanup.get().onAccountRemoved(CloudAccountRef.Jellyfin)

        // The encrypted file that can't be opened now holds this account, and would bring it back.
        if (credentialPreferences.isFallback) context.deleteSharedPreferences(PREFS_NAME)
        prefs.edit().clear().commit()
        plainPrefs.edit().remove(KEY_DATA_OWNER).commit()
        separateSongIds = emptySet()
        syncedLibraryIds.value = null
        _syncState.update { it.copy(lastOutcome = null) }
    }

    val selectedLibraryIdsFlow: Flow<Set<String>> =
        userPreferencesRepository.jellyfinSelectedLibraryIdsFlow

    /** The library selection the last complete library sync used, null while unknown. */
    private val syncedLibraryIds = MutableStateFlow(
        // Encrypted preferences answer the default for an empty set, which here means all libraries.
        if (prefs.contains(KEY_SYNCED_LIBRARY_IDS)) {
            prefs.getStringSet(KEY_SYNCED_LIBRARY_IDS, null)?.toSet().orEmpty()
        } else {
            null
        }
    )

    /** Whether the selected libraries changed since the songs were last synced. */
    val librarySelectionNeedsSyncFlow: Flow<Boolean> =
        combine(selectedLibraryIdsFlow, syncedLibraryIds) { selected, synced -> synced != null && selected != synced }

    private fun saveSyncedLibraryIds(libraryIds: Set<String>) {
        prefs.edit().putStringSet(KEY_SYNCED_LIBRARY_IDS, libraryIds).apply()
        syncedLibraryIds.value = libraryIds
    }

    val syncFavoritesFlow: Flow<Boolean> =
        userPreferencesRepository.jellyfinSyncFavoritesFlow

    suspend fun setSyncFavoritesEnabled(enabled: Boolean) {
        userPreferencesRepository.setJellyfinSyncFavorites(enabled)
        if (!enabled) favoriteSync.resetStoredState()
    }

    suspend fun syncFavorites(): Result<Unit> = favoriteSync.sync()

    private inner class JellyfinFavoriteRemote : FavoriteRemote {
        override suspend fun setFavorite(
            ids: List<String>,
            favorite: Boolean,
            isCurrent: () -> Boolean
        ): FavoritePushOutcome {
            val applied = HashSet<String>()
            val retry = HashSet<String>()
            var lastError: Throwable? = null
            ids.forEachIndexed { index, id ->
                if (!isCurrent()) {
                    retry.addAll(ids.subList(index, ids.size))
                    return FavoritePushOutcome(applied = applied, retry = retry, lastError = lastError)
                }
                val result = if (favorite) api.markFavorite(id) else api.unmarkFavorite(id)
                if (result.isSuccess) {
                    applied += id
                } else {
                    retry += id
                    lastError = result.exceptionOrNull()
                }
            }
            return FavoritePushOutcome(applied = applied, retry = retry, lastError = lastError)
        }

        override suspend fun fetchFavorites(isCurrent: () -> Boolean): Result<Map<String, Long?>> {
            val remoteFavoriteIds = HashMap<String, Long?>()
            var startIndex = 0
            val pageSize = 500
            while (isCurrent()) {
                val (_, ids) = api.getFavoriteAudioIds(startIndex = startIndex, limit = pageSize)
                    .getOrElse { return Result.failure(it) }
                if (ids.isEmpty()) break
                ids.forEach { remoteFavoriteIds[it] = null }
                startIndex += ids.size
                if (ids.size < pageSize) break
            }
            return Result.success(remoteFavoriteIds)
        }
    }

    private suspend fun loadFavoriteMappings(): Map<String, Long> {
        val syncedMappings = musicDao.getAllJellyfinSongUriMappings()
        val jellyfinIdToSongId = HashMap<String, Long>(syncedMappings.size)
        syncedMappings.forEach { mapping ->
            val jellyfinId = mapping.contentUriString.removePrefix("jellyfin://")
            if (jellyfinId.isNotBlank() && jellyfinId != mapping.contentUriString) {
                jellyfinIdToSongId[jellyfinId] = mapping.id
            }
        }
        return jellyfinIdToSongId
    }

    /**
     * Fetch the user's media libraries (views) from the server. Includes
     * non-music views so the picker can show them disabled.
     */
    suspend fun getLibraries(): Result<List<JellyfinLibrary>> {
        if (!isLoggedIn) return Result.failure(Exception("Not logged in"))

        return withContext(Dispatchers.IO) {
            api.getUserViews().map { views ->
                JellyfinResponseParser.parseLibraries(views)
            }
        }
    }

    /** Saves which of the server's [libraries] to sync, see [savedJellyfinLibrarySelection]. */
    suspend fun setSelectedLibraryIds(libraryIds: Set<String>, libraries: List<JellyfinLibrary>) {
        if (syncedLibraryIds.value == null && lastFullSyncTime > 0L) saveSyncedLibraryIds(selectedLibraryIdsFlow.first())
        userPreferencesRepository.setJellyfinSelectedLibraryIds(savedJellyfinLibrarySelection(libraries, libraryIds))
    }

    /**
     * Turns a saved selection that names every one of the server's [libraries] into "all", so
     * libraries added to the server later are synced too.
     */
    suspend fun normalizeLibrarySelection(libraries: List<JellyfinLibrary>) {
        val saved = selectedLibraryIdsFlow.first()
        if (saved.isEmpty() || savedJellyfinLibrarySelection(libraries, saved).isNotEmpty()) return
        // It covers the same libraries, so songs synced with it are still up to date.
        if (syncedLibraryIds.value == saved) saveSyncedLibraryIds(emptySet())
        userPreferencesRepository.setJellyfinSelectedLibraryIds(emptySet())
    }

    suspend fun syncPlaylists(): Result<List<JellyfinPlaylistEntity>> = syncPlaylists(sessionGeneration.get())

    private suspend fun syncPlaylists(session: Long): Result<List<JellyfinPlaylistEntity>> {
        return withContext(Dispatchers.IO) {
            try {
                ensureSession(session)
                Timber.d("$TAG: Syncing playlists")
                // Local edits go first, so the list below already has them.
                playlistWriteBack.flush()
                val result = api.getPlaylists()
                if (result.isFailure) {
                    return@withContext Result.failure(
                        result.exceptionOrNull() ?: Exception("Failed to get playlists")
                    )
                }

                val jsonObjects = result.getOrThrow()
                val parsed = JellyfinResponseParser.parsePlaylists(jsonObjects)

                if (parsed.isEmpty() && jsonObjects.isNotEmpty()) {
                    Timber.w("$TAG: Parser returned empty playlists but JSON had items. Aborting.")
                    return@withContext Result.failure(Exception("Playlist parsing error"))
                }
                if (parsed.isEmpty() && dao.getPlaylistCount() > 0) {
                    // An empty list deletes every playlist here, so ask again before believing it.
                    val confirmed = api.getPlaylists().getOrElse { return@withContext Result.failure(it) }
                    if (confirmed.isNotEmpty()) {
                        return@withContext Result.failure(IOException("The server's playlists changed while they were read"))
                    }
                }
                ensureSession(session)
                playlistWriteBack.onServerPlaylistsSynced(parsed.mapTo(HashSet()) { it.id })
                // A deletion that couldn't be sent yet must not bring the playlist back.
                val pendingDeletes = playlistWriteBack.pendingDeletes()
                val playlists = parsed.filter { it.id !in pendingDeletes }

                val entities = playlists.map { playlist ->
                    JellyfinPlaylistEntity(
                        id = playlist.id,
                        name = playlist.name,
                        songCount = playlist.songCount,
                        duration = playlist.duration,
                        lastSyncTime = System.currentTimeMillis()
                    )
                }

                val remoteIds = entities.mapTo(HashSet()) { it.id }
                val stalePlaylists = dao.getAllPlaylistsList().filter { it.id !in remoteIds }

                if (stalePlaylists.isNotEmpty()) {
                    Timber.d("$TAG: Removing ${stalePlaylists.size} stale playlists")
                    writeSongCache(session, { changesUnifiedSongs(stalePlaylists.map { it.id }) }) {
                        stalePlaylists.forEach { stale ->
                            dao.deleteSongsByPlaylist(stale.id)
                            dao.deletePlaylist(stale.id)
                            deleteAppPlaylistForJellyfinPlaylist(stale.id)
                        }
                    }
                }

                inSession(session) {
                    entities.forEach { entity ->
                        // A rename still on its way keeps its new name.
                        val keepName = playlistWriteBack.hasPendingChanges(entity.id)
                        val name = if (keepName) dao.getPlaylistById(entity.id)?.name ?: entity.name else entity.name
                        dao.insertPlaylist(entity.copy(name = name))
                    }
                }

                if (stalePlaylists.isNotEmpty()) {
                    syncUnifiedLibrarySongsFromJellyfinIfChanged()
                }

                Timber.d("$TAG: Synced ${entities.size} playlists")
                Result.success(entities)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.e(e, "$TAG: Failed to sync playlists")
                Result.failure(e)
            }
        }
    }

    suspend fun syncPlaylistSongs(playlistId: String): Result<Int> {
        return withContext(Dispatchers.IO) {
            try {
                val session = sessionGeneration.get()
                ensureSession(session)
                if (playlistWriteBack.hasPendingChanges(playlistId)) {
                    Timber.d("$TAG: Playlist $playlistId has unsent edits, keeping the local copy")
                    return@withContext Result.success(0)
                }
                Timber.d("$TAG: Syncing songs for playlist $playlistId")
                val result = api.getPlaylistItems(playlistId)
                if (result.isFailure) {
                    return@withContext Result.failure(
                        result.exceptionOrNull() ?: Exception("Failed to get playlist")
                    )
                }

                val songJsons = result.getOrThrow()
                val songs = JellyfinResponseParser.parseSongs(songJsons)

                if (songs.isEmpty() && songJsons.isNotEmpty()) {
                    Timber.w("$TAG: FAILED to parse songs for playlist $playlistId. Aborting.")
                    return@withContext Result.failure(Exception("Parsing error"))
                }

                val entities = songs.map { song: JellyfinSong ->
                    song.toEntity(playlistId)
                }

                if (playlistWriteBack.hasPendingChanges(playlistId)) {
                    // Edited or deleted here while the answer was on its way.
                    return@withContext Result.success(0)
                }
                writeSongCache(session, { changesUnifiedSongs(listOf(playlistId), entities) }) {
                    dao.replacePlaylistSongs(playlistId, entities)
                }
                inSession(session) {
                    playlistWriteBack.saveFromServer(playlistId) {
                        val playlistName = dao.getPlaylistById(playlistId)?.name ?: "Playlist"
                        updateAppPlaylistForJellyfinPlaylist(playlistId, playlistName, entities)
                    }
                }

                Timber.d("$TAG: Synced ${entities.size} songs for playlist $playlistId")
                Result.success(entities.size)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.e(e, "$TAG: Failed to sync playlist songs")
                Result.failure(e)
            }
        }
    }

    /** @property isComplete Whether all of the server's songs were read, see [LibraryRead]. */
    private class SyncedLibrary(val songCount: Int, val isComplete: Boolean)

    /**
     * What a library sync read. Songs missing from [songs] have left the server's library only if
     * [isComplete]; otherwise the library changed while it was read, and some may have been missed.
     */
    private class LibraryRead(val songs: List<JellyfinSong>, val isComplete: Boolean)

    /** Replaces the cached library songs with the server's. A failure keeps the cached ones. */
    private suspend fun syncLibrarySongs(session: Long, onProgress: (Float) -> Unit): Result<SyncedLibrary> {
        return withContext(Dispatchers.IO) {
            try {
                ensureSession(session)
                Timber.d("$TAG: Syncing library songs from server")

                val savedLibraryIds = selectedLibraryIdsFlow.first()
                val musicLibraries = getLibraries().getOrElse { error ->
                    // Reading every library instead would bring in the ones the user left out.
                    if (savedLibraryIds.isNotEmpty()) throw error
                    Timber.w(error, "$TAG: Failed to load libraries; syncing all of them")
                    emptyList()
                }.filter { it.isMusic }
                val chosenLibraryIds = selectedJellyfinLibraryIds(musicLibraries, savedLibraryIds)
                val libraryIds: List<String?> =
                    if (chosenLibraryIds.size < musicLibraries.size) chosenLibraryIds.sorted() else listOf(null)

                val library = readLibrarySongs(session, libraryIds, onProgress)
                val uniqueSongs = library.songs.distinctBy { it.id }
                val entities = uniqueSongs.map { song -> song.toEntity(LIBRARY_PLAYLIST_ID) }
                val artistCredits = uniqueSongs.mapNotNull { song ->
                    cloudArtistCreditOf(song.artist, song.albumArtist, song.artists, song.albumArtists)
                        ?.let { song.id to it }
                }.toMap()

                writeSongCache(session) {
                    // The credits go under the same revision bump as the rows they describe.
                    if (library.isComplete) {
                        dao.replaceLibrarySongs(entities)
                        artistCreditsStore.write(artistCredits)
                        saveSyncedLibraryIds(savedLibraryIds)
                    } else {
                        dao.insertSongs(entities)
                        artistCreditsStore.write(artistCreditsStore.read() + artistCredits)
                    }
                }
                libraryStaging.clear()

                Timber.d("$TAG: Synced ${entities.size} library songs, complete: ${library.isComplete}")
                Result.success(SyncedLibrary(entities.size, library.isComplete))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.e(e, "$TAG: Failed to sync library songs")
                Result.failure(e)
            }
        }
    }

    /**
     * Reads the songs of [libraryIds] (null for all libraries at once), going on after the pages an
     * interrupted sync left. Starts over when the server's library changes meanwhile, but not
     * forever: the last attempt takes what it gets. Throws when a page can't be read; the pages
     * before it stay staged.
     */
    private suspend fun readLibrarySongs(
        session: Long,
        libraryIds: List<String?>,
        onProgress: (Float) -> Unit
    ): LibraryRead {
        repeat(MAX_LIBRARY_RESTARTS) {
            val library = readLibraryPages(session, libraryIds, stopOnChange = true, onProgress)
            if (library.isComplete) return library
            Timber.d("$TAG: The server's library changed while it was read, starting over")
            libraryStaging.clear()
        }
        return readLibraryPages(session, libraryIds, stopOnChange = false, onProgress)
    }

    /**
     * One attempt of [readLibrarySongs]. A page is found by its position, so when a song is added,
     * renamed or deleted on the server, others move between pages already read and pages still to
     * come, and the attempt may miss them.
     *
     * @param stopOnChange Whether to give up at the first sign of that, with no songs.
     */
    private suspend fun readLibraryPages(
        session: Long,
        libraryIds: List<String?>,
        stopOnChange: Boolean,
        onProgress: (Float) -> Unit
    ): LibraryRead {
        val accountKey = currentAccountKey() ?: throw JellyfinSessionEndedException()
        val pages = libraryStaging.resume(accountKey, libraryIds, System.currentTimeMillis()).toMutableList()
        val stopped = LibraryRead(emptyList(), isComplete = false)
        var isComplete = true
        libraryIds.forEachIndexed { position, libraryId ->
            var previous = pages.lastOrNull { it.libraryId == libraryId }
            // Time has passed since a staged page was read, so a library read to its end is
            // looked at once more too.
            var resumed = previous != null
            while (previous == null || resumed || !previous.isLast) {
                // Each page starts with the last song of the one before, which must still be there.
                val overlap = if (previous?.lastItemId == null) 0 else 1
                val startIndex = (previous?.endIndex ?: 0) - overlap
                currentCoroutineContext().ensureActive()
                ensureSession(session)
                val (total, items) = api.getMusicItems(startIndex, LIBRARY_PAGE_SIZE, libraryId).getOrThrow()
                // The account may have been removed, with its staged pages, during the request.
                ensureSession(session)

                var newItems = items
                if (previous != null) {
                    val moved = overlap > 0 && items.firstOrNull()?.optString("Id") != previous.lastItemId
                    if (!moved) newItems = items.drop(overlap)
                    // While a sync runs, songs may be added: they are read, or found by the next one.
                    val countChanged = if (resumed) total != previous.totalCount else total < previous.totalCount
                    if (moved || countChanged) {
                        if (stopOnChange) return stopped
                        isComplete = false
                    }
                }
                resumed = false

                val songs = JellyfinResponseParser.parseSongs(newItems)
                if (songs.isEmpty() && newItems.isNotEmpty()) throw JSONException("No song of the page could be read")
                val endIndex = startIndex + items.size
                val page = JellyfinLibraryPage(
                    libraryId = libraryId,
                    endIndex = endIndex,
                    lastItemId = items.lastOrNull()?.optString("Id"),
                    isLast = items.size < LIBRARY_PAGE_SIZE,
                    totalCount = total,
                    unreadableCount = newItems.size - songs.size,
                    songs = songs
                )
                libraryStaging.add(pages.size, page)
                pages += page
                previous = page
                onProgress((position + endIndex.toFloat() / maxOf(total, endIndex, 1)) / libraryIds.size)
            }

            val libraryPages = pages.filter { it.libraryId == libraryId }
            if (!holdEverySong(libraryPages) ||
                (libraryPages.last().endIndex == 0 && !isLibraryEmpty(session, libraryId))
            ) {
                if (stopOnChange) return stopped
                isComplete = false
            }
        }
        return LibraryRead(pages.flatMap { it.songs }, isComplete)
    }

    /**
     * Whether [pages] of one library hold every song the server counted. A song that is in them
     * twice moved behind the page it was on, and the one that took its place wasn't read.
     */
    private fun holdEverySong(pages: List<JellyfinLibraryPage>): Boolean {
        val songCount = pages.sumOf { it.songs.size }
        val songIds = pages.flatMapTo(HashSet(songCount)) { page -> page.songs.map { it.id } }
        return songIds.size == songCount && songCount + pages.sumOf { it.unreadableCount } >= pages.last().totalCount
    }

    /** Asks again about a library that answered empty, as believing it deletes all of its songs here. */
    private suspend fun isLibraryEmpty(session: Long, libraryId: String?): Boolean {
        val (total, items) = api.getMusicItems(0, LIBRARY_PAGE_SIZE, libraryId).getOrThrow()
        ensureSession(session)
        return total == 0 && items.isEmpty()
    }

    /**
     * Syncs the library, the playlists and then the unified library, one full sync at a time.
     *
     * Fails when neither the library nor the playlists could be read; when only one of them
     * failed, the result says so ([BulkSyncResult.libraryError], [BulkSyncResult.playlistsError]).
     * [syncState] follows it.
     */
    suspend fun syncAllPlaylistsAndSongs(
        onProgress: (JellyfinSyncProgress) -> Unit = {}
    ): Result<BulkSyncResult> = withContext(Dispatchers.IO) {
        fullSyncMutex.withLock {
            val session = sessionGeneration.get()
            try {
                val result = runFullSync(session) { progress ->
                    _syncState.value = JellyfinSyncState(progress = progress)
                    onProgress(progress)
                }
                ensureSession(session)
                _syncState.value = JellyfinSyncState(lastOutcome = JellyfinSyncOutcome(result))
                result
            } catch (e: JellyfinSessionEndedException) {
                Result.failure(e)
            } finally {
                _syncState.update { it.copy(progress = null) }
            }
        }
    }

    private suspend fun runFullSync(
        session: Long,
        report: (JellyfinSyncProgress) -> Unit
    ): Result<BulkSyncResult> {
        // Until it is complete, so that a sync that fails or ends with the process stays due.
        inSession(session) { prefs.edit().putBoolean(KEY_SYNC_INCOMPLETE, true).apply() }
        report(JellyfinSyncProgress(0f, userText(R.string.dash_status_syncing_library)))
        val libraryResult = syncLibrarySongs(session) { done ->
            report(JellyfinSyncProgress(done * LIBRARY_PROGRESS_SHARE, userText(R.string.dash_status_syncing_library)))
        }
        ensureSession(session)

        report(JellyfinSyncProgress(LIBRARY_PROGRESS_SHARE, userText(R.string.dash_status_fetching_playlists)))
        val playlistsResult = syncPlaylists(session)
        val playlists = playlistsResult.getOrDefault(emptyList())
        val library = libraryResult.getOrNull()
        var syncedSongCount = library?.songCount ?: 0
        var failedPlaylistCount = 0
        playlists.forEachIndexed { index, playlist ->
            ensureSession(session)
            syncPlaylistSongs(playlist.id)
                .onSuccess { count -> syncedSongCount += count }
                .onFailure { failedPlaylistCount++ }
            report(
                JellyfinSyncProgress(
                    LIBRARY_PROGRESS_SHARE + PLAYLISTS_PROGRESS_SHARE * (index + 1) / playlists.size,
                    userText(R.string.navidrome_sync_playlists_progress_format, index + 1, playlists.size)
                )
            )
        }
        ensureSession(session)

        // Whatever did arrive reaches the unified library, also when a part failed.
        report(
            JellyfinSyncProgress(
                LIBRARY_PROGRESS_SHARE + PLAYLISTS_PROGRESS_SHARE,
                userText(R.string.dash_status_updating_local)
            )
        )
        try {
            syncUnifiedLibrarySongsFromJellyfinIfChanged()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.e(e, "$TAG: Failed to sync unified library")
            return Result.failure(e)
        }
        syncFavorites()

        val libraryError = libraryResult.exceptionOrNull()
        val playlistsError = playlistsResult.exceptionOrNull()
        if (libraryError != null && playlistsError != null) return Result.failure(libraryError)

        // Anything short of a complete sync has the next dashboard visit sync again instead of
        // waiting out the threshold.
        if (library?.isComplete == true && playlistsError == null && failedPlaylistCount == 0) {
            inSession(session) {
                prefs.edit()
                    .putLong(KEY_LAST_FULL_SYNC, System.currentTimeMillis())
                    .remove(KEY_SYNC_INCOMPLETE)
                    .apply()
            }
        }
        return Result.success(
            BulkSyncResult(
                playlistCount = playlists.size,
                syncedSongCount = syncedSongCount,
                failedPlaylistCount = failedPlaylistCount,
                libraryError = libraryError,
                playlistsError = playlistsError
            )
        )
    }

    fun getPlaylists(): Flow<List<JellyfinPlaylistEntity>> =
        dao.getAllPlaylists().map { playlists -> playlists.sortedWith(compareBy(foldedNameOrder()) { it.name }) }

    /**
     * Deletes the playlists here and on the server; the ones the server won't let this account
     * change stay. Runs to the end once started: the server's copy goes first, and the local one
     * must follow.
     */
    suspend fun deletePlaylists(playlistIds: Collection<String>) {
        if (!isLoggedIn) return
        val session = sessionGeneration.get()
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                val deleted = inSession(session) { playlistWriteBack.enqueueDeletes(playlistIds) }
                if (deleted.isEmpty()) return@withContext
                writeSongCache(session, { changesUnifiedSongs(deleted) }) {
                    deleted.forEach { playlistId ->
                        dao.deleteSongsByPlaylist(playlistId)
                        dao.deletePlaylist(playlistId)
                        deleteAppPlaylistForJellyfinPlaylist(playlistId)
                    }
                }
                syncUnifiedLibrarySongsFromJellyfinIfChanged()
            } catch (e: JellyfinSessionEndedException) {
                Timber.d(e, "$TAG: Signing out deletes the playlists")
            }
        }
    }

    fun getAllSongs(): Flow<List<Song>> {
        return dao.getAllJellyfinSongs().map { entities ->
            entities.map { it.toSong() }
        }
    }

    suspend fun searchSongs(query: String, limit: Int = 30): Result<List<Song>> {
        if (!isLoggedIn) return Result.failure(Exception("Not logged in"))

        return withContext(Dispatchers.IO) {
            try {
                val result = api.searchSongs(query, limit)
                if (result.isFailure) {
                    return@withContext Result.failure(
                        result.exceptionOrNull() ?: Exception("Search failed")
                    )
                }
                val jellyfinSongs = JellyfinResponseParser.parseSongs(result.getOrThrow())
                Result.success(jellyfinSongs.map { it.toDisplaySong() })
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Timber.e(e, "$TAG: Search failed")
                Result.failure(e)
            }
        }
    }

    fun searchLocalSongs(query: String): Flow<List<Song>> {
        return dao.searchSongs(query).map { entities ->
            entities.map { it.toSong() }
        }
    }

    fun getStreamUrl(songId: String, maxBitRate: Int = 0): String {
        return api.getStreamUrl(songId, maxBitRate)
    }

    fun getImageUrl(itemId: String?, size: Int = 500): String? {
        if (itemId.isNullOrBlank()) return null
        return api.getImageUrl(itemId, maxWidth = size)
    }

    /** Item id of the album [songItemId] belongs to, whose image may differ from its songs' images. */
    suspend fun getAlbumItemId(songItemId: String): String? =
        dao.getSongByJellyfinId(songItemId)?.albumId?.takeIf { it.isNotBlank() }

    /** Cover item id of the album [songItemId] belongs to, or null if unknown. */
    suspend fun getAlbumCoverItemId(songItemId: String): String? {
        val albumArtUri = withContext(Dispatchers.IO) {
            musicDao.getAlbumArtUriByContentUri("jellyfin://$songItemId")
        } ?: return null
        return albumArtUri.removePrefix("jellyfin_cover://")
            .takeIf { it != albumArtUri && it.isNotBlank() }
    }

    /**
     * Rebuilds the Jellyfin part of the unified library from the cached songs, unless nothing it
     * reads has changed since the last rebuild. Every sync worker run calls this, including the
     * one queued on each cold start, and a rebuild holds the whole Jellyfin library in memory twice.
     */
    suspend fun syncUnifiedLibrarySongsFromJellyfinIfChanged() = withContext(Dispatchers.IO) {
        songCacheMutex.withLock {
            val currentState = unifiedJellyfinLibraryState(
                songCacheRevision = songCacheRevision,
                groupByAlbumArtist = userPreferencesRepository.groupByAlbumArtistFlow.first(),
                artistSettings = CloudArtistParsingSettings.read(userPreferencesRepository).stateValue(),
                appBuild = APP_BUILD,
                unifiedSongCount = musicDao.getJellyfinSongCount()
            )
            if (prefs.getString(KEY_UNIFIED_LIBRARY_STATE, null) == currentState) {
                Timber.d("$TAG: Cached songs unchanged since the last unified library rebuild")
                return@withLock
            }
            rebuildAndSaveState()
        }
    }

    private suspend fun rebuildAndSaveState() {
        if (!isLoggedIn) return
        // Under the lock no cache write is under way, so this revision describes the rows read.
        val revision = songCacheRevision
        val groupByAlbumArtist = userPreferencesRepository.groupByAlbumArtistFlow.first()
        val artistSettings = CloudArtistParsingSettings.read(userPreferencesRepository)
        rebuildUnifiedLibrary(groupByAlbumArtist, artistSettings)
        val state = unifiedJellyfinLibraryState(
            songCacheRevision = revision,
            groupByAlbumArtist = groupByAlbumArtist,
            artistSettings = artistSettings.stateValue(),
            appBuild = APP_BUILD,
            unifiedSongCount = musicDao.getJellyfinSongCount()
        )
        prefs.edit().putString(KEY_UNIFIED_LIBRARY_STATE, state).apply()
    }

    private suspend fun rebuildUnifiedLibrary(
        groupByAlbumArtist: Boolean,
        artistSettings: CloudArtistParsingSettings
    ) {
        val jellyfinSongs = dao.getDistinctJellyfinSongs(LIBRARY_PLAYLIST_ID)
        val songs = ArrayList<SongEntity>(jellyfinSongs.size)
        val artists = LinkedHashMap<Long, ArtistEntity>()
        val albums = LinkedHashMap<Long, AlbumEntity>()
        val crossRefs = mutableListOf<SongArtistCrossRef>()
        val artistCredits = artistCreditsStore.read()

        jellyfinSongs.forEach { jellyfinSong ->
            val songId = toUnifiedSongId(jellyfinSong.jellyfinId)
            val songArtists = resolveCloudSongArtists(
                artist = jellyfinSong.artist,
                albumArtist = jellyfinSong.albumArtist,
                title = jellyfinSong.title,
                credit = artistCredits[jellyfinSong.jellyfinId],
                settings = artistSettings
            )
            val artistNames = songArtists.artistNames
            val primaryArtistName = artistNames.first()
            val primaryArtistId = ArtistIds.forName(primaryArtistName)

            val albumArtistCredit = jellyfinSong.albumArtist?.trim()?.takeIf { it.isNotBlank() }
            // The Artists tab groups under the credit's first artist; albums keep the full credit.
            val effectiveAlbumArtistName = songArtists.albumArtistName ?: primaryArtistName
            val albumArtistId = ArtistIds.forName(effectiveAlbumArtistName)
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
                val artistId = ArtistIds.forName(artistName)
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

            val albumId = toUnifiedAlbumId(jellyfinSong.albumId, jellyfinSong.album)
            val albumName = jellyfinSong.album.ifBlank { "Unknown Album" }
            albums.putIfAbsent(
                albumId,
                AlbumEntity(
                    id = albumId,
                    title = albumName,
                    artistName = albumDisplayArtistName,
                    artistId = albumDisplayArtistId,
                    songCount = 0,
                    dateAdded = jellyfinSong.dateAdded,
                    year = jellyfinSong.year,
                    albumArtUriString = "jellyfin_cover://${jellyfinSong.jellyfinId}",
                    albumArtist = jellyfinSong.albumArtist?.takeIf { it.isNotBlank() }
                )
            )

            songs.add(
                SongEntity(
                    id = songId,
                    title = jellyfinSong.title,
                    artistName = jellyfinSong.artist.ifBlank { primaryArtistName },
                    artistId = primaryArtistId,
                    albumArtist = jellyfinSong.albumArtist?.takeIf { it.isNotBlank() },
                    albumArtistId = albumArtistId,
                    albumName = albumName,
                    albumId = albumId,
                    contentUriString = "jellyfin://${jellyfinSong.jellyfinId}",
                    albumArtUriString = "jellyfin_cover://${jellyfinSong.jellyfinId}",
                    duration = jellyfinSong.duration,
                    genre = jellyfinSong.genre ?: JELLYFIN_GENRE,
                    filePath = jellyfinSong.path,
                    parentDirectoryPath = JELLYFIN_PARENT_DIRECTORY,
                    lyrics = null,
                    trackNumber = jellyfinSong.trackNumber,
                    discNumber = CloudMusicUtils.normalizeDiscNumber(jellyfinSong.discNumber),
                    year = jellyfinSong.year,
                    dateAdded = jellyfinSong.dateAdded.takeIf { it > 0 }
                        ?: System.currentTimeMillis(),
                    mimeType = jellyfinSong.mimeType,
                    bitrate = jellyfinSong.bitRate?.let { it * 1000 },
                    sampleRate = null,
                    sourceType = SourceType.JELLYFIN
                )
            )
        }

        val albumCounts = songs.groupingBy { it.albumId }.eachCount()
        musicDao.writeCloudLibrary(
            library = CloudLibrary(
                songs = songs,
                albums = albums.values.map { album -> album.copy(songCount = albumCounts[album.id] ?: 0) },
                artists = artists,
                crossRefs = crossRefs
            ),
            storedSongs = musicDao.getAllJellyfinSongs(),
            favoriteSongIds = favoritesDao.getFavoriteSongIdsOnce().toHashSet(),
            deletionsAllowed = true
        )
    }

    /**
     * Songs whose 32-bit [hashedSongId] another song has. They get an id from a range of their
     * own, and keep it for good, since likes, lyrics and playlist entries refer to it.
     */
    @Volatile
    private var separateSongIds: Set<String> = prefs.getStringSet(KEY_SEPARATE_SONG_IDS, null)?.toSet().orEmpty()

    private fun toUnifiedSongId(jellyfinId: String): Long =
        if (jellyfinId in separateSongIds) separateJellyfinSongId(jellyfinId) else hashedSongId(jellyfinId)

    private fun hashedSongId(jellyfinId: String): Long =
        -(JELLYFIN_SONG_ID_OFFSET + jellyfinId.hashCode().toLong().absoluteValue)

    /**
     * Updates [separateSongIds] for the cached songs, of which [previousIds] were there before the
     * last write. Call with [songCacheMutex] held.
     */
    private suspend fun separateCollidingSongIds(previousIds: List<String>) {
        val songsByHashedId = HashMap<Long, String>()
        val collisions = HashMap<Long, MutableSet<String>>()
        dao.getAllDistinctJellyfinIds().forEach { jellyfinId ->
            if (jellyfinId in separateSongIds) return@forEach
            val hashedId = hashedSongId(jellyfinId)
            songsByHashedId.put(hashedId, jellyfinId)?.let { other ->
                collisions.getOrPut(hashedId) { mutableSetOf() } += setOf(other, jellyfinId)
            }
        }
        if (collisions.isEmpty()) return

        val separated = collisions.flatMap { (hashedId, jellyfinIds) ->
            // The song the library already has under this id keeps it, or else the one that came
            // first: an app playlist may refer to it before it is in the library.
            val inLibrary = musicDao.getJellyfinContentUriBySongId(hashedId)?.removePrefix("jellyfin://")
            jellyfinIds - (inLibrary?.takeIf { it in jellyfinIds }
                ?: previousIds.firstOrNull { it in jellyfinIds }
                ?: jellyfinIds.min())
        }
        Timber.w("$TAG: ${separated.size} songs share another song's id and get their own")
        separateSongIds = separateSongIds + separated
        prefs.edit().putStringSet(KEY_SEPARATE_SONG_IDS, separateSongIds).commit()
    }

    private fun toUnifiedAlbumId(albumId: String?, albumName: String): Long {
        val normalized = if (!albumId.isNullOrBlank()) {
            albumId.hashCode().toLong().absoluteValue
        } else {
            albumName.lowercase().hashCode().toLong().absoluteValue
        }
        return -(JELLYFIN_ALBUM_ID_OFFSET + normalized)
    }

    private suspend fun updateAppPlaylistForJellyfinPlaylist(
        jellyfinPlaylistId: String,
        playlistName: String,
        songs: List<JellyfinSongEntity>
    ) {
        val appPlaylistId = "$JELLYFIN_PLAYLIST_PREFIX$jellyfinPlaylistId"
        val songIds = songs.map { toUnifiedSongId(it.jellyfinId).toString() }

        val existing = playlistPreferencesRepository.editPlaylist(appPlaylistId) { stored ->
            stored.copy(name = playlistName, songIds = songIds, source = "JELLYFIN")
        }
        if (existing == null) {
            playlistPreferencesRepository.createPlaylist(
                name = playlistName,
                songIds = songIds,
                customId = appPlaylistId,
                source = "JELLYFIN"
            )
        }
    }

    private suspend fun deleteAppPlaylistForJellyfinPlaylist(jellyfinPlaylistId: String) {
        val appPlaylistId = "$JELLYFIN_PLAYLIST_PREFIX$jellyfinPlaylistId"
        playlistPreferencesRepository.deletePlaylist(appPlaylistId)
    }

    private fun JellyfinSong.toDisplaySong(): Song {
        return Song(
            id = "jellyfin_search_$id",
            title = title,
            artist = artist,
            artistId = -1L,
            album = album,
            albumId = -1L,
            path = path,
            contentUriString = "jellyfin://$id",
            albumArtUriString = "jellyfin_cover://$id",
            duration = duration,
            genre = genre,
            mimeType = resolvedMimeType,
            bitrate = bitRate?.let { it * 1000 },
            sampleRate = null,
            year = year,
            trackNumber = trackNumber,
            discNumber = CloudMusicUtils.normalizeDiscNumber(discNumber),
            dateAdded = 0,
            isFavorite = false
        )
    }
}

internal const val JELLYFIN_SYNC_THRESHOLD_MS = 24 * 60 * 60 * 1000L

/** A new build may map cached songs into the unified library differently, so it rebuilds once. */
private val APP_BUILD = "${BuildConfig.VERSION_CODE}-${BuildConfig.VERSION_NAME}"

/**
 * What a unified-library rebuild depends on: the cached songs (through their write count), the
 * album-artist grouping, the artist parsing settings, the app build, and how many Jellyfin songs
 * the unified library holds, since other code can remove them. Equal states mean a rebuild would
 * change nothing.
 */
internal fun unifiedJellyfinLibraryState(
    songCacheRevision: Long,
    groupByAlbumArtist: Boolean,
    artistSettings: String,
    appBuild: String,
    unifiedSongCount: Int
): String = "$songCacheRevision|$groupByAlbumArtist|$artistSettings|$appBuild|$unifiedSongCount"

/**
 * Whether opening the Jellyfin dashboard should sync again. A full sync of a large library
 * can take most of an hour and holds the whole library in memory, so it runs at most daily
 * on its own; the dashboard's sync button still forces one.
 */
internal fun isJellyfinFullSyncDue(lastFullSyncMs: Long, nowMs: Long): Boolean =
    nowMs - lastFullSyncMs > JELLYFIN_SYNC_THRESHOLD_MS

/**
 * Unified id of a song whose usual id is taken: 40 bits of SHA-256 in a range below every other
 * cloud id of the old formulas and far above the Navidrome ones.
 */
internal fun separateJellyfinSongId(jellyfinId: String): Long {
    val hash = MessageDigest.getInstance("SHA-256").digest(jellyfinId.toByteArray(Charsets.UTF_8))
        .take(5)
        .fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 0xFF) }
    return -(16_000_000_000_000L + hash)
}

/**
 * What to save when [selectedIds] of the server's [libraries] are chosen: empty, meaning "all",
 * when that is every music library, so one added to the server later is synced too.
 */
internal fun savedJellyfinLibrarySelection(libraries: List<JellyfinLibrary>, selectedIds: Set<String>): Set<String> {
    val musicIds = libraries.filter { it.isMusic }.map { it.id }
    val chosen = selectedIds.filterTo(HashSet()) { it.isNotBlank() }
    return if (musicIds.isNotEmpty() && chosen.containsAll(musicIds)) emptySet() else chosen
}

internal fun selectedJellyfinLibraryIds(
    availableLibraries: List<JellyfinLibrary>,
    savedLibraryIds: Set<String>
): Set<String> {
    val availableIds = availableLibraries.map { it.id }.filter { it.isNotBlank() }.toSet()
    if (availableIds.isEmpty()) return emptySet()

    val validSavedIds = savedLibraryIds.intersect(availableIds)
    return validSavedIds.ifEmpty { availableIds }
}
