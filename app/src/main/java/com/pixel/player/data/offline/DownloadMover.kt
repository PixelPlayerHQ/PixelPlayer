package com.pixel.player.data.offline

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.worker.DownloadMoveWorker
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import timber.log.Timber

data class DownloadMoveProgress(
    val movedFiles: Int = 0,
    val totalFiles: Int = 0,
    val movedBytes: Long = 0L,
    val totalBytes: Long = 0L
) {
    val fraction: Float?
        get() = totalBytes.takeIf { it > 0L }
            ?.let { (movedBytes.toDouble() / it).coerceIn(0.0, 1.0).toFloat() }
}

enum class DownloadMoveResult {
    FINISHED,
    NO_SPACE,
    LOCATION_UNAVAILABLE,

    /** Some files could not be copied. They play from where they are. */
    FAILED
}

sealed interface DownloadMoveState {
    data class Running(val progress: DownloadMoveProgress) : DownloadMoveState

    /** @property result how the last move ended, null when there was none or it was stopped. */
    data class Idle(val result: DownloadMoveResult?) : DownloadMoveState
}

/**
 * Moves finished downloads to the chosen location, one file after the other. A file is copied and
 * written out before the database names the copy, and only then the original is deleted. So a move
 * that is cut short at any point leaves every download playable, and the next one does the rest.
 */
@Singleton
class DownloadMover @Inject constructor(
    private val dao: OfflineTrackDao,
    private val locations: DownloadLocations,
    private val storage: DownloadStorage,
    private val repository: CloudOfflineRepository,
    private val workManager: dagger.Lazy<WorkManager>
) {
    val state: Flow<DownloadMoveState> = flow {
        emitAll(
            workManager.get().getWorkInfosForUniqueWorkFlow(WORK_NAME).map { infos ->
                val info = infos.firstOrNull()
                when {
                    info == null || info.state == WorkInfo.State.CANCELLED -> DownloadMoveState.Idle(null)
                    info.state.isFinished -> DownloadMoveState.Idle(DownloadMoveWorker.resultOf(info.outputData))
                    else -> DownloadMoveState.Running(DownloadMoveWorker.progressOf(info.progress))
                }
            }
        )
    }.distinctUntilChanged()

    fun start() {
        workManager.get().enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<DownloadMoveWorker>().build()
        )
    }

    /** Stops after the bytes being written. What was moved stays where it is. */
    fun stop() {
        workManager.get().cancelUniqueWork(WORK_NAME)
    }

    /** Moves every download that is not in the chosen location and can be read. */
    internal suspend fun moveAll(
        onProgress: suspend (DownloadMoveProgress) -> Unit
    ): DownloadMoveResult = withContext(Dispatchers.IO) {
        val target = locations.target() ?: return@withContext DownloadMoveResult.LOCATION_UNAVAILABLE
        val failedIds = HashSet<String>()
        var progress = DownloadMoveProgress()
        while (true) {
            val batch = dao.getComplete().filter { track ->
                val file = track.localPath?.let(::File)
                track.downloadId !in failedIds && file != null && file.parentFile != target && file.isFile
            }
            // A download that was running when the location changed ends in the old one, so look again.
            if (batch.isEmpty()) break
            progress = progress.copy(
                totalFiles = progress.movedFiles + batch.size,
                totalBytes = progress.movedBytes + batch.sumOf { File(it.localPath!!).length() }
            )
            onProgress(progress)
            for (track in batch) {
                val source = File(track.localPath!!)
                val size = source.length()
                if (!storage.claim(CLAIM_ID, size, target)) return@withContext endWithoutRoom(target)
                try {
                    val start = progress
                    move(track, source, target) { copied ->
                        onProgress(start.copy(movedBytes = start.movedBytes + copied))
                    }
                } catch (error: IOException) {
                    when {
                        locations.target() != target -> return@withContext DownloadMoveResult.LOCATION_UNAVAILABLE
                        storage.isFull(target) -> return@withContext DownloadMoveResult.NO_SPACE
                        // Otherwise the file went with its volume or was removed.
                        source.isFile -> Timber.w(error, "Could not move a download")
                    }
                    failedIds += track.downloadId
                } finally {
                    storage.release(CLAIM_ID)
                }
                progress = progress.copy(movedFiles = progress.movedFiles + 1, movedBytes = progress.movedBytes + size)
                onProgress(progress)
            }
        }
        if (failedIds.isEmpty()) DownloadMoveResult.FINISHED else DownloadMoveResult.FAILED
    }

    /** A volume that was just taken out has no free space either. */
    private suspend fun endWithoutRoom(target: File): DownloadMoveResult =
        if (locations.target() == target) DownloadMoveResult.NO_SPACE else DownloadMoveResult.LOCATION_UNAVAILABLE

    private suspend fun move(
        track: OfflineTrackEntity,
        source: File,
        target: File,
        onCopied: suspend (Long) -> Unit
    ) {
        val copy = File(target, source.name + COPY_SUFFIX)
        try {
            repository.setFileBeingCopied(copy)
            copyDurably(source, copy, onCopied)
            withContext(NonCancellable) { repository.relocate(track, copy, File(target, source.name)) }
        } finally {
            withContext(NonCancellable) {
                copy.delete()
                repository.setFileBeingCopied(null)
            }
        }
    }

    private suspend fun copyDurably(source: File, copy: File, onCopied: suspend (Long) -> Unit) {
        val size = source.length()
        var copied = 0L
        source.inputStream().use { input ->
            FileOutputStream(copy).use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    copied += count
                    onCopied(copied)
                }
                // The original goes next, so the copy has to be on the volume and not only in memory.
                output.fd.sync()
            }
        }
        if (copied != size) throw IOException("Copied $copied of $size bytes")
        // The waveform made from the file is kept under its date.
        copy.setLastModified(source.lastModified())
    }

    private companion object {
        const val WORK_NAME = "cloud_download_move"
        const val CLAIM_ID = "move"
        const val COPY_SUFFIX = ".moving"
        const val BUFFER_BYTES = 256 * 1024
    }
}
