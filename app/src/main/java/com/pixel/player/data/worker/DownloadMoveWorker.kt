package com.pixel.player.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pixel.player.data.offline.CloudDownloadNotifications
import com.pixel.player.data.offline.DownloadMoveProgress
import com.pixel.player.data.offline.DownloadMoveResult
import com.pixel.player.data.offline.DownloadMover
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** Moves the downloads to the chosen location. Android runs it again when the app's process ends. */
@HiltWorker
class DownloadMoveWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val mover: DownloadMover
) : CoroutineWorker(appContext, workerParams) {
    private var publishedAtNanos: Long? = null
    private var publishedFiles = -1
    private var foregroundRefused = false

    override suspend fun doWork(): Result {
        val result = mover.moveAll(::publish)
        return Result.success(workDataOf(KEY_RESULT to result.name))
    }

    private suspend fun publish(progress: DownloadMoveProgress) {
        val now = System.nanoTime()
        val isDue = publishedAtNanos?.let { now - it >= PUBLISH_INTERVAL_NANOS } ?: true
        // The last file always shows; many small ones may pass between two updates.
        if (!isDue && (progress.movedFiles == publishedFiles || progress.movedFiles < progress.totalFiles)) return
        publishedAtNanos = now
        publishedFiles = progress.movedFiles
        setProgress(
            workDataOf(
                KEY_MOVED_FILES to progress.movedFiles,
                KEY_TOTAL_FILES to progress.totalFiles,
                KEY_MOVED_BYTES to progress.movedBytes,
                KEY_TOTAL_BYTES to progress.totalBytes
            )
        )
        stayInForeground(progress)
    }

    /** Past the time limit of background work. If Android refuses, the next run goes on instead. */
    private suspend fun stayInForeground(progress: DownloadMoveProgress) {
        if (foregroundRefused) return
        try {
            setForeground(CloudDownloadNotifications.moving(applicationContext, progress))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IllegalStateException) {
            Timber.w(error, "Could not move downloads in the foreground")
            foregroundRefused = true
        }
    }

    companion object {
        private const val PUBLISH_INTERVAL_NANOS = 500_000_000L
        private const val KEY_RESULT = "result"
        private const val KEY_MOVED_FILES = "moved_files"
        private const val KEY_TOTAL_FILES = "total_files"
        private const val KEY_MOVED_BYTES = "moved_bytes"
        private const val KEY_TOTAL_BYTES = "total_bytes"

        internal fun resultOf(output: Data): DownloadMoveResult? =
            output.getString(KEY_RESULT)?.let { name -> DownloadMoveResult.entries.firstOrNull { it.name == name } }

        internal fun progressOf(data: Data) = DownloadMoveProgress(
            movedFiles = data.getInt(KEY_MOVED_FILES, 0),
            totalFiles = data.getInt(KEY_TOTAL_FILES, 0),
            movedBytes = data.getLong(KEY_MOVED_BYTES, 0L),
            totalBytes = data.getLong(KEY_TOTAL_BYTES, 0L)
        )
    }
}
