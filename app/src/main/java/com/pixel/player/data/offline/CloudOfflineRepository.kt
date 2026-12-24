package com.pixel.player.data.offline

import com.pixel.player.data.navidrome.NavidromeAccountStore
import com.pixel.player.data.navidrome.NavidromeSongUri

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.worker.CloudTrackDownloadWorker
import com.pixel.player.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class OfflineDownloadStatus(val storageValue: String) {
    QUEUED("queued"),
    DOWNLOADING("downloading"),
    COMPLETE("complete"),
    FAILED("failed");

    companion object {
        fun fromStorage(value: String): OfflineDownloadStatus =
            entries.firstOrNull { it.storageValue == value } ?: FAILED
    }
}

data class OfflineDownload(
    val downloadId: String,
    val sourceUri: String,
    val status: OfflineDownloadStatus,
    val bytesDownloaded: Long,
    val totalBytes: Long?,
    val localPath: String?,
    val error: OfflineDownloadError?,
    val title: String = "",
    val provider: String = ""
) {
    val progress: Float?
        get() = totalBytes?.takeIf { it > 0L }
            ?.let { (bytesDownloaded.toDouble() / it.toDouble()).coerceIn(0.0, 1.0).toFloat() }
}

@Singleton
class CloudOfflineRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: OfflineTrackDao,
    private val workManager: dagger.Lazy<WorkManager>,
    private val navidromeAccountStore: dagger.Lazy<NavidromeAccountStore>,
    private val storage: DownloadStorage,
    @AppScope private val appScope: CoroutineScope
) {
    private val mutationMutex = Mutex()
    private val schedulingMutex = Mutex()

    fun observe(song: Song): Flow<OfflineDownload?> = observe(song.contentUriString)

    fun observe(sourceUri: String): Flow<OfflineDownload?> =
        dao.observeBySourceUri(sourceUri).map { it?.toModel() }

    /** Which of [sourceUris] are downloaded. */
    fun observeDownloaded(sourceUris: Collection<String>): Flow<Set<String>> =
        if (sourceUris.isEmpty()) {
            flowOf(emptySet())
        } else {
            combine(sourceUris.chunked(QUERY_BATCH_SIZE).map(dao::observeCompletedUris)) { batches ->
                batches.flatMapTo(HashSet<String>()) { it }
            }.distinctUntilChanged()
        }

    /** Those of [sourceUris] that are downloaded. */
    suspend fun downloadedAmong(sourceUris: Collection<String>): Set<String> = withContext(Dispatchers.IO) {
        val downloaded = dao.getCompletedUris().toHashSet()
        sourceUris.filterTo(HashSet()) { it in downloaded || canonicalSourceUri(it) in downloaded }
    }

    fun observeAll(): Flow<List<OfflineDownload>> =
        dao.observeAll().map { rows -> rows.map(OfflineTrackEntity::toModel) }

    suspend fun enqueue(song: Song) {
        enqueueAll(listOf(song))
    }

    /**
     * Queues every cloud track of [songs] and returns how many were new. Runs in the app's scope:
     * a caller that goes away stops waiting, but the whole list still gets queued.
     */
    suspend fun enqueueAll(songs: Collection<Song>): Int = appScope.async(Dispatchers.IO) {
        val queued = mutationMutex.withLock {
            var queued = 0
            var scheduledFirstBatch = false
            // Downloads start in the order of the list, so no two of them get the same time.
            var nextCreatedAt = System.currentTimeMillis()
            for (batch in downloadCandidates(songs).chunked(QUEUE_BATCH_SIZE)) {
                val existingByUri = dao.getBySourceUris(batch.map(Song::contentUriString))
                    .associateBy(OfflineTrackEntity::sourceUri)
                val now = System.currentTimeMillis()
                val attempts = batch.mapNotNull { song ->
                    val sourceUri = song.contentUriString
                    val provider = providerFor(sourceUri) ?: return@mapNotNull null
                    val existing = existingByUri[sourceUri]
                    val completedFileAvailable = existing?.localPath?.let(::File)
                        ?.let { it.isFile && it.length() > 0L } == true
                    if (!shouldStartNewAttempt(existing?.state, completedFileAvailable)) {
                        return@mapNotNull null
                    }
                    val attemptId = UUID.randomUUID().toString()
                    val partial = existing?.let { handOverPartial(it, attemptId) }
                    OfflineTrackEntity(
                        downloadId = existing?.downloadId ?: downloadId(sourceUri),
                        attemptId = attemptId,
                        songId = song.id,
                        sourceUri = sourceUri,
                        provider = provider,
                        title = song.title,
                        artist = song.displayArtist,
                        mimeType = song.mimeType,
                        localPath = null,
                        state = OfflineDownloadStatus.QUEUED.storageValue,
                        bytesDownloaded = partial?.length ?: 0L,
                        totalBytes = partial?.origin()?.totalBytes,
                        createdAt = existing?.createdAt ?: nextCreatedAt++,
                        updatedAt = now,
                        exportUri = existing?.exportUri
                    )
                }
                if (attempts.isEmpty()) continue
                dao.upsertAll(attempts)
                queued += attempts.size
                if (!scheduledFirstBatch) {
                    // The first downloads start while the rest of a long list is still being
                    // saved, and their workers keep draining the queue if the process ends here.
                    schedulePendingDownloads()
                    scheduledFirstBatch = true
                }
            }
            queued
        }
        schedulePendingDownloads()
        queued
    }.await()

    /**
     * Starts queued tracks until [MAX_ACTIVE_DOWNLOADS] are in flight or the queue is empty.
     * Queueing one WorkManager request per track let a whole library launch hundreds of
     * downloads at once, so downloads are scheduled from the queue instead. The handoff runs
     * even if the caller is cancelled so a saved queue is never left without a worker.
     *
     * Tracks that didn't fit on the device hold the queue back until they do. Those that fit by now
     * start, the others keep waiting. Returns true while any of them has to wait.
     */
    internal suspend fun schedulePendingDownloads(excludeWorkId: UUID? = null): Boolean =
        withContext(NonCancellable + Dispatchers.IO) {
            schedulingMutex.withLock {
                val activeIds = activeDownloadIds(excludeWorkId)
                requeueOrphanedDownloads(activeIds)
                val (starting, waiting) = dao.getQueuedWithError(OfflineDownloadError.NO_SPACE.code)
                    .partition { it.downloadId in activeIds }
                val pending = pendingDownloadsToSchedule(
                    queued = if (waiting.isEmpty()) {
                        dao.getQueuedDownloads(MAX_ACTIVE_DOWNLOADS + activeIds.size)
                    } else {
                        tracksThatFit(waiting, starting)
                    },
                    activeDownloadIds = activeIds,
                    maxActive = MAX_ACTIVE_DOWNLOADS
                )
                val isWaiting = waiting.isNotEmpty() && pending.size < waiting.size
                if (isWaiting) {
                    enqueueStorageCheck()
                } else {
                    CloudDownloadNotifications.dismissWaitingForSpace(context)
                }
                if (pending.isEmpty()) return@withLock isWaiting

                try {
                    workManager.get().enqueue(pending.map { attempt ->
                        downloadRequest(attempt.downloadId, attempt.attemptId, attempt.sourceUri)
                    }).await()
                } catch (error: Exception) {
                    pending.forEach { attempt ->
                        dao.updateState(
                            downloadId = attempt.downloadId,
                            attemptId = attempt.attemptId,
                            state = OfflineDownloadStatus.FAILED.storageValue,
                            bytesDownloaded = attempt.bytesDownloaded,
                            totalBytes = attempt.totalBytes,
                            localPath = null,
                            errorCode = null,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                    throw error
                }
                isWaiting
            }
        }

    /**
     * Those of the [waiting] tracks that fit on the device together, next to the ones [starting].
     * Started all at once, tracks that only fit one by one would stop each other every time.
     */
    private fun tracksThatFit(
        waiting: List<OfflineTrackEntity>,
        starting: List<OfflineTrackEntity>
    ): List<OfflineTrackEntity> {
        fun missingBytes(track: OfflineTrackEntity) = (track.totalBytes ?: 0L) - track.bytesDownloaded
        var claimed = starting.sumOf(::missingBytes)
        return waiting.filter { track ->
            val needed = claimed + missingBytes(track)
            storage.hasRoomFor(needed).also { fits -> if (fits) claimed = needed }
        }
    }

    /** Starts the waiting queue by itself after the user made room without coming back to the app. */
    private suspend fun enqueueStorageCheck() {
        workManager.get().enqueueUniqueWork(
            STORAGE_CHECK_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<CloudTrackDownloadWorker>()
                .setInitialDelay(STORAGE_CHECK_DELAY_MINUTES, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, STORAGE_CHECK_DELAY_MINUTES, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresStorageNotLow(true)
                        .build()
                )
                .build()
        ).await()
    }

    /**
     * A track shown as downloading with no worker behind it (its work was lost, for example when
     * the app's scheduled work was cleared) would never finish; it goes back into the queue.
     */
    private suspend fun requeueOrphanedDownloads(activeDownloadIds: Set<String>) {
        dao.getDownloading()
            .filter { it.downloadId !in activeDownloadIds }
            .forEach { orphan ->
                dao.updateState(
                    downloadId = orphan.downloadId,
                    attemptId = orphan.attemptId,
                    state = OfflineDownloadStatus.QUEUED.storageValue,
                    bytesDownloaded = orphan.bytesDownloaded,
                    totalBytes = orphan.totalBytes,
                    localPath = null,
                    errorCode = null,
                    updatedAt = System.currentTimeMillis()
                )
            }
    }

    /**
     * Resumes tracks left queued by an interrupted batch download and ends interrupted removals.
     * Returns true when the queue has to wait for free storage.
     */
    suspend fun resumePendingDownloads(): Boolean {
        withContext(Dispatchers.IO) { mutationMutex.withLock { deleteUnownedFiles() } }
        return schedulePendingDownloads()
    }

    private suspend fun activeDownloadIds(excludeWorkId: UUID?): Set<String> {
        val workManager = workManager.get()
        var workInfos = workManager.getWorkInfosByTagFlow(CloudTrackDownloadWorker.TAG).first()
        if (workInfos.count { it.state.isFinished } > PRUNE_FINISHED_WORK_THRESHOLD) {
            workManager.pruneWork().await()
            workInfos = workManager.getWorkInfosByTagFlow(CloudTrackDownloadWorker.TAG).first()
        }
        return workInfos
            .asSequence()
            .filter { !it.state.isFinished && it.id != excludeWorkId }
            .flatMap { it.tags.asSequence() }
            .mapNotNull(::downloadIdFromWorkName)
            .toSet()
    }

    suspend fun retry(sourceUri: String): Unit = withContext(NonCancellable + Dispatchers.IO) {
        mutationMutex.withLock {
            val existing = dao.getBySourceUri(sourceUri) ?: return@withLock
            if (existing.state != OfflineDownloadStatus.FAILED.storageValue) return@withLock

            val attemptId = UUID.randomUUID().toString()
            val partial = handOverPartial(existing, attemptId)
            dao.upsert(
                existing.copy(
                    attemptId = attemptId,
                    localPath = null,
                    state = OfflineDownloadStatus.QUEUED.storageValue,
                    bytesDownloaded = partial.length,
                    totalBytes = partial.origin()?.totalBytes,
                    updatedAt = System.currentTimeMillis(),
                    errorCode = null
                )
            )
        }
        schedulePendingDownloads()
    }

    /** Lets [attemptId] go on from what [previous] downloaded; every other file of it is deleted. */
    private fun handOverPartial(previous: OfflineTrackEntity, attemptId: String): PartialDownload {
        val partial = partialDownload(context, previous.downloadId, attemptId)
        partialDownload(context, previous.downloadId, previous.attemptId).handOverTo(partial)
        previous.localPath?.let(::File)?.delete()
        deleteAttemptFiles(context, previous.downloadId, previous.attemptId)
        return partial
    }

    suspend fun remove(song: Song) = remove(song.contentUriString)

    suspend fun remove(sourceUri: String): Unit = withContext(NonCancellable + Dispatchers.IO) {
        mutationMutex.withLock {
            val entity = dao.getBySourceUri(sourceUri) ?: return@withLock
            // Remove ownership first. Any in-flight worker update after this point is a no-op.
            if (dao.deleteBySourceUriForAttempt(sourceUri, entity.attemptId) == 0) {
                return@withLock
            }

            try {
                workManager.get().cancelAllWorkByTag(workName(entity.downloadId)).await()
            } finally {
                entity.localPath?.let(::File)?.takeIf { it.exists() }?.delete()
                deleteAttemptFiles(context, entity.downloadId, entity.attemptId)
            }
        }
        schedulePendingDownloads()
    }

    /**
     * Removes every download whose source URI [matches], finished, running or waiting, with its
     * files. The next waiting downloads start once at the end instead of after each removal.
     * Running it again finishes a removal that ended with the app's process.
     */
    suspend fun removeAll(matches: (sourceUri: String) -> Boolean): Unit = withContext(NonCancellable + Dispatchers.IO) {
        mutationMutex.withLock {
            val removed = dao.observeAll().first().filter { matches(it.sourceUri) }
            // Remove ownership first. Any in-flight worker update after this point is a no-op.
            removed.chunked(QUEUE_BATCH_SIZE).forEach { batch ->
                dao.deleteBySourceUris(batch.map(OfflineTrackEntity::sourceUri))
            }

            val removedIds = removed.mapTo(HashSet(removed.size)) { it.downloadId }
            try {
                activeDownloadIds(excludeWorkId = null).filter { it in removedIds }.forEach { downloadId ->
                    workManager.get().cancelAllWorkByTag(workName(downloadId)).await()
                }
            } finally {
                deleteUnownedFiles()
            }
        }
        schedulePendingDownloads()
    }

    /**
     * Deletes the files in the download directory that belong to no saved download: a removal
     * drops the row first, so the end of the process in between leaves the file without an owner.
     * Call with [mutationMutex] held.
     */
    private suspend fun deleteUnownedFiles() {
        // The files are listed before the rows are read: a row is always older than its files.
        val files = downloadDirectory(context).listFiles().orEmpty()
        if (files.isEmpty()) return
        val ownerIds = dao.getAllDownloadIds().toHashSet()
        files.filterNot { it.name.substringBefore('.') in ownerIds }.forEach(File::delete)
    }

    /** Called on ExoPlayer's loading thread; Room I/O is dispatched by the caller. */
    suspend fun resolveLocalUri(requestedUri: String): Uri? = withContext(Dispatchers.IO) {
        val sourceUri = canonicalSourceUri(requestedUri)
        val primary = dao.getBySourceUri(sourceUri)
        val (matchedUri, entity) = when {
            primary != null -> sourceUri to primary
            sourceUri != requestedUri -> requestedUri to (dao.getBySourceUri(requestedUri) ?: return@withContext null)
            else -> return@withContext null
        }
        if (entity.state != OfflineDownloadStatus.COMPLETE.storageValue) return@withContext null
        val file = entity.localPath?.let(::File)
        if (file?.isFile == true && file.length() > 0L) {
            Uri.fromFile(file)
        } else {
            dao.deleteBySourceUri(matchedUri)
            null
        }
    }

    /**
     * Downloads are keyed by `navidrome://<accountId>/<id>`; a legacy `navidrome://<id>` (a queue
     * saved by the single-server version) names the migrated account's song.
     */
    private fun canonicalSourceUri(sourceUri: String): String {
        val ref = NavidromeSongUri.parse(sourceUri) ?: return sourceUri
        if (ref.accountId != null) return sourceUri
        val legacyAccountId = navidromeAccountStore.get().legacyAccountId ?: return sourceUri
        return NavidromeSongUri.build(legacyAccountId, ref.songId)
    }

    companion object {
        private const val QUEUE_BATCH_SIZE = 100

        /** Below the 999 variables that SQLite allows in a statement on Android 11. */
        private const val QUERY_BATCH_SIZE = 900
        private const val STORAGE_CHECK_WORK_NAME = "cloud_download_storage_check"
        private const val STORAGE_CHECK_DELAY_MINUTES = 15L

        /** Matches WorkManager's default worker parallelism without flooding the server. */
        internal const val MAX_ACTIVE_DOWNLOADS = 4
        private const val PRUNE_FINISHED_WORK_THRESHOLD = 32
        private const val WORK_NAME_PREFIX = "cloud_track_download_"

        fun isCloudSong(song: Song): Boolean = providerFor(song.contentUriString) != null

        fun downloadCandidates(songs: Iterable<Song>): List<Song> = songs.asSequence()
            .filter { isCloudSong(it) }
            .distinctBy(Song::contentUriString)
            .toList()

        fun providerFor(sourceUri: String): String? = when (
            sourceUri.substringBefore(':', "").lowercase(Locale.ROOT)
        ) {
            "navidrome" -> "navidrome"
            "jellyfin" -> "jellyfin"
            else -> null
        }

        fun downloadId(sourceUri: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(sourceUri.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        fun workName(downloadId: String): String = "$WORK_NAME_PREFIX$downloadId"

        internal fun downloadIdFromWorkName(tag: String): String? =
            tag.takeIf { it.startsWith(WORK_NAME_PREFIX) }?.removePrefix(WORK_NAME_PREFIX)

        internal fun pendingDownloadsToSchedule(
            queued: List<OfflineTrackEntity>,
            activeDownloadIds: Set<String>,
            maxActive: Int
        ): List<OfflineTrackEntity> {
            val slots = (maxActive - activeDownloadIds.size).coerceAtLeast(0)
            if (slots == 0) return emptyList()
            return queued
                .filter { it.downloadId !in activeDownloadIds }
                .take(slots)
        }

        /**
         * Album, playlist, and selection actions can all target the same track. Preserve an
         * in-flight attempt instead of replacing it and discarding already-downloaded bytes.
         */
        internal fun shouldStartNewAttempt(
            existingState: String?,
            completedFileAvailable: Boolean
        ): Boolean = when (existingState) {
            OfflineDownloadStatus.QUEUED.storageValue,
            OfflineDownloadStatus.DOWNLOADING.storageValue -> false
            OfflineDownloadStatus.COMPLETE.storageValue -> !completedFileAvailable
            else -> true
        }

        internal fun attemptFileStem(downloadId: String, attemptId: String): String =
            "$downloadId.$attemptId"

        internal fun partialDownload(context: Context, downloadId: String, attemptId: String) =
            PartialDownload(downloadDirectory(context), attemptFileStem(downloadId, attemptId))

        internal fun deleteAttemptFiles(context: Context, downloadId: String, attemptId: String) {
            val prefix = "${attemptFileStem(downloadId, attemptId)}."
            downloadDirectory(context).listFiles()
                ?.asSequence()
                ?.filter { it.name.startsWith(prefix) }
                ?.forEach(File::delete)
        }

        fun downloadDirectory(context: Context): File =
            File(context.filesDir, "cloud_downloads").apply { mkdirs() }
    }

    private fun downloadRequest(
        downloadId: String,
        attemptId: String,
        sourceUri: String
    ) = OneTimeWorkRequestBuilder<CloudTrackDownloadWorker>()
        // No storage-not-low constraint: while the system reports low storage it held every
        // download back without telling anyone, so the queue looked stuck. The worker checks for
        // room itself and says so when there is none.
        .setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        )
        .setInputData(
            workDataOf(
                CloudTrackDownloadWorker.KEY_DOWNLOAD_ID to downloadId,
                CloudTrackDownloadWorker.KEY_ATTEMPT_ID to attemptId,
                CloudTrackDownloadWorker.KEY_SOURCE_URI to sourceUri
            )
        )
        .addTag(CloudTrackDownloadWorker.TAG)
        .addTag(workName(downloadId))
        .build()
}

private fun OfflineTrackEntity.toModel() = OfflineDownload(
    downloadId = downloadId,
    sourceUri = sourceUri,
    status = OfflineDownloadStatus.fromStorage(state),
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    localPath = localPath,
    error = OfflineDownloadError.fromCode(errorCode),
    title = title,
    provider = provider
)
