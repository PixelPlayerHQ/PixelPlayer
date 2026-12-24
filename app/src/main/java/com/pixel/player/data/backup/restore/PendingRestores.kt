package com.pixel.player.data.backup.restore

import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.di.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Adds restored records to the library once it has the songs and artists they name; see
 * [PendingRestoreStore]. The app starts this when records are waiting, because the scan that
 * brings the songs often runs in a later process than the restore, and every restore starts it.
 */
@Singleton
class PendingRestores @Inject constructor(
    private val store: PendingRestoreStore,
    private val handlers: Map<BackupSection, @JvmSuppressWildcards BackupModuleHandler>,
    private val musicDao: MusicDao,
    private val syncManager: Provider<SyncManager>,
    @AppScope private val appScope: CoroutineScope
) {
    private val restoreMutex = Mutex()
    private val requests = MutableStateFlow(0)
    private var watchJob: Job? = null

    /** Applies what can be now, and the rest as the library gains songs. */
    @Synchronized
    fun start() {
        requests.update { it + 1 }
        if (watchJob?.isActive == true) return
        watchJob = appScope.launch { applyWhenLibraryGrows() }
    }

    /**
     * Runs [restore] with nothing being applied meanwhile: that would add records of an earlier
     * backup to the ones being restored, and a rollback would miss them.
     */
    suspend fun <T> pausedDuring(restore: suspend () -> T): T = restoreMutex.withLock { restore() }

    /**
     * Waits out running syncs, which write back artist rows they read earlier. Seeing one stop
     * isn't required, because a short sync can finish before its running state is ever observed.
     */
    private suspend fun applyWhenLibraryGrows() {
        combine(
            requests,
            musicDao.getSongCount().distinctUntilChanged(),
            syncManager.get().syncProgress.map { it.isRunning }.distinctUntilChanged()
        ) { request, songCount, isSyncing -> if (isSyncing) null else request to songCount }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { applyPending() }
    }

    private suspend fun applyPending() = withContext(Dispatchers.IO) {
        restoreMutex.withLock {
            store.dropExpired()
            handlers.filterKeys(store::isPending).forEach { (section, handler) ->
                try {
                    handler.applyPending()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The records stay in the store for the next time.
                    Timber.tag(TAG).e(e, "Failed to apply restored ${section.key} waiting for the library")
                }
            }
        }
    }

    private companion object {
        const val TAG = "PendingRestores"
    }
}
