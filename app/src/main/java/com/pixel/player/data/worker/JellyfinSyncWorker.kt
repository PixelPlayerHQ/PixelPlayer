package com.pixel.player.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.jellyfin.JellyfinSessionEndedException
import com.pixel.player.data.jellyfin.JellyfinSyncProgress
import com.pixel.player.data.jellyfin.isTransientJellyfinSyncError
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicReference

/**
 * The single entry point for full Jellyfin syncs. Progress and results are in
 * [JellyfinRepository.syncState]; the job itself only decides whether to try again.
 */
@HiltWorker
class JellyfinSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: JellyfinRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (!repository.isLoggedIn) return Result.success()

        val latestProgress = AtomicReference<JellyfinSyncProgress?>(null)
        val result = coroutineScope {
            val notifier = launch { showProgress(latestProgress) }
            try {
                repository.syncAllPlaylistsAndSongs { latestProgress.set(it) }
            } finally {
                notifier.cancel()
            }
        }

        val error = result.fold(
            onSuccess = { it.libraryError ?: it.playlistsError },
            onFailure = { it }
        )
        return when {
            error is JellyfinSessionEndedException -> Result.success()
            // Single playlists that failed don't justify reading everything again right away; the
            // sync stays due.
            error == null -> if (result.getOrThrow().failedPlaylistCount == 0) Result.success() else Result.failure()
            isTransientJellyfinSyncError(error) && runAttemptCount < MAX_RETRIES -> {
                Timber.w(error, "JellyfinSyncWorker: Sync failed, retrying later")
                Result.retry()
            }
            else -> {
                Timber.e(error, "JellyfinSyncWorker: Sync failed")
                Result.failure()
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        JellyfinSyncNotification.foregroundInfo(applicationContext, message = null, fraction = null)

    /**
     * Moves the worker to the foreground with a progress notification, updated at most every
     * [PROGRESS_INTERVAL_MS], so a long sync isn't stopped at the background time limit. Android
     * may refuse that while the app is in the background; the sync then goes on as background work.
     */
    private suspend fun showProgress(latest: AtomicReference<JellyfinSyncProgress?>) {
        var shown: JellyfinSyncProgress? = null
        while (true) {
            delay(PROGRESS_INTERVAL_MS)
            val progress = latest.get() ?: continue
            if (progress == shown) continue
            shown = progress
            try {
                setForeground(
                    JellyfinSyncNotification.foregroundInfo(
                        applicationContext,
                        progress.message.resolve(applicationContext),
                        progress.fraction
                    )
                )
            } catch (e: IllegalStateException) {
                if (e is CancellationException) throw e
                Timber.w(e, "JellyfinSyncWorker: Could not move the sync to the foreground")
                return
            }
        }
    }

    companion object {
        const val WORK_NAME_ALL = "jellyfin_sync_all"

        private const val PROGRESS_INTERVAL_MS = 500L
        private const val MAX_RETRIES = 3

        /**
         * Queues a full sync, by default unless one is already queued or running. Syncs the user
         * asked for ([expedited]) start right away when the quota allows.
         */
        fun enqueue(
            workManager: WorkManager,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
            expedited: Boolean = false
        ) {
            val request = OneTimeWorkRequestBuilder<JellyfinSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .apply { if (expedited) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
                .build()
            workManager.enqueueUniqueWork(WORK_NAME_ALL, policy, request)
        }
    }
}
