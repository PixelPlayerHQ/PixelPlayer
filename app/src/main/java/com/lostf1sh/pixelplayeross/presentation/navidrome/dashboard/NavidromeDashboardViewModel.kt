package com.lostf1sh.pixelplayeross.presentation.navidrome.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountSummary
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccounts
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeMusicFolder
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromeAppPlaylistIds
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromeAppPlaylistRef
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.worker.NavidromeSyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Sync status of one account, for its card on the dashboard.
 *
 * @property lastSyncTime When its last full sync succeeded; 0 when never.
 * @property progress The running sync's progress, null while unknown or not syncing.
 */
data class NavidromeAccountSyncStatus(
    val isSyncing: Boolean = false,
    val progress: Float? = null,
    val message: String? = null,
    val error: String? = null,
    val lastSyncTime: Long = 0L
)

/**
 * The Navidrome / Subsonic dashboard: every account with its sync status, and the library,
 * playlists and settings of the selected one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NavidromeDashboardViewModel @Inject constructor(
    private val accounts: NavidromeAccounts,
    private val workManager: WorkManager,
    playlistWriteBack: NavidromePlaylistWriteBack,
    @ApplicationContext private val context: Context
) : ViewModel() {

    /** Every saved account, switched on or not. */
    val accountSummaries: StateFlow<ImmutableList<NavidromeAccountSummary>> = accounts.summaries
        .map { it.toImmutableList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, accounts.summaries.value.toImmutableList())

    private val requestedAccountId = MutableStateFlow<String?>(null)

    /** The account the rest of the dashboard shows: the one picked, else the first one. */
    val selectedAccountId: StateFlow<String?> = combine(requestedAccountId, accountSummaries) { requested, summaries ->
        requested?.takeIf { id -> summaries.any { it.id == id } } ?: summaries.firstOrNull()?.id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, accountSummaries.value.firstOrNull()?.id)

    private val selectedRepository: StateFlow<NavidromeRepository?> = combine(selectedAccountId, accounts.repositories) { id, _ ->
        accounts.get(id)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, accounts.get(selectedAccountId.value))

    private fun <T> selected(initial: T, flow: (NavidromeRepository) -> Flow<T>): StateFlow<T> = selectedRepository
        .flatMapLatest { repository -> repository?.let(flow) ?: flowOf(initial) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    /** Sync status of every account, by account id. */
    val syncStatuses: StateFlow<ImmutableMap<String, NavidromeAccountSyncStatus>> = accounts.repositories
        .flatMapLatest { repositories ->
            if (repositories.isEmpty()) {
                flowOf(persistentMapOf())
            } else {
                combine(repositories.map(::syncStatusOf)) { statuses ->
                    repositories.map { it.accountId }.zip(statuses).toMap().toImmutableMap()
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), persistentMapOf())

    private fun syncStatusOf(repository: NavidromeRepository): Flow<NavidromeAccountSyncStatus> = combine(
        workManager.getWorkInfosForUniqueWorkFlow(NavidromeSyncWorker.allSyncWorkName(repository.accountId)),
        repository.lastSyncError,
        repository.recordFlow.map { it.lastFullSyncTime }.distinctUntilChanged()
    ) { workInfos, lastError, lastSyncTime ->
        val workInfo = workInfos.firstOrNull()
        when (workInfo?.state) {
            WorkInfo.State.RUNNING -> NavidromeAccountSyncStatus(
                isSyncing = true,
                progress = workInfo.progress.getFloat(NavidromeSyncWorker.PROGRESS_VALUE, 0f).takeIf { it > 0f },
                message = workInfo.progress.getString(NavidromeSyncWorker.PROGRESS_MESSAGE),
                lastSyncTime = lastSyncTime
            )
            WorkInfo.State.FAILED -> NavidromeAccountSyncStatus(
                error = workInfo.outputData.getString(NavidromeSyncWorker.ERROR_MESSAGE)
                    ?: lastError
                    ?: context.getString(R.string.navidrome_sync_error_generic),
                lastSyncTime = lastSyncTime
            )
            // A failed attempt waiting to retry: show why it failed.
            WorkInfo.State.ENQUEUED -> NavidromeAccountSyncStatus(
                error = lastError.takeIf { workInfo.runAttemptCount > 0 },
                lastSyncTime = lastSyncTime
            )
            else -> NavidromeAccountSyncStatus(error = lastError, lastSyncTime = lastSyncTime)
        }
    }

    private val selectedSyncStatus: StateFlow<NavidromeAccountSyncStatus> = combine(syncStatuses, selectedAccountId) { statuses, id ->
        id?.let(statuses::get) ?: NavidromeAccountSyncStatus()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NavidromeAccountSyncStatus())

    /** Server ids of the selected account's playlists it can't edit or delete. */
    val readOnlyPlaylistIds: StateFlow<Set<String>> = combine(playlistWriteBack.readOnlyPlaylistIds, selectedAccountId) { appIds, accountId ->
        appIds.mapNotNullTo(HashSet()) { appId ->
            (NavidromeAppPlaylistIds.parse(appId) as? NavidromeAppPlaylistRef.Server)
                ?.takeIf { (it.accountId ?: accounts.legacyAccountId) == accountId }
                ?.serverPlaylistId
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val playlists: StateFlow<ImmutableList<NavidromePlaylistEntity>> =
        selected(persistentListOf()) { repository -> repository.getPlaylists().map { it.toImmutableList() } }

    val isSyncing: StateFlow<Boolean> = selectedSyncStatus.map { it.isSyncing }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val syncProgress: StateFlow<Float?> = selectedSyncStatus.map { it.progress }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val dismissedSyncMessage = MutableStateFlow<String?>(null)

    val syncMessage: StateFlow<String?> = combine(selectedSyncStatus, dismissedSyncMessage) { status, dismissed ->
        (if (status.isSyncing) status.message else status.error)?.takeIf { it != dismissed }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _selectedPlaylistSongs = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    val selectedPlaylistSongs: StateFlow<ImmutableList<Song>> = _selectedPlaylistSongs.asStateFlow()

    private val _selectedPlaylistName = MutableStateFlow<String?>(null)
    val selectedPlaylistName: StateFlow<String?> = _selectedPlaylistName.asStateFlow()

    private val _musicFolders = MutableStateFlow<ImmutableList<NavidromeMusicFolder>>(persistentListOf())
    val musicFolders: StateFlow<ImmutableList<NavidromeMusicFolder>> = _musicFolders.asStateFlow()

    private val _musicFoldersLoadFailed = MutableStateFlow(false)
    val musicFoldersLoadFailed: StateFlow<Boolean> = _musicFoldersLoadFailed.asStateFlow()

    val selectedMusicFolderIds: StateFlow<Set<String>> = selected(emptySet()) { it.selectedMusicFolderIdsFlow }

    /** Accounts whose music folder selection changed since their last sync. */
    private val foldersChangedFor = MutableStateFlow<Set<String>>(emptySet())

    val librarySelectionNeedsSync: StateFlow<Boolean> = combine(foldersChangedFor, selectedAccountId, selectedSyncStatus) { changed, id, status ->
        id in changed && !status.isSyncing
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private var selectedPlaylistJob: Job? = null
    private var musicFoldersJob: Job? = null

    /** The selected account with server type and capabilities, updated when they are re-read. */
    val account: StateFlow<NavidromeAccountSummary?> = selected(null) { it.accountFlow }

    /** Whether any account is saved; the dashboard closes once the last one is removed. */
    val isLoggedIn: StateFlow<Boolean> = accountSummaries.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, accountSummaries.value.isNotEmpty())

    val lastSyncTime: StateFlow<Long> = selectedSyncStatus.map { it.lastSyncTime }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    init {
        viewModelScope.launch {
            selectedRepository.collect { repository ->
                _selectedPlaylistName.value = null
                _selectedPlaylistSongs.value = persistentListOf()
                selectedPlaylistJob?.cancel()
                dismissedSyncMessage.value = null
                if (repository != null) {
                    loadMusicFolders()
                    repository.loadServerCapabilitiesIfMissing()
                }
            }
        }
        // Automatic: skips the catalog pass when the server reports the library unchanged.
        val now = System.currentTimeMillis()
        accounts.enabledRepositories.value
            .filter { now - it.lastFullSyncTime > NavidromeRepository.SYNC_THRESHOLD_MS }
            .forEach { NavidromeSyncWorker.enqueueAllSync(workManager, it.accountId) }
    }

    fun selectAccount(accountId: String) {
        requestedAccountId.value = accountId
    }

    /** The sync button: always reads the whole catalog, and starts right away when it can. */
    fun syncAllPlaylistsAndSongs() {
        val accountId = selectedAccountId.value ?: return
        foldersChangedFor.value -= accountId
        NavidromeSyncWorker.enqueueAllSync(workManager, accountId, force = true, expedited = true)
    }

    fun loadMusicFolders() {
        val repository = selectedRepository.value ?: return
        musicFoldersJob?.cancel()
        musicFoldersJob = viewModelScope.launch {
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
        val repository = selectedRepository.value ?: return
        repository.setSelectedMusicFolderIds(folderIds)
        foldersChangedFor.value += repository.accountId
    }

    fun syncPlaylistSongs(playlistId: String) {
        val accountId = selectedAccountId.value ?: return
        NavidromeSyncWorker.enqueuePlaylistSync(workManager, accountId, playlistId)
    }

    fun loadPlaylistSongs(playlistId: String, playlistName: String) {
        val repository = selectedRepository.value ?: return
        _selectedPlaylistName.value = playlistName
        selectedPlaylistJob?.cancel()
        selectedPlaylistJob = viewModelScope.launch {
            repository.getPlaylistSongs(playlistId).collect { songs ->
                _selectedPlaylistSongs.value = songs.toImmutableList()
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        val repository = selectedRepository.value ?: return
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
        }
    }

    fun clearSyncMessage() {
        dismissedSyncMessage.value = syncMessage.value
    }

    fun renameAccount(accountId: String, name: String?) {
        accounts.rename(accountId, name)
    }

    fun setAccountEnabled(accountId: String, enabled: Boolean) {
        viewModelScope.launch {
            accounts.setEnabled(accountId, enabled)
            if (enabled) NavidromeSyncWorker.enqueueAllSync(workManager, accountId)
        }
    }

    /** Removes [accountId] with only its data; the other accounts keep theirs. */
    fun removeAccount(accountId: String) {
        NavidromeSyncWorker.cancelAllSync(workManager, accountId)
        viewModelScope.launch {
            accounts.remove(accountId)
        }
    }
}
