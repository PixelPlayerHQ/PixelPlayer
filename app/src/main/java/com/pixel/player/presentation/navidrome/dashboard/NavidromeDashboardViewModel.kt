package com.pixel.player.presentation.navidrome.dashboard

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pixel.player.R
import com.pixel.player.data.database.NavidromePlaylistEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeAccountSummary
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.model.NavidromeMusicFolder
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistIds
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistRef
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.worker.NavidromeSyncWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * Sync status of one account, for its card on the dashboard.
 *
 * @property lastSyncTime When its last full sync succeeded; 0 when never.
 * @property progress The running sync's progress, null while unknown or not syncing.
 */
data class NavidromeAccountSyncStatus(
    val isSyncing: Boolean = false,
    /** Whether a sync is queued that hasn't tried yet, e.g. because the phone is offline. */
    val isWaitingToStart: Boolean = false,
    val progress: Float? = null,
    val message: String? = null,
    val error: String? = null,
    val lastSyncTime: Long = 0L
)

/** What the selected account's sync is doing, or why it failed. */
@Immutable
data class NavidromeSyncMessage(val text: String, val isError: Boolean)

/** The sync of one playlist started from its card: what it is doing, or why it failed. */
@Immutable
data class NavidromePlaylistSyncStatus(val isSyncing: Boolean, val message: String)

/**
 * The music folders of the selected account's server. They belong to [accountId] alone, since other
 * servers use the same folder ids for other folders.
 */
@Immutable
data class NavidromeMusicFoldersState(
    val accountId: String? = null,
    val folders: ImmutableList<NavidromeMusicFolder> = persistentListOf(),
    val loadFailed: Boolean = false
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
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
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

    /**
     * What [flow] tells about the selected account, or [none] without one. The first screen frame
     * shows [current], which has to be [none] where the account's value isn't known at once.
     */
    private fun <T> selected(
        none: T,
        current: (NavidromeRepository) -> T = { none },
        flow: (NavidromeRepository) -> Flow<T>
    ): StateFlow<T> = selectedRepository
        .flatMapLatest { repository -> repository?.let(flow) ?: flowOf(none) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), selectedRepository.value?.let(current) ?: none)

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
                isWaitingToStart = workInfo.runAttemptCount == 0,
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

    /** The selected account's playlists, null until they are read. */
    val playlists: StateFlow<ImmutableList<NavidromePlaylistEntity>?> =
        selected<ImmutableList<NavidromePlaylistEntity>?>(null) { repository ->
            repository.getPlaylists().map { it.toImmutableList() }
        }

    /** Whether the selected account is known to have no playlists here and no sync looks for some, or is about to. */
    val hasNoPlaylists: StateFlow<Boolean> = combine(playlists, syncStatuses, selectedAccountId) { playlists, statuses, id ->
        val status = id?.let(statuses::get)
        playlists?.isEmpty() == true && status != null && !status.isSyncing && !status.isWaitingToStart
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val isSyncing: StateFlow<Boolean> = selectedSyncStatus.map { it.isSyncing }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val syncProgress: StateFlow<Float?> = selectedSyncStatus.map { it.progress }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val dismissedSyncMessage = MutableStateFlow<String?>(null)

    val syncMessage: StateFlow<NavidromeSyncMessage?> = combine(selectedSyncStatus, dismissedSyncMessage) { status, dismissed ->
        val text = if (status.isSyncing) status.message else status.error
        text?.takeIf { it != dismissed }?.let { NavidromeSyncMessage(it, isError = !status.isSyncing) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val shownLibrary = MutableStateFlow<NavidromeRepository?>(null)

    /**
     * The songs of the selected account's library while its card is open, which stands in for the
     * playlists of a server that has none.
     */
    val librarySongs: StateFlow<ImmutableList<Song>> = shownLibrary
        .flatMapLatest { repository -> repository?.getLibrarySongs() ?: flowOf(emptyList()) }
        .map { it.toImmutableList() }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), persistentListOf())

    /** Server ids of the selected account's playlists whose card started a sync. */
    private val startedPlaylistSyncs = MutableStateFlow<Set<String>>(emptySet())

    /** Syncs of single playlists started here, by server playlist id. */
    val playlistSyncs: StateFlow<ImmutableMap<String, NavidromePlaylistSyncStatus>> =
        combine(selectedAccountId, startedPlaylistSyncs) { accountId, playlistIds -> accountId to playlistIds }
            .flatMapLatest { (accountId, playlistIds) ->
                if (accountId == null || playlistIds.isEmpty()) {
                    return@flatMapLatest flowOf(persistentMapOf<String, NavidromePlaylistSyncStatus>())
                }
                combine(playlistIds.map { playlistId -> playlistSyncStatusOf(accountId, playlistId) }) { statuses ->
                    playlistIds.zip(statuses).mapNotNull { (id, status) -> status?.let { id to it } }.toMap().toImmutableMap()
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), persistentMapOf())

    private fun playlistSyncStatusOf(accountId: String, playlistId: String): Flow<NavidromePlaylistSyncStatus?> =
        workManager.getWorkInfosForUniqueWorkFlow(NavidromeSyncWorker.playlistSyncWorkName(accountId, playlistId))
            .map { workInfos ->
                val workInfo = workInfos.firstOrNull()
                when (workInfo?.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                        NavidromePlaylistSyncStatus(true, context.getString(R.string.navidrome_playlist_sync_waiting))
                    WorkInfo.State.RUNNING ->
                        NavidromePlaylistSyncStatus(true, context.getString(R.string.dash_status_syncing))
                    WorkInfo.State.FAILED -> NavidromePlaylistSyncStatus(
                        isSyncing = false,
                        message = workInfo.outputData.getString(NavidromeSyncWorker.ERROR_MESSAGE)
                            ?: context.getString(R.string.navidrome_sync_error_generic)
                    )
                    else -> null
                }
            }

    private val _openPlaylist = MutableSharedFlow<String>()

    /** App ids of playlists to show. */
    val openPlaylist: SharedFlow<String> = _openPlaylist.asSharedFlow()

    private val _musicFolders = MutableStateFlow(NavidromeMusicFoldersState())
    val musicFolders: StateFlow<NavidromeMusicFoldersState> = _musicFolders.asStateFlow()

    private val musicFolderReloads = MutableStateFlow(0)

    val selectedMusicFolderIds: StateFlow<Set<String>> =
        selected(emptySet(), { it.recordFlow.value.musicFolderIds }) { it.selectedMusicFolderIdsFlow }

    /** Whether the selected folders aren't the ones the library was last synced with. */
    val librarySelectionNeedsSync: StateFlow<Boolean> =
        combine(selectedRepository, _musicFolders, selectedMusicFolderIds, selectedSyncStatus) { repository, state, _, status ->
            repository != null && state.accountId == repository.accountId && !status.isSyncing &&
                repository.isFolderSelectionOutdated(state.folders)
        }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private var openPlaylistJob: Job? = null

    /** The selected account with server type and capabilities, updated when they are re-read. */
    val account: StateFlow<NavidromeAccountSummary?> = selected(null, { it.accountFlow.value }) { it.accountFlow }

    /** Whether any account is saved; the dashboard closes once the last one is removed. */
    val isLoggedIn: StateFlow<Boolean> = accountSummaries.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, accountSummaries.value.isNotEmpty())

    val lastSyncTime: StateFlow<Long> = selected(0L, { it.recordFlow.value.lastFullSyncTime }) { repository ->
        repository.recordFlow.map { it.lastFullSyncTime }.distinctUntilChanged()
    }

    init {
        viewModelScope.launch {
            selectedRepository.collectLatest { repository ->
                shownLibrary.value = null
                startedPlaylistSyncs.value = emptySet()
                openPlaylistJob?.cancel()
                dismissedSyncMessage.value = null
                _musicFolders.value = NavidromeMusicFoldersState(repository?.accountId)
                if (repository != null) loadMusicFoldersOf(repository)
            }
        }
        // Automatic: skips the catalog pass when the server reports the library unchanged.
        accounts.enabledRepositories.value
            .filter { it.isFullSyncDue }
            .forEach { NavidromeSyncWorker.enqueueAllSync(workManager, it.accountId) }
    }

    /**
     * Loads the folders of [repository]'s server while the account is on: at once, after each
     * successful sync, which shows that the server can be reached, and when asked to try again.
     */
    private suspend fun loadMusicFoldersOf(repository: NavidromeRepository) {
        combine(
            repository.isLoggedInFlow,
            repository.recordFlow.map { it.lastFullSyncTime }.distinctUntilChanged(),
            musicFolderReloads
        ) { isEnabled, _, _ -> isEnabled }.collectLatest { isEnabled ->
            if (!isEnabled) {
                _musicFolders.value = NavidromeMusicFoldersState(repository.accountId)
                return@collectLatest
            }
            repository.getMusicFolders()
                .onSuccess { folders ->
                    repository.normalizeMusicFolderSelection(folders)
                    _musicFolders.value = NavidromeMusicFoldersState(repository.accountId, folders.toImmutableList())
                }
                .onFailure { _musicFolders.update { it.copy(loadFailed = it.folders.isEmpty()) } }
            repository.loadServerCapabilitiesIfMissing()
        }
    }

    fun selectAccount(accountId: String) {
        requestedAccountId.value = accountId
    }

    /** The sync button: always reads the whole catalog, and starts right away when it can. */
    fun syncAllPlaylistsAndSongs() {
        val accountId = selectedAccountId.value ?: return
        viewModelScope.launch { NavidromeSyncWorker.requestAllSync(workManager, accountId) }
    }

    fun reloadMusicFolders() {
        musicFolderReloads.value++
    }

    /** Saves the folders chosen from [accountId]'s list; a choice made for another account is ignored. */
    fun setSelectedMusicFolderIds(accountId: String, folderIds: Set<String>) {
        val repository = selectedRepository.value ?: return
        val state = _musicFolders.value
        if (repository.accountId != accountId || state.accountId != accountId) return
        repository.setSelectedMusicFolderIds(folderIds, state.folders)
    }

    fun syncPlaylistSongs(playlistId: String) {
        val accountId = selectedAccountId.value ?: return
        startPlaylistSync(accountId, playlistId)
    }

    private fun startPlaylistSync(accountId: String, playlistId: String): UUID =
        NavidromeSyncWorker.enqueuePlaylistSync(workManager, accountId, playlistId)
            .also { startedPlaylistSyncs.value += playlistId }

    /**
     * Opens the app's copy of a playlist, syncing it first when there is none yet. The library
     * card, which stands in for the playlists of a server without any, shows its songs below it.
     */
    fun openPlaylist(playlistId: String) {
        val repository = selectedRepository.value ?: return
        if (playlistId == NavidromeRepository.LIBRARY_PLAYLIST_ID) {
            shownLibrary.value = repository.takeIf { shownLibrary.value == null }
            return
        }
        openPlaylistJob?.cancel()
        openPlaylistJob = viewModelScope.launch {
            val appPlaylistId =
                NavidromeAppPlaylistIds.forServerPlaylist(repository.accountId, repository.legacyIds, playlistId)
            if (playlistPreferencesRepository.getPlaylistOnce(appPlaylistId) == null) {
                if (!repository.isLoggedIn) return@launch
                val jobId = startPlaylistSync(repository.accountId, playlistId)
                workManager.getWorkInfoByIdFlow(jobId).first { it != null && it.state.isFinished }
                if (playlistPreferencesRepository.getPlaylistOnce(appPlaylistId) == null) return@launch
            }
            _openPlaylist.emit(appPlaylistId)
        }
    }

    fun deletePlaylist(playlistId: String) {
        val repository = selectedRepository.value ?: return
        viewModelScope.launch {
            repository.deletePlaylists(listOf(playlistId))
        }
    }

    fun clearSyncMessage() {
        dismissedSyncMessage.value = syncMessage.value?.text
    }

    fun renameAccount(accountId: String, name: String?) {
        accounts.rename(accountId, name)
    }

    fun setAccountEnabled(accountId: String, enabled: Boolean) {
        viewModelScope.launch { accounts.setEnabled(accountId, enabled) }
    }

    /** Removes [accountId] with only its data; the other accounts keep theirs. */
    fun removeAccount(accountId: String) {
        viewModelScope.launch { accounts.remove(accountId) }
    }
}
