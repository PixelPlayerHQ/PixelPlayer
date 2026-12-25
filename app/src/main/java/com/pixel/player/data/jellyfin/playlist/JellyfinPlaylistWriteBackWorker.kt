package com.pixel.player.data.jellyfin.playlist

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.worker.enqueueUniqueAfterRunning
import com.pixel.player.di.AppScope
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Sends queued Jellyfin playlist changes once the network is back. */
@HiltWorker
class JellyfinPlaylistWriteBackWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val writeBack: JellyfinPlaylistWriteBack,
    private val repository: Lazy<JellyfinRepository>
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // Creating the repository signs the write-back in; in a process started for this job
        // nothing else has. It opens the encrypted account file.
        withContext(Dispatchers.IO) { repository.get() }
        return when (writeBack.flush()) {
            JellyfinPlaylistWriteBack.FlushResult.RETRY -> Result.retry()
            JellyfinPlaylistWriteBack.FlushResult.DONE -> Result.success()
        }
    }

    companion object {
        const val WORK_NAME = "jellyfin_playlist_write_back"
    }
}

@Singleton
class WorkManagerJellyfinPlaylistRetryScheduler @Inject constructor(
    private val workManager: Lazy<WorkManager>,
    @AppScope private val appScope: CoroutineScope
) : JellyfinPlaylistRetryScheduler {

    override fun scheduleRetry() {
        val request = OneTimeWorkRequestBuilder<JellyfinPlaylistWriteBackWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInitialDelay(RETRY_DELAY_SECONDS, TimeUnit.SECONDS)
            .build()
        appScope.launch {
            workManager.get().enqueueUniqueAfterRunning(JellyfinPlaylistWriteBackWorker.WORK_NAME, request)
        }
    }

    override fun cancel() {
        workManager.get().cancelUniqueWork(JellyfinPlaylistWriteBackWorker.WORK_NAME)
    }

    private companion object {
        const val RETRY_DELAY_SECONDS = 30L
    }
}
