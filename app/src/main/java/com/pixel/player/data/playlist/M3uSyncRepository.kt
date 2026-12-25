package com.pixel.player.data.playlist

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.pixel.player.data.offline.CloudDownloadExports
import com.pixel.player.data.preferences.M3uSyncPreferences
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.di.AppScope
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.utils.hasAudioReadPermission
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

data class M3uSyncReport(
    val exported: Int = 0,
    val imported: Int = 0,
    val unchanged: Int = 0,
    val conflicts: List<M3uSyncConflict> = emptyList(),
    val unresolvedEntries: Int = 0,
    val skippedFiles: Int = 0,
) {
    val changed: Int get() = exported + imported
}

data class M3uSyncState(
    val enabled: Boolean = false,
    val treeUri: String? = null,
    val isSyncing: Boolean = false,
    val lastSyncEpochMillis: Long? = null,
    val lastReport: M3uSyncReport? = null,
    val syncFailed: Boolean = false,
)

private data class RuntimeState(
    val isSyncing: Boolean = false,
    val lastSyncEpochMillis: Long? = null,
    val report: M3uSyncReport? = null,
    val syncFailed: Boolean = false,
)

/**
 * Reconciles the local playlist database with one user-selected Storage Access Framework tree.
 * SAF traversal, stable identity markers, conflict detection and checkpoints stay behind this
 * boundary so UI and workers only need to request a sync.
 */
@Singleton
class M3uSyncRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playlistRepository: PlaylistPreferencesRepository,
    private val musicRepository: MusicRepository,
    private val preferences: M3uSyncPreferences,
    private val userPreferences: UserPreferencesRepository,
    private val cloudDownloadExports: CloudDownloadExports,
    private val dispatchers: DispatcherProvider,
    @AppScope appScope: CoroutineScope,
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val syncMutex = Mutex()
    private val runtimeState = MutableStateFlow(RuntimeState())

    val state: StateFlow<M3uSyncState> = combine(
        preferences.configFlow,
        runtimeState,
    ) { config, runtime ->
        M3uSyncState(
            enabled = config.treeUri != null,
            treeUri = config.treeUri,
            isSyncing = runtime.isSyncing,
            lastSyncEpochMillis = runtime.lastSyncEpochMillis,
            lastReport = runtime.report,
            syncFailed = runtime.syncFailed,
        )
    }.stateIn(appScope, SharingStarted.Eagerly, M3uSyncState())

    suspend fun configure(treeUri: Uri): M3uSyncReport = syncMutex.withLock {
        require(DocumentsContract.isTreeUri(treeUri)) { "A document tree must be selected" }
        val selectedTree = treeUri.toString()
        val previousTree = preferences.snapshot().treeUri?.let(Uri::parse)
        var grantTaken = false
        var selectionPersisted = false
        try {
            resolver.takePersistableUriPermission(treeUri, TREE_PERMISSION_FLAGS)
            grantTaken = true
            // Verify the grant before persisting it. Some providers advertise a tree but deny access.
            withContext(dispatchers.io) { DocumentTreeM3uFolder(resolver, treeUri).list() }
            preferences.selectTree(selectedTree)
            selectionPersisted = true
            syncNowLocked()
        } finally {
            when {
                selectionPersisted && previousTree != null && previousTree != treeUri -> {
                    releaseTreePermission(previousTree)
                }
                !selectionPersisted && grantTaken && previousTree?.toString() != selectedTree -> {
                    releaseTreePermission(treeUri)
                }
            }
        }
    }

    suspend fun disable(): Unit = syncMutex.withLock {
        val oldTree = preferences.snapshot().treeUri?.let(Uri::parse)
        preferences.disable()
        runtimeState.value = RuntimeState()
        oldTree?.let { releaseTreePermission(it) }
    }

    suspend fun syncNow(): M3uSyncReport = syncMutex.withLock {
        syncNowLocked()
    }

    /** Syncs again and settles [conflict] by [choice], unless it has become another one meanwhile. */
    suspend fun resolve(conflict: M3uSyncConflict, choice: M3uConflictChoice): M3uSyncReport =
        syncMutex.withLock { syncNowLocked(M3uConflictDecision(conflict, choice)) }

    private suspend fun syncNowLocked(decision: M3uConflictDecision? = null): M3uSyncReport {
        val config = preferences.snapshot()
        val treeUri = config.treeUri?.let(Uri::parse)
            ?: return M3uSyncReport()
        // Until the first scan is done, songs would look missing or be mistaken for others with
        // their file name. M3uSyncCoordinator asks again after it. Without the permission there is
        // no scan to wait for: the library is on servers only.
        if (userPreferences.getLastSyncTimestamp() <= 0L && hasAudioReadPermission(context)) return M3uSyncReport()
        runtimeState.value = runtimeState.value.copy(isSyncing = true, syncFailed = false)
        return try {
            val report = withContext(dispatchers.io) {
                M3uSyncPass(
                    folder = DocumentTreeM3uFolder(resolver, treeUri),
                    config = config,
                    playlistRepository = playlistRepository,
                    musicRepository = musicRepository,
                    preferences = preferences,
                    decision = decision,
                ).run()
            }
            runtimeState.value = RuntimeState(
                lastSyncEpochMillis = System.currentTimeMillis(),
                report = report,
            )
            report
        } catch (error: Throwable) {
            Timber.e(error, "Automatic M3U synchronization failed")
            runtimeState.value = runtimeState.value.copy(
                isSyncing = false,
                syncFailed = true,
            )
            throw error
        }
    }

    private suspend fun releaseTreePermission(treeUri: Uri) {
        if (cloudDownloadExports.folder.first()?.uri == treeUri) return
        runCatching {
            resolver.releasePersistableUriPermission(treeUri, TREE_PERMISSION_FLAGS)
        }.onFailure { error ->
            Timber.w(error, "Unable to release M3U tree permission %s", treeUri)
        }
    }

    private companion object {
        const val TREE_PERMISSION_FLAGS: Int =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
