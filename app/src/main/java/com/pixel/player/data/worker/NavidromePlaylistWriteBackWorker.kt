package com.pixel.player.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistRetryScheduler
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.di.AppScope
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Sends queued Navidrome/Subsonic playlist changes once the network is back. */
@HiltWorker
class NavidromePlaylistWriteBackWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val writeBack: NavidromePlaylistWriteBack
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = when (writeBack.flushAll()) {
        NavidromePlaylistWriteBack.FlushResult.RETRY -> Result.retry()
        NavidromePlaylistWriteBack.FlushResult.DONE -> Result.success()
    }

    companion object {
        const val WORK_NAME = "navidrome_playlist_write_back"
    }
}

@Singleton
class WorkManagerNavidromePlaylistRetryScheduler @Inject constructor(
    private val workManager: Lazy<WorkManager>,
    @AppScope private val appScope: CoroutineScope
) : NavidromePlaylistRetryScheduler {

    override fun scheduleRetry() {
        val request = OneTimeWorkRequestBuilder<NavidromePlaylistWriteBackWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInitialDelay(RETRY_DELAY_SECONDS, TimeUnit.SECONDS)
            .build()
        appScope.launch {
            workManager.get().enqueueUniqueAfterRunning(NavidromePlaylistWriteBackWorker.WORK_NAME, request)
        }
    }

    override fun cancel() {
        workManager.get().cancelUniqueWork(NavidromePlaylistWriteBackWorker.WORK_NAME)
    }

    private companion object {
        const val RETRY_DELAY_SECONDS = 30L
    }
}
