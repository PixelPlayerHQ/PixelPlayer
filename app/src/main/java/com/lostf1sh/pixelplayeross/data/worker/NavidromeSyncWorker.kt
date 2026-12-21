package com.lostf1sh.pixelplayeross.data.worker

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
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccounts
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncProgress
import com.lostf1sh.pixelplayeross.data.navidrome.sync.isTransientNavidromeSyncError
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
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
            val reporter = launch { reportProgress(latestProgress) }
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
                if (isTransientNavidromeSyncError(error) && runAttemptCount < MAX_RETRIES) {
                    Timber.w(error, "NavidromeSyncWorker: Sync failed, retrying later")
                    Result.retry()
                } else {
                    Timber.e(error, "NavidromeSyncWorker: Sync failed")
                    Result.failure(workDataOf(ERROR_MESSAGE to repository.syncErrorMessage(error)))
                }
            }
        )
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        NavidromeSyncNotification.foregroundInfo(applicationContext, message = null, fraction = null)

    /**
     * Publishes the newest progress at most every [PROGRESS_INTERVAL_MS]. Once a catalog pass
     * starts, the worker moves to the foreground with a progress notification, so a long pass isn't
     * stopped at the background time limit. Android may refuse that while the app is in the
     * background; the sync then continues as background work.
     */
    private suspend fun reportProgress(latest: AtomicReference<NavidromeSyncProgress?>) {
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
                        NavidromeSyncNotification.foregroundInfo(applicationContext, progress.message, progress.fraction)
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
        fun enqueueAllSync(workManager: WorkManager, accountId: String, force: Boolean = false, expedited: Boolean = false) {
            workManager.enqueueUniqueWork(
                allSyncWorkName(accountId),
                ExistingWorkPolicy.KEEP,
                startAllSync(accountId, force, expedited)
            )
        }

        /** Replaces any queued sync of [accountId]'s [playlistId] with a new one. */
        fun enqueuePlaylistSync(workManager: WorkManager, accountId: String, playlistId: String) {
            workManager.enqueueUniqueWork(
                playlistSyncWorkName(accountId, playlistId),
                ExistingWorkPolicy.REPLACE,
                startPlaylistSync(accountId, playlistId)
            )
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
