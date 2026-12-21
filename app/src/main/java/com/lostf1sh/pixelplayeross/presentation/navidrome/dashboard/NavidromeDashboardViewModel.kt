package com.lostf1sh.pixelplayeross.presentation.navidrome.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountSummary
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeMusicFolder
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.worker.NavidromeSyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.map

@HiltViewModel
class NavidromeDashboardViewModel @Inject constructor(
    private val repository: NavidromeRepository,
    private val workManager: WorkManager,
    private val playlistWriteBack: NavidromePlaylistWriteBack,
    @ApplicationContext private val context: Context
) : ViewModel() {

    /** Server ids of the playlists this account can't edit or delete. */
    val readOnlyPlaylistIds: StateFlow<Set<String>> = playlistWriteBack.readOnlyPlaylistIds
        .map { appIds -> appIds.mapTo(HashSet()) { it.removePrefix(NavidromePlaylistWriteBack.APP_PLAYLIST_PREFIX) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val playlists: StateFlow<ImmutableList<NavidromePlaylistEntity>> = repository.getPlaylists()
        .map { it.toImmutableList() }
        .stateIn(viewModelScope, SharingStarted.Lazily, persistentListOf())

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncProgress = MutableStateFlow<Float?>(null)
    val syncProgress: StateFlow<Float?> = _syncProgress.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _selectedPlaylistSongs = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    val selectedPlaylistSongs: StateFlow<ImmutableList<Song>> = _selectedPlaylistSongs.asStateFlow()

    private val _selectedPlaylistName = MutableStateFlow<String?>(null)
    val selectedPlaylistName: StateFlow<String?> = _selectedPlaylistName.asStateFlow()

    private val _musicFolders = MutableStateFlow<ImmutableList<NavidromeMusicFolder>>(persistentListOf())
    val musicFolders: StateFlow<ImmutableList<NavidromeMusicFolder>> = _musicFolders.asStateFlow()

    private val _musicFoldersLoadFailed = MutableStateFlow(false)
    val musicFoldersLoadFailed: StateFlow<Boolean> = _musicFoldersLoadFailed.asStateFlow()

    val selectedMusicFolderIds: StateFlow<Set<String>> = repository.selectedMusicFolderIdsFlow
        .stateIn(viewModelScope, SharingStarted.Lazily, emptySet())

    private val _librarySelectionNeedsSync = MutableStateFlow(false)
    val librarySelectionNeedsSync: StateFlow<Boolean> = _librarySelectionNeedsSync.asStateFlow()

    private var selectedPlaylistJob: Job? = null

    /** Signed-in account with server type and capabilities, updated when they are re-read. */
    val account: StateFlow<NavidromeAccountSummary?> = repository.accountFlow
    val isLoggedIn: StateFlow<Boolean> = repository.isLoggedInFlow
    val lastSyncTime: Long get() = repository.lastFullSyncTime

    init {
        observeSyncWorker()
        loadMusicFolders()
        viewModelScope.launch { repository.loadServerCapabilitiesIfMissing() }
        val lastSync = repository.lastFullSyncTime
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastSync > NavidromeRepository.SYNC_THRESHOLD_MS) {
            // Automatic: skips the catalog pass when the server reports the library unchanged.
            NavidromeSyncWorker.enqueueAllSync(workManager)
        }
    }

    private fun observeSyncWorker() {
        viewModelScope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(WORK_NAME_SYNC_ALL).collect { workInfos ->
                val workInfo = workInfos.firstOrNull() ?: return@collect
                
                when (workInfo.state) {
                    WorkInfo.State.RUNNING -> {
                        _isSyncing.value = true
                        val progress = workInfo.progress.getFloat(NavidromeSyncWorker.PROGRESS_VALUE, 0f)
                        _syncProgress.value = if (progress > 0f) progress else null
                        _syncMessage.value = workInfo.progress.getString(NavidromeSyncWorker.PROGRESS_MESSAGE)
                    }
                    WorkInfo.State.SUCCEEDED -> {
                        _isSyncing.value = false
                        _syncProgress.value = null
                        _librarySelectionNeedsSync.value = false
                    }
                    WorkInfo.State.FAILED -> {
                        _isSyncing.value = false
                        _syncProgress.value = null
                        _syncMessage.value = workInfo.outputData.getString(NavidromeSyncWorker.ERROR_MESSAGE)
                            ?: repository.lastSyncError.value
                            ?: context.getString(R.string.navidrome_sync_error_generic)
                    }
                    else -> {
                        _isSyncing.value = false
                        _syncProgress.value = null
                        if (workInfo.state == WorkInfo.State.ENQUEUED && workInfo.runAttemptCount > 0) {
                            // A failed attempt waiting to retry: show why it failed.
                            _syncMessage.value = repository.lastSyncError.value
                        }
                    }
                }
            }
        }
    }

    /** The sync button: always reads the whole catalog, and starts right away when it can. */
    fun syncAllPlaylistsAndSongs() {
        NavidromeSyncWorker.enqueueAllSync(workManager, force = true, expedited = true)
    }

    fun loadMusicFolders() {
        viewModelScope.launch {
            repository.getMusicFolders()
                .onSuccess { folders ->
                    _musicFolders.value = folders.toImmutableList()
                    _musicFoldersLoadFailed.value = false
                }
                .onFailure {
                    _musicFolders.value = persistentListOf()
                    _musicFoldersLoadFailed.value = true
                }
        }
    }

    fun setSelectedMusicFolderIds(folderIds: Set<String>) {
        viewModelScope.launch {
            repository.setSelectedMusicFolderIds(folderIds)
            _librarySelectionNeedsSync.value = true
        }
    }

    fun syncPlaylistSongs(playlistId: String) {
        workManager.enqueueUniqueWork(
            "navidrome_sync_playlist_$playlistId",
            ExistingWorkPolicy.REPLACE,
            NavidromeSyncWorker.startPlaylistSync(playlistId)
        )
    }

    fun loadPlaylistSongs(playlistId: String, playlistName: String) {
        _selectedPlaylistName.value = playlistName
        selectedPlaylistJob?.cancel()
        selectedPlaylistJob = viewModelScope.launch {
            repository.getPlaylistSongs(playlistId).collect { songs ->
                _selectedPlaylistSongs.value = songs.toImmutableList()
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
        }
    }

    fun clearSyncMessage() {
        _syncMessage.value = null
    }

    fun logout() {
        viewModelScope.launch {
            repository.logout()
        }
    }

    companion object {
        private const val WORK_NAME_SYNC_ALL = NavidromeSyncWorker.WORK_NAME_ALL
    }
}
