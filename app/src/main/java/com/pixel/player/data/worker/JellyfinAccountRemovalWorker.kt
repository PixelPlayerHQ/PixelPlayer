package com.pixel.player.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pixel.player.data.jellyfin.JellyfinRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * Makes sure that a removed Jellyfin account leaves nothing behind, also when the app's process
 * ends or a step fails. It waits for a removal under way and has nothing to do when that succeeds.
 */
@HiltWorker
class JellyfinAccountRemovalWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: JellyfinRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = try {
        repository.finishInterruptedRemoval()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "JellyfinAccountRemovalWorker: Could not finish the removal, retrying later")
        Result.retry()
    }

    companion object {
        private const val WORK_NAME = "jellyfin_account_removal"

        /** Call before a removal starts. */
        fun enqueue(workManager: WorkManager) {
            workManager.enqueueUniqueWork(
                WORK_NAME,
                // One that is just ending must not swallow this request.
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<JellyfinAccountRemovalWorker>().build()
            )
        }
    }
}
