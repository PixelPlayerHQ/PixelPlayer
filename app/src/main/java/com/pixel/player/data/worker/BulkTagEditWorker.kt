package com.pixel.player.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pixel.player.presentation.viewmodel.BulkTagEditor
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.takeWhile
import timber.log.Timber

/**
 * Keeps the app in the foreground, with a progress notification, while [BulkTagEditor] writes. The
 * edit itself runs there: its songs and the access the user gave to them only exist in this
 * process, so in a new one there is nothing to go on with and the worker ends at once.
 */
@HiltWorker
class BulkTagEditWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val bulkTagEditor: BulkTagEditor
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        var canShowProgress = true
        bulkTagEditor.progress.takeWhile { it != null }.collect { progress ->
            if (!canShowProgress) return@collect
            try {
                setForeground(BulkTagEditNotification.foregroundInfo(applicationContext, progress))
            } catch (e: IllegalStateException) {
                Timber.w(e, "Could not move the bulk edit to the foreground")
                canShowProgress = false
            }
            delay(PROGRESS_INTERVAL_MS)
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        BulkTagEditNotification.foregroundInfo(applicationContext, bulkTagEditor.progress.value)

    companion object {
        private const val WORK_NAME = "bulk_tag_edit"
        private const val PROGRESS_INTERVAL_MS = 500L

        /** Call it while the app is visible: Android may refuse the foreground later. */
        fun start(workManager: WorkManager) {
            workManager.enqueueUniqueWork(
                WORK_NAME,
                // One that is just ending does not notice a new edit.
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<BulkTagEditWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            )
        }
    }
}
