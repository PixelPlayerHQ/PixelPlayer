package com.lostf1sh.pixelplayeross.data.navidrome

import android.content.Context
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
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeMusicFolder
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeScrobbleQueue
import com.lostf1sh.pixelplayeross.data.navidrome.playback.SubsonicStreamParams
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromeAppPlaylistIds
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeCatalogProgress
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeEmptyCatalogException
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeLibrarySync
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromePlaylistParseException
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromePlaylistSync
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromePlaylistSyncException
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSongCacheLock
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncProgress
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncStateStore
import com.lostf1sh.pixelplayeross.data.navidrome.sync.unifiedNavidromeLibraryState
import com.lostf1sh.pixelplayeross.data.network.navidrome.HttpStatusException
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeResponseParser
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicException
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.stream.BulkSyncResult
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistCredit
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistParsingSettings
import com.lostf1sh.pixelplayeross.data.stream.CloudMusicUtils
import com.lostf1sh.pixelplayeross.data.stream.resolveCloudSongArtists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException

/**
 * One Navidrome / Subsonic account: its API client, sync, favourite sync and its part of the
 * unified library. [NavidromeAccounts] creates one per saved account.
 *
 * Everything this repository writes is scoped to [accountId]: its cached rows
 * ([NavidromeSongEntity.accountId]), its unified songs (`navidrome://<accountId>/…`), its sync state
 * (under [accountKey]), its app playlists and its favourite sync state.
 */
class NavidromeRepository internal constructor(
    account: NavidromeAccountRecord,
    private val accountStore: NavidromeAccountStore,
    /** This account's API client. */
    val api: NavidromeApiService,
    private val dao: NavidromeDao,
    private val musicDao: MusicDao,
    favoritesDao: FavoritesDao,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playlistWriteBack: NavidromePlaylistWriteBack,
    private val context: Context,
    private val syncStateStore: NavidromeSyncStateStore,
    /** Waits for the one-time migration of the single-server data, before touching the database. */
    private val awaitDataReady: suspend () -> Unit = {},
    private val scrobbleQueue: NavidromeScrobbleQueue? = null
) {
    companion object {
        const val SYNC_THRESHOLD_MS = 24 * 60 * 60 * 1000L
        private const val TAG = "NavidromeRepo"
        private const val NAVIDROME_PARENT_DIRECTORY = "/Cloud/Navidrome"
        const val LIBRARY_PLAYLIST_ID = "__library__"
    }

    val accountId: String = account.id
    val accountKey: NavidromeAccountKey = account.key

    /** Whether this account keeps the ids of the single-server version (see [NavidromeAccountRecord.legacyIds]). */
    val legacyIds: Boolean = account.legacyIds

    /** `navidrome://<accountId>/`, the start of this account's song URIs. */
    private val uriPrefix: String = NavidromeSongUri.accountPrefix(accountId)
    private val serverKey: String = accountKey.value

    private val _record = MutableStateFlow(account)

    /** The saved account as last read from the store. */
    val recordFlow: StateFlow<NavidromeAccountRecord> = _record.asStateFlow()

    @Volatile
    private var removed = false

    private val _isLoggedInFlow = MutableStateFlow(account.enabled)

    /** Whether the account is saved and switched on; a switched-off account neither syncs nor plays. */
    val isLoggedInFlow: StateFlow<Boolean> = _isLoggedInFlow.asStateFlow()

    private val _account = MutableStateFlow<NavidromeAccountSummary?>(account.toSummary())

    /** The account with its server type and capabilities; null once it was removed. */
    val accountFlow: StateFlow<NavidromeAccountSummary?> = _account.asStateFlow()

    /** One library/playlist sync at a time, whichever job or screen started it. */
    private val syncMutex = Mutex()
    private val songCacheLock = NavidromeSongCacheLock(syncStateStore) { if (removed) null else serverKey }
    private val librarySync = NavidromeLibrarySync(accountId, api, dao, syncStateStore, songCacheLock)
    private val playlistSync = NavidromePlaylistSync(accountId, api, dao, syncStateStore, songCacheLock, playlistWriteBack)

    private val _lastSyncError = MutableStateFlow(syncStateStore.read(serverKey).lastError)

    /** The last failed sync's message; null after a successful sync. */
    val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

    private val legacyIdMutex = Mutex()

    @Volatile
    private var legacySongIdCache: Map<String, Long>? = null

    init {
        api.setCredentials(account.credentials, account.authMethod, account.capabilities)
        api.onAuthMethodChanged = { method ->
            if (!removed) accountStore.update(accountId) { it.copy(authMethod = method) }?.let(::onRecordChanged)
        }
        api.onCapabilitiesChanged = { capabilities ->
            if (!removed) accountStore.update(accountId) { it.copy(capabilities = capabilities) }?.let(::onRecordChanged)
        }
    }

    /** Called with the saved account whenever it changes (name, auth method, capabilities, on/off). */
    internal fun onRecordChanged(record: NavidromeAccountRecord) {
        if (removed || record.id != accountId) return
        val previous = _record.value
        if (record.credentials != previous.credentials ||
            record.authMethod != previous.authMethod ||
            record.capabilities != previous.capabilities
        ) {
            api.setCredentials(record.credentials, record.authMethod, record.capabilities)
        }
        _record.value = record
        _account.value = record.toSummary()
        _isLoggedInFlow.value = record.enabled
    }

    /** After a sign-in to this account (new, or new credentials for it). */
    internal fun onSignedIn(record: NavidromeAccountRecord) {
        onRecordChanged(record)
        favoriteSync.onAccountChanged()
        playlistWriteBack.onAccountSignedIn(accountId)
    }

    /** Whether the account is saved and switched on. */
    val isLoggedIn: Boolean
        get() = !removed && _isLoggedInFlow.value

    /** Two-way sync of Liked songs with this account's server stars. */
    val favoriteSync = NavidromeFavoriteSync(
        api = api,
        accountId = accountId,
        musicDao = musicDao,
        favoritesDao = favoritesDao,
        prefs = accountStore.prefs,
        currentAccountKey = { if (removed) null else serverKey },
        isLoggedIn = { isLoggedIn }
    )

    /** Pushes queued like/unlike changes, then pulls the server's stars. A no-op until the user chose how to link. */
    suspend fun syncFavorites(): Result<Unit> {
        if (!isLoggedIn) return Result.success(Unit)
        awaitDataReady()
        return favoriteSync.sync()
    }

    /** Counts for the favourite first-link dialog, after the single-server URI migration has landed. */
    suspend fun previewFavoriteLink(): Result<NavidromeFavoriteLinkPreview?> {
        if (!isLoggedIn) return Result.success(null)
        awaitDataReady()
        return favoriteSync.previewFirstLink()
    }

    val serverUrl: String
        get() = _record.value.credentials.normalizedServerUrl

    val username: String
        get() = _record.value.credentials.username

    val displayName: String
        get() = _record.value.toSummary().displayName

    val selectedMusicFolderIdsFlow: Flow<Set<String>> =
        recordFlow.map { it.musicFolderIds }.distinctUntilChanged()

    val lastFullSyncTime: Long
        get() = _record.value.lastFullSyncTime

    private fun setLastFullSyncTime(timeMs: Long) {
        accountStore.update(accountId) { it.copy(lastFullSyncTime = timeMs) }?.let(::onRecordChanged)
    }

    /** Reads the server's capabilities if they aren't known yet (e.g. after an app update). */
    suspend fun loadServerCapabilitiesIfMissing() {
        if (!isLoggedIn || api.cachedCapabilities != null) return
        api.serverCapabilities().onFailure { Timber.w(it, "$TAG: Could not read server capabilities") }
    }

    /** The unified id of each of this account's server songs [navidromeIds]. */
    suspend fun unifiedSongIds(navidromeIds: Collection<String>): Map<String, Long> {
        val legacy = legacySongIds()
        return navidromeIds.associateWith { legacy[it] ?: NavidromeUnifiedIds.songId(accountId, it) }
    }

    /** The unified library id of this account's server song [navidromeId]. */
    suspend fun unifiedSongIdFor(navidromeId: String): Long =
        legacySongIds()[navidromeId] ?: NavidromeUnifiedIds.songId(accountId, navidromeId)

    private fun unifiedAlbumId(albumId: String?, albumName: String): Long =
        if (legacyIds) {
            NavidromeUnifiedIds.legacyAlbumId(albumId, albumName)
        } else {
            NavidromeUnifiedIds.albumId(accountId, albumId, albumName)
        }

    /** The ids this account's songs had before several accounts were possible; empty for new accounts. */
    private suspend fun legacySongIds(): Map<String, Long> {
        if (!legacyIds) return emptyMap()
        legacySongIdCache?.let { return it }
        return legacyIdMutex.withLock {
            legacySongIdCache ?: run {
                awaitDataReady()
                dao.getLegacySongIds(accountId).associate { it.navidromeId to it.unifiedId }
                    .also { legacySongIdCache = it }
            }
        }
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

    fun setSelectedMusicFolderIds(folderIds: Set<String>) {
        val ids = folderIds.filter { it.isNotBlank() }.toSet()
        accountStore.update(accountId) { it.copy(musicFolderIds = ids) }?.let(::onRecordChanged)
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
            if (!isLoggedIn) return@withLock Result.failure(IllegalStateException("Not logged in"))
            awaitDataReady()
            val progress: (NavidromeSyncProgress) -> Unit = onProgress ?: { _ -> }

            val libraryResult = runCatchingSync { runLibrarySync(force, progress) }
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
                }.also { if (!removed) applyAppPlaylistChanges(it) }
            }
            playlistResult.onFailure { Timber.w(it, "$TAG: Playlist sync failed") }

            if (removed) return@withLock Result.failure(CancellationException("Account removed"))

            progress(NavidromeSyncProgress(0.95f, context.getString(R.string.dash_status_updating_local)))
            val rebuildResult = runCatchingSync { rebuildUnifiedLibraryIfChanged() }
            rebuildResult.onFailure { Timber.e(it, "$TAG: Unified library update failed") }
            // Stars map through the unified ids, so they follow a successful rebuild. A favourite
            // sync failure is retried on the next sync and doesn't fail the library sync.
            if (rebuildResult.isSuccess && !removed) {
                syncFavorites().onFailure { Timber.w(it, "$TAG: Favourite sync failed") }
            }

            if (removed) return@withLock Result.failure(CancellationException("Account removed"))

            val playlists = playlistResult.getOrNull()
            val error = libraryResult.exceptionOrNull()
                ?: playlistResult.exceptionOrNull()
                ?: rebuildResult.exceptionOrNull()
                ?: playlists?.failures?.values?.firstOrNull()
                    ?.let { NavidromePlaylistSyncException(playlists.failures.size, it) }
            recordSyncResult(error)
            if (error != null || playlists == null) {
                return@withLock Result.failure(error ?: IllegalStateException("Playlist sync failed"))
            }

            setLastFullSyncTime(System.currentTimeMillis())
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
            if (!isLoggedIn) return@withLock Result.failure(IllegalStateException("Not logged in"))
            awaitDataReady()
            val result = runCatchingSync {
                val songCount = if (playlistId == LIBRARY_PLAYLIST_ID) {
                    runLibrarySync(force = true, progress = {}).songCount
                } else if (playlistWriteBack.hasPendingChanges(accountId, playlistId)) {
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
        val savedFolderIds = _record.value.musicFolderIds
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

    private fun recordSyncResult(error: Throwable?) {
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

    /** This account's playlists, or its library as a playlist when it has none. */
    fun getPlaylists(): Flow<List<NavidromePlaylistEntity>> = flow {
        awaitDataReady()
        emitAll(
            dao.getAllPlaylists(accountId)
                .combine(dao.getLibrarySongCount(accountId)) { playlists, librarySongCount ->
                    navidromePlaylistsWithLibraryFallback(
                        accountId = accountId,
                        playlists = playlists,
                        librarySongCount = librarySongCount,
                        libraryName = context.getString(R.string.dash_library_playlist_title)
                    )
                }
        )
    }

    /** Songs in one of this account's playlists. */
    fun getPlaylistSongs(playlistId: String): Flow<List<Song>> = flow {
        awaitDataReady()
        emitAll(
            dao.getSongsByPlaylist(accountId, playlistId).map { entities ->
                entities.map { it.toSong() }
            }
        )
    }

    /** This account's cached copy of server song [navidromeId], if any. */
    suspend fun cachedSong(navidromeId: String): NavidromeSongEntity? {
        awaitDataReady()
        return dao.getSongByNavidromeId(accountId, navidromeId)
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
     * last rebuild. Every local library scan calls this; a rebuild rewrites every Navidrome row of
     * this account and reloads the app's song lists.
     */
    suspend fun syncUnifiedLibrarySongsFromNavidromeIfChanged() = withContext(Dispatchers.IO) {
        rebuildUnifiedLibraryIfChanged()
    }

    /** Rebuilds this account's part of the unified library from the cached songs. */
    suspend fun syncUnifiedLibrarySongsFromNavidrome() = withContext(Dispatchers.IO) {
        if (!isLoggedIn) return@withContext
        awaitDataReady()
        songCacheLock.mutex.withLock {
            if (!isLoggedIn) return@withLock
            rebuildAndSaveState(
                userPreferencesRepository.groupByAlbumArtistFlow.first(),
                CloudArtistParsingSettings.read(userPreferencesRepository)
            )
        }
    }

    private suspend fun rebuildUnifiedLibraryIfChanged() {
        // A switched-off account keeps its songs out of the library (see [hideFromLibrary]).
        if (!isLoggedIn) return
        awaitDataReady()
        songCacheLock.mutex.withLock {
            if (!isLoggedIn) return@withLock
            val groupByAlbumArtist = userPreferencesRepository.groupByAlbumArtistFlow.first()
            val artistSettings = CloudArtistParsingSettings.read(userPreferencesRepository)
            val state = syncStateStore.read(serverKey)
            val current = unifiedNavidromeLibraryState(
                songCacheRevision = state.songCacheRevision,
                groupByAlbumArtist = groupByAlbumArtist,
                artistSettings = artistSettings.stateValue(),
                unifiedSongCount = musicDao.getNavidromeSongCountWithUriPrefix(uriPrefix)
            )
            if (state.unifiedLibraryState == current) return@withLock
            rebuildAndSaveState(groupByAlbumArtist, artistSettings)
        }
    }

    /** Runs under [songCacheLock], so the revision read here describes the rows the rebuild reads. */
    private suspend fun rebuildAndSaveState(
        groupByAlbumArtist: Boolean,
        artistSettings: CloudArtistParsingSettings
    ) {
        val state = syncStateStore.read(serverKey)
        rebuildUnifiedLibrary(
            groupByAlbumArtist = groupByAlbumArtist,
            artistSettings = artistSettings,
            // Songs missing from the cache only leave the unified library (with their favourites,
            // lyrics and playlist entries) when the cached library is the server's complete catalog.
            deletionsAllowed = state.catalogComplete,
            albumCoverArt = syncStateStore.readAlbumCoverArt(serverKey),
            artistCredits = syncStateStore.readArtistCredits(serverKey)
        )
        val rebuiltState = unifiedNavidromeLibraryState(
            songCacheRevision = state.songCacheRevision,
            groupByAlbumArtist = groupByAlbumArtist,
            artistSettings = artistSettings.stateValue(),
            unifiedSongCount = musicDao.getNavidromeSongCountWithUriPrefix(uriPrefix)
        )
        syncStateStore.update(serverKey) { it.copy(unifiedLibraryState = rebuiltState) }
    }

    private suspend fun rebuildUnifiedLibrary(
        groupByAlbumArtist: Boolean,
        artistSettings: CloudArtistParsingSettings,
        deletionsAllowed: Boolean,
        albumCoverArt: Map<String, String>,
        artistCredits: Map<String, CloudArtistCredit>
    ) {
        val navidromeSongs = dao.getDistinctNavidromeSongs(accountId, LIBRARY_PLAYLIST_ID)
        val existingUnifiedIds = musicDao.getNavidromeSongIdsWithUriPrefix(uriPrefix)

        if (navidromeSongs.isEmpty()) {
            if (existingUnifiedIds.isNotEmpty() && deletionsAllowed) {
                musicDao.deleteSongsAndRelatedData(existingUnifiedIds)
            }
            return
        }
        val legacySongIds = legacySongIds()

        val songs = ArrayList<SongEntity>(navidromeSongs.size)
        val artists = LinkedHashMap<Long, ArtistEntity>()
        val albums = LinkedHashMap<Long, AlbumEntity>()
        val crossRefs = mutableListOf<SongArtistCrossRef>()

        navidromeSongs.forEach { navidromeSong ->
            val songId = legacySongIds[navidromeSong.navidromeId]
                ?: NavidromeUnifiedIds.songId(accountId, navidromeSong.navidromeId)
            val songArtists = resolveCloudSongArtists(
                artist = navidromeSong.artist,
                albumArtist = navidromeSong.albumArtist,
                title = navidromeSong.title,
                credit = artistCredits[navidromeSong.navidromeId],
                settings = artistSettings
            )
            val artistNames = songArtists.artistNames
            val primaryArtistName = artistNames.first()
            val primaryArtistId = NavidromeUnifiedIds.artistId(primaryArtistName)

            val albumArtistCredit = navidromeSong.albumArtist?.trim()?.takeIf { it.isNotBlank() }
            // The Artists tab groups under the credit's first artist; albums keep the full credit.
            val effectiveAlbumArtistName = songArtists.albumArtistName ?: primaryArtistName
            val albumArtistId = NavidromeUnifiedIds.artistId(effectiveAlbumArtistName)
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
                val artistId = NavidromeUnifiedIds.artistId(artistName)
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

            val albumId = unifiedAlbumId(navidromeSong.albumId, navidromeSong.album)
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
                        ?.let { NavidromeCoverUri.build(accountId, it) },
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
                    contentUriString = NavidromeSongUri.build(accountId, navidromeSong.navidromeId),
                    albumArtUriString = navidromeSong.coverArtId?.takeIf { it.isNotBlank() }
                        ?.let { NavidromeCoverUri.build(accountId, it) },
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

    private fun appPlaylistIdFor(navidromePlaylistId: String): String =
        NavidromeAppPlaylistIds.forServerPlaylist(accountId, legacyIds, navidromePlaylistId)

    private suspend fun updateAppPlaylistForNavidromePlaylist(
        navidromePlaylistId: String,
        playlistName: String,
        navidromeEntities: List<NavidromeSongEntity>
    ) {
        try {
            val idsBySong = unifiedSongIds(navidromeEntities.mapTo(LinkedHashSet()) { it.navidromeId })
            val unifiedSongIds = navidromeEntities.mapNotNull { entity -> idsBySong[entity.navidromeId]?.toString() }

            val appPlaylistId = appPlaylistIdFor(navidromePlaylistId)
            val existingPlaylist = withContext(Dispatchers.IO) {
                playlistPreferencesRepository.userPlaylistsFlow.map { playlists ->
                    playlists.find { it.id == appPlaylistId }
                }.first()
            }

            if (existingPlaylist != null) {
                playlistPreferencesRepository.updatePlaylist(
                    existingPlaylist.copy(
                        name = playlistName,
                        songIds = unifiedSongIds,
                        lastModified = System.currentTimeMillis(),
                        source = NavidromePlaylistWriteBack.PLAYLIST_SOURCE
                    )
                )
                Timber.d("$TAG: Updated app playlist for Navidrome playlist $navidromePlaylistId")
            } else {
                playlistPreferencesRepository.createPlaylist(
                    name = playlistName,
                    songIds = unifiedSongIds,
                    customId = appPlaylistId,
                    source = NavidromePlaylistWriteBack.PLAYLIST_SOURCE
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
            playlistPreferencesRepository.deletePlaylist(appPlaylistIdFor(navidromePlaylistId))
            Timber.d("$TAG: Deleted app playlist for Navidrome playlist $navidromePlaylistId")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.w(e, "$TAG: Failed to delete app playlist for Navidrome playlist $navidromePlaylistId")
        }
    }

    /** Deletes the playlist here and on the server; read-only playlists stay. */
    suspend fun deletePlaylist(playlistId: String) {
        if (playlistId == LIBRARY_PLAYLIST_ID || removed) return
        if (!playlistWriteBack.enqueueDelete(accountId, playlistId)) return

        songCacheLock.write(serverKey) {
            dao.applyPlaylistSync(accountId, emptyList(), listOf(playlistId), emptyMap())
        }
        syncStateStore.update(serverKey) { it.copy(playlistFingerprints = it.playlistFingerprints - playlistId) }
        deleteAppPlaylistForNavidromePlaylist(playlistId)
        rebuildUnifiedLibraryIfChanged()
    }

    /**
     * Takes this account's songs out of the library while it is switched off, keeping their likes
     * and lyrics; switching it on again rebuilds them under the same ids.
     */
    suspend fun hideFromLibrary() = withContext(Dispatchers.IO) {
        awaitDataReady()
        songCacheLock.mutex.withLock {
            musicDao.hideSongsKeepingUserData(musicDao.getNavidromeSongIdsWithUriPrefix(uriPrefix))
        }
    }

    /**
     * Removes everything of this account: its songs (with their likes and lyrics), cached rows,
     * remembered ids, app playlists, queued playlist edits, sync state, cached covers and queued
     * scrobbles. Other accounts keep theirs.
     */
    suspend fun removeAccountData() = withContext(Dispatchers.IO) {
        removed = true
        _isLoggedInFlow.value = false
        _account.value = null
        favoriteSync.onAccountChanged()
        awaitDataReady()
        syncMutex.withLock {
            playlistWriteBack.onAccountRemoved(accountId)
            dao.getAllPlaylistsList(accountId).forEach { playlist -> deleteAppPlaylistForNavidromePlaylist(playlist.id) }
            songCacheLock.mutex.withLock {
                musicDao.clearNavidromeSongsWithUriPrefix(uriPrefix)
                dao.clearAccount(accountId)
            }
            syncStateStore.clear(serverKey)
            RemoteArtworkCache.clearNavidromeAccountCache(context.cacheDir, accountId)
            scrobbleQueue?.clear(serverKey)
            api.clearCredentials()
            legacySongIdCache = null
        }
    }
}

internal fun navidromePlaylistsWithLibraryFallback(
    accountId: String,
    playlists: List<NavidromePlaylistEntity>,
    librarySongCount: Int,
    libraryName: String,
    nowMs: Long = System.currentTimeMillis()
): List<NavidromePlaylistEntity> {
    if (playlists.isNotEmpty() || librarySongCount <= 0) return playlists

    return listOf(
        NavidromePlaylistEntity(
            accountId = accountId,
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
 * Convert a song of account [accountId] to a Song model.
 */
fun NavidromeSong.toSong(accountId: String): Song {
    return Song(
        id = "navidrome_$accountId:$id",
        title = title,
        artist = artist,
        artistId = -1L,
        album = album,
        albumId = -1L,
        path = path,
        contentUriString = NavidromeSongUri.build(accountId, id),
        albumArtUriString = coverArt?.let { NavidromeCoverUri.build(accountId, it) },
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
