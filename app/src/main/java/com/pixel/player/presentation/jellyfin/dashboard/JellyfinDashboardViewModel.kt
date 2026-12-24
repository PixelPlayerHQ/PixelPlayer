package com.pixel.player.presentation.jellyfin.dashboard

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pixel.player.R
import com.pixel.player.data.database.JellyfinPlaylistEntity
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.jellyfin.JellyfinSyncOutcome
import com.pixel.player.data.jellyfin.JellyfinSyncState
import com.pixel.player.data.jellyfin.model.JellyfinLibrary
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.worker.JellyfinSyncWorker
import com.pixel.player.presentation.jellyfin.jellyfinErrorText
import com.pixel.player.utils.UserText
import com.pixel.player.utils.userText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/** What a sync is doing or how it ended. */
@Immutable
data class JellyfinDashboardMessage(val text: UserText, val isError: Boolean = false)

/** The sync of one playlist, for its card. */
@Immutable
data class JellyfinPlaylistSyncStatus(val isSyncing: Boolean, val message: JellyfinDashboardMessage)

@HiltViewModel
class JellyfinDashboardViewModel @Inject constructor(
    private val repository: JellyfinRepository,
    private val playlistWriteBack: JellyfinPlaylistWriteBack,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val workManager: WorkManager
) : ViewModel() {

    /** Server ids of the playlists this account can't edit or delete. */
    val readOnlyPlaylistIds: StateFlow<Set<String>> = playlistWriteBack.readOnlyPlaylistIds
        .map { appIds -> appIds.mapTo(HashSet()) { it.removePrefix(JellyfinPlaylistWriteBack.APP_PLAYLIST_PREFIX) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** The account's playlists, null until they are read. */
    val playlists: StateFlow<ImmutableList<JellyfinPlaylistEntity>?> = repository.getPlaylists()
        .map { it.toImmutableList() }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** Whether a full sync runs, started here or not. */
    val isSyncing: StateFlow<Boolean> = repository.syncState
        .map { it.progress != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repository.syncState.value.progress != null)

    private val syncJobs = workManager.getWorkInfosForUniqueWorkFlow(JellyfinSyncWorker.WORK_NAME_ALL)
        .map { it.firstOrNull() }

    private val syncJob: StateFlow<WorkInfo?> = syncJobs.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun WorkInfo?.isWaitingToStart(): Boolean =
        this?.state == WorkInfo.State.ENQUEUED && runAttemptCount == 0

    /** Whether the account is known to have no playlists here and no sync looks for some, or is about to. */
    val hasNoPlaylists: StateFlow<Boolean> = combine(playlists, isSyncing, syncJobs) { playlists, isSyncing, job ->
        playlists?.isEmpty() == true && !isSyncing && job?.state != WorkInfo.State.RUNNING && !job.isWaitingToStart()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _syncMessage = MutableStateFlow<JellyfinDashboardMessage?>(null)
    val syncMessage: StateFlow<JellyfinDashboardMessage?> = _syncMessage.asStateFlow()

    private val _playlistSyncs = MutableStateFlow<ImmutableMap<String, JellyfinPlaylistSyncStatus>>(persistentMapOf())

    /** The single-playlist syncs started here, by server playlist id. */
    val playlistSyncs: StateFlow<ImmutableMap<String, JellyfinPlaylistSyncStatus>> = _playlistSyncs.asStateFlow()

    private val _openPlaylist = MutableSharedFlow<String>()

    /** App ids of playlists to show. */
    val openPlaylist: SharedFlow<String> = _openPlaylist.asSharedFlow()

    private val _libraries = MutableStateFlow<ImmutableList<JellyfinLibrary>>(persistentListOf())
    val libraries: StateFlow<ImmutableList<JellyfinLibrary>> = _libraries.asStateFlow()

    private val _librariesLoadFailed = MutableStateFlow(false)
    val librariesLoadFailed: StateFlow<Boolean> = _librariesLoadFailed.asStateFlow()

    val selectedLibraryIds: StateFlow<Set<String>> = repository.selectedLibraryIdsFlow
        .stateIn(viewModelScope, SharingStarted.Lazily, emptySet())

    val syncFavorites: StateFlow<Boolean> = repository.syncFavoritesFlow
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    val librarySelectionNeedsSync: StateFlow<Boolean> = repository.librarySelectionNeedsSyncFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val username: String? get() = repository.username
    val isLoggedIn: StateFlow<Boolean> = repository.isLoggedInFlow

    /** Whether the server refuses the saved sign-in, which signing in again repairs. */
    val sessionExpired: StateFlow<Boolean> = repository.sessionExpiredFlow

    /** How the last sync ended before this screen opened: old news, unless it failed. */
    private val outcomeBeforeOpening: JellyfinSyncOutcome? = repository.syncState.value.lastOutcome

    init {
        viewModelScope.launch { repository.syncState.collect { showSyncState(it) } }
        viewModelScope.launch {
            syncJob
                .map { it.isWaitingToStart() }
                .distinctUntilChanged()
                .collectLatest { waiting ->
                    if (waiting) {
                        // Online, a queued sync starts before this.
                        delay(WAITING_MESSAGE_DELAY_MS)
                        _syncMessage.value = waitingMessage
                    } else {
                        _syncMessage.compareAndSet(waitingMessage, null)
                    }
                }
        }
        viewModelScope.launch {
            // Signed in again: what failed before can load now.
            repository.sessionExpiredFlow.drop(1).filter { expired -> !expired }.collect { loadLibraries() }
        }
        loadLibraries()
        if (repository.isFullSyncDue) JellyfinSyncWorker.enqueue(workManager)
    }

    private fun showSyncState(state: JellyfinSyncState) {
        val outcome = state.lastOutcome
        when {
            state.progress != null -> _syncMessage.value = JellyfinDashboardMessage(state.progress.message)
            outcome != null -> {
                val message = outcome.toMessage()
                if (message.isError || outcome !== outcomeBeforeOpening) _syncMessage.value = message
                if (!message.isError && _librariesLoadFailed.value) loadLibraries()
            }
            else -> _syncMessage.value = null
        }
    }

    private fun JellyfinSyncOutcome.toMessage(): JellyfinDashboardMessage = result.fold(
        onSuccess = { summary ->
            val libraryError = summary.libraryError
            val playlistsError = summary.playlistsError
            when {
                libraryError != null -> JellyfinDashboardMessage(
                    userText(R.string.jellyfin_sync_library_failed, jellyfinErrorText(libraryError, signingIn = false)),
                    isError = true
                )
                playlistsError != null -> JellyfinDashboardMessage(
                    userText(R.string.jellyfin_sync_playlists_failed, jellyfinErrorText(playlistsError, signingIn = false)),
                    isError = true
                )
                summary.failedPlaylistCount > 0 -> JellyfinDashboardMessage(
                    userText(
                        R.string.jellyfin_sync_all_partly_done,
                        summary.playlistCount,
                        summary.syncedSongCount,
                        summary.failedPlaylistCount
                    ),
                    isError = true
                )
                else -> JellyfinDashboardMessage(
                    userText(R.string.jellyfin_sync_all_done, summary.playlistCount, summary.syncedSongCount)
                )
            }
        },
        onFailure = ::syncFailedMessage
    )

    private fun syncFailedMessage(error: Throwable) = JellyfinDashboardMessage(
        userText(R.string.jellyfin_sync_failed, jellyfinErrorText(error, signingIn = false)),
        isError = true
    )

    fun loadLibraries() {
        viewModelScope.launch {
            repository.getLibraries()
                .onSuccess { libraries ->
                    _libraries.value = libraries.toImmutableList()
                    _librariesLoadFailed.value = false
                    repository.normalizeLibrarySelection(libraries)
                }
                .onFailure {
                    _libraries.value = persistentListOf()
                    _librariesLoadFailed.value = true
                }
        }
    }

    fun setSelectedLibraryIds(libraryIds: Set<String>) {
        viewModelScope.launch { repository.setSelectedLibraryIds(libraryIds, _libraries.value) }
    }

    fun setSyncFavorites(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSyncFavoritesEnabled(enabled)
            if (enabled) {
                val synced = repository.syncFavorites().isSuccess
                _syncMessage.value = JellyfinDashboardMessage(
                    userText(
                        if (synced) {
                            R.string.dash_jellyfin_sync_favorites_synced
                        } else {
                            R.string.dash_jellyfin_sync_favorites_failed
                        }
                    ),
                    isError = !synced
                )
            }
        }
    }

    /** The sync button. */
    fun syncAllPlaylistsAndSongs() {
        // A job that waits to try again would swallow the tap; a running one already does the work.
        val policy = if (syncJob.value?.state == WorkInfo.State.ENQUEUED) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        JellyfinSyncWorker.enqueue(workManager, policy, expedited = true)
    }

    fun syncPlaylistSongs(playlistId: String) {
        viewModelScope.launch { syncPlaylist(playlistId) }
    }

    /** Syncs one playlist, or waits for the sync of it that already runs. */
    private suspend fun syncPlaylist(playlistId: String) {
        if (_playlistSyncs.value[playlistId]?.isSyncing == true) {
            _playlistSyncs.first { it[playlistId]?.isSyncing != true }
            return
        }
        val running = JellyfinDashboardMessage(userText(R.string.jellyfin_sync_songs_running))
        setPlaylistSync(playlistId, JellyfinPlaylistSyncStatus(isSyncing = true, message = running))
        val message = repository.syncPlaylistSongs(playlistId).fold(
            onSuccess = { count ->
                try {
                    repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()
                    // Changes that still wait to be sent keep the playlist from being read.
                    if (playlistWriteBack.hasPendingChanges(playlistId)) {
                        null
                    } else {
                        JellyfinDashboardMessage(userText(R.string.synced_songs_count, count))
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Timber.e(e, "Failed to sync unified library after playlist sync")
                    syncFailedMessage(e)
                }
            },
            onFailure = ::syncFailedMessage
        )
        setPlaylistSync(playlistId, message?.let { JellyfinPlaylistSyncStatus(isSyncing = false, message = it) })
    }

    private fun setPlaylistSync(playlistId: String, status: JellyfinPlaylistSyncStatus?) {
        _playlistSyncs.update { syncs ->
            (if (status == null) syncs - playlistId else syncs + (playlistId to status)).toImmutableMap()
        }
    }

    /** Opens the app's copy of a playlist, syncing it first when there is none yet. */
    fun openPlaylist(playlistId: String) {
        viewModelScope.launch {
            val appPlaylistId = JellyfinPlaylistWriteBack.appPlaylistId(playlistId)
            if (!hasAppPlaylist(appPlaylistId)) syncPlaylist(playlistId)
            if (hasAppPlaylist(appPlaylistId)) _openPlaylist.emit(appPlaylistId)
        }
    }

    private suspend fun hasAppPlaylist(appPlaylistId: String): Boolean =
        playlistPreferencesRepository.getPlaylistOnce(appPlaylistId) != null

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            repository.deletePlaylists(listOf(playlistId))
        }
    }

    fun logout() {
        viewModelScope.launch { repository.logout() }
    }

    private companion object {
        const val WAITING_MESSAGE_DELAY_MS = 1_000L
        val waitingMessage = JellyfinDashboardMessage(userText(R.string.jellyfin_sync_waiting))
    }
}
