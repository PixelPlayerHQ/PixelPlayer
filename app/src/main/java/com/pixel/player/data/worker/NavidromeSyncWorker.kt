package com.pixel.player.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.sync.NavidromeSyncProgress
import com.pixel.player.data.navidrome.sync.isTransientNavidromeSyncError
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * The single entry point for Navidrome / Subsonic server syncs, one unique job per account
 * ([KEY_ACCOUNT_ID]). Fails (or retries transient errors) when the sync fails, so the dashboard
 * can show it.
 */
@HiltWorker
class NavidromeSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val accounts: NavidromeAccounts
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val repository = accounts.get(inputData.getString(KEY_ACCOUNT_ID))
        if (repository == null || !repository.isLoggedIn) return Result.success()
        val syncType = inputData.getString(KEY_SYNC_TYPE) ?: SYNC_TYPE_ALL
        val playlistId = inputData.getString(KEY_PLAYLIST_ID)
        val force = inputData.getBoolean(KEY_FORCE, false)

        val latestProgress = AtomicReference<NavidromeSyncProgress?>(null)
        val result = coroutineScope {
            val reporter = launch { reportProgress(repository, latestProgress) }
            try {
                when (syncType) {
                    SYNC_TYPE_ALL -> repository.syncAllPlaylistsAndSongs(force) { latestProgress.set(it) }.map { }
                    SYNC_TYPE_PLAYLIST_SONGS -> playlistId
                        ?.let { repository.syncPlaylistSongs(it).map { } }
                        ?: kotlin.Result.success(Unit)
                    else -> kotlin.Result.success(Unit)
                }
            } finally {
                reporter.cancel()
            }
        }

        return result.fold(
            onSuccess = { Result.success() },
            onFailure = { error ->
                // The user watches a single playlist's sync on its card and can tap it again.
                val canRetry = syncType == SYNC_TYPE_ALL && runAttemptCount < MAX_RETRIES
                if (canRetry && isTransientNavidromeSyncError(error)) {
                    Timber.w(error, "NavidromeSyncWorker: Sync failed, retrying later")
                    Result.retry()
                } else {
                    Timber.e(error, "NavidromeSyncWorker: Sync failed")
                    val message = repository.syncErrorMessage(error, willRetry = syncType == SYNC_TYPE_ALL)
                    Result.failure(workDataOf(ERROR_MESSAGE to message))
                }
            }
        )
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val accountId = inputData.getString(KEY_ACCOUNT_ID).orEmpty()
        return NavidromeSyncNotification.foregroundInfo(
            applicationContext,
            accountId = accountId,
            serverName = accounts.get(accountId)?.displayName.orEmpty(),
            message = null,
            fraction = null
        )
    }

    /**
     * Publishes the newest progress at most every [PROGRESS_INTERVAL_MS]. Once a catalog pass
     * starts, the worker moves to the foreground with a progress notification, so a long pass isn't
     * stopped at the background time limit. Android may refuse that while the app is in the
     * background; the sync then continues as background work.
     */
    private suspend fun reportProgress(
        repository: NavidromeRepository,
        latest: AtomicReference<NavidromeSyncProgress?>
    ) {
        var published: NavidromeSyncProgress? = null
        var inForeground = false
        var foregroundRefused = false
        while (true) {
            delay(PROGRESS_INTERVAL_MS)
            val progress = latest.get() ?: continue
            if (progress == published) continue
            published = progress
            setProgress(workDataOf(PROGRESS_VALUE to progress.fraction, PROGRESS_MESSAGE to progress.message))
            if ((progress.catalogPass || inForeground) && !foregroundRefused) {
                try {
                    setForeground(
                        NavidromeSyncNotification.foregroundInfo(
                            applicationContext,
                            accountId = repository.accountId,
                            serverName = repository.displayName,
                            message = progress.message,
                            fraction = progress.fraction
                        )
                    )
                    inForeground = true
                } catch (e: IllegalStateException) {
                    Timber.w(e, "NavidromeSyncWorker: Could not move the sync to the foreground")
                    foregroundRefused = true
                }
            }
        }
    }

    companion object {
        private const val WORK_NAME_ALL_PREFIX = "navidrome_sync_all_"
        private const val WORK_NAME_PLAYLIST_PREFIX = "navidrome_sync_playlist_"
        private const val WORK_TAG_ACCOUNT_PREFIX = "navidrome_sync_account_"

        /** WorkManager tag shared by every sync job (full or single-playlist) of [accountId]. */
        fun accountWorkTag(accountId: String): String = "$WORK_TAG_ACCOUNT_PREFIX$accountId"

        /** Unique name of [accountId]'s full sync job. */
        fun allSyncWorkName(accountId: String): String = "$WORK_NAME_ALL_PREFIX$accountId"

        /** Unique name of [accountId]'s job syncing [playlistId]. */
        fun playlistSyncWorkName(accountId: String, playlistId: String): String =
            "$WORK_NAME_PLAYLIST_PREFIX${accountId}_$playlistId"

        const val KEY_ACCOUNT_ID = "account_id"
        const val KEY_SYNC_TYPE = "sync_type"
        const val KEY_PLAYLIST_ID = "playlist_id"
        const val KEY_FORCE = "force"

        const val SYNC_TYPE_ALL = "all"
        const val SYNC_TYPE_PLAYLIST_SONGS = "playlist_songs"

        const val PROGRESS_VALUE = "progress_value"
        const val PROGRESS_MESSAGE = "progress_message"
        const val ERROR_MESSAGE = "error_message"

        private const val PROGRESS_INTERVAL_MS = 500L
        private const val MAX_RETRIES = 3

        private val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /**
         * A full sync. [force] runs the catalog pass even when the server reports the library
         * unchanged; user-started syncs ([expedited]) start right away when the quota allows.
         */
        fun startAllSync(accountId: String, force: Boolean = false, expedited: Boolean = false): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<NavidromeSyncWorker>()
                .setInputData(workDataOf(KEY_ACCOUNT_ID to accountId, KEY_SYNC_TYPE to SYNC_TYPE_ALL, KEY_FORCE to force))
                .addTag(accountWorkTag(accountId))
                .setConstraints(networkConstraints)
                .apply { if (expedited) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
                .build()

        /** Queues a full sync of [accountId] unless one is already queued or running. */
        fun enqueueAllSync(workManager: WorkManager, accountId: String) {
            workManager.enqueueUniqueWork(
                allSyncWorkName(accountId),
                ExistingWorkPolicy.KEEP,
                startAllSync(accountId)
            )
        }

        /**
         * The user's own request to sync [accountId]: reads the whole catalog and starts right away
         * when it can. It takes the place of a job that waits to try again, which would swallow the
         * request, and leaves a running one alone.
         */
        suspend fun requestAllSync(workManager: WorkManager, accountId: String) {
            val name = allSyncWorkName(accountId)
            val running = workManager.getWorkInfosForUniqueWorkFlow(name).first()
                .any { it.state == WorkInfo.State.RUNNING }
            workManager.enqueueUniqueWork(
                name,
                if (running) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
                startAllSync(accountId, force = true, expedited = true)
            )
        }

        /** Replaces any queued sync of [accountId]'s [playlistId] with a new one; returns the job's id. */
        fun enqueuePlaylistSync(workManager: WorkManager, accountId: String, playlistId: String): UUID {
            val request = startPlaylistSync(accountId, playlistId)
            workManager.enqueueUniqueWork(
                playlistSyncWorkName(accountId, playlistId),
                ExistingWorkPolicy.REPLACE,
                request
            )
            return request.id
        }

        /** Stops all sync jobs (full and per-playlist) of [accountId], as removing the account does. */
        fun cancelAllSync(workManager: WorkManager, accountId: String) {
            workManager.cancelUniqueWork(allSyncWorkName(accountId))
            workManager.cancelAllWorkByTag(accountWorkTag(accountId))
        }

        fun startPlaylistSync(accountId: String, playlistId: String): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<NavidromeSyncWorker>()
                .setInputData(
                    workDataOf(
                        KEY_ACCOUNT_ID to accountId,
                        KEY_SYNC_TYPE to SYNC_TYPE_PLAYLIST_SONGS,
                        KEY_PLAYLIST_ID to playlistId
                    )
                )
                .addTag(accountWorkTag(accountId))
                .setConstraints(networkConstraints)
                .build()
    }
}
