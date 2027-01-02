package com.pixel.player.data.offline

import com.pixel.player.data.navidrome.NavidromeAccountStore
import com.pixel.player.data.navidrome.NavidromeSongUri

import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.pixel.player.data.database.OfflineFileOwner
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.DownloadPreferencesRepository
import com.pixel.player.data.worker.CloudTrackDownloadWorker
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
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
    val provider: String = "",
    /** Queued, but the user has paused the queue. */
    val isPaused: Boolean = false,
    /** False for a finished download on a volume that is not connected; the song is streamed then. */
    val isAvailable: Boolean = true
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
    private val youTubeLibrary: dagger.Lazy<YouTubeLibrary>,
    private val preferences: DownloadPreferencesRepository,
    private val locations: DownloadLocations,
    private val storage: DownloadStorage,
    @AppScope private val appScope: CoroutineScope
) {
    private val mutationMutex = Mutex()
    private val schedulingMutex = Mutex()

    /** The copy that [DownloadMover] writes at the moment. Set with [mutationMutex] held. */
    private var fileBeingCopied: File? = null

    /** The user has paused the queue, also when nothing is in it. */
    val isPaused: Flow<Boolean> = preferences.isPaused

    fun observe(song: Song): Flow<OfflineDownload?> = observe(song.contentUriString)

    fun observe(sourceUri: String): Flow<OfflineDownload?> =
        combine(dao.observeBySourceUri(sourceUri), isPaused, locations.connected) { row, paused, connected ->
            row?.toModel(paused, connected)
        }.distinctUntilChanged()

    /** Which of [sourceUris] are downloaded, also to a volume that is not connected. */
    fun observeDownloaded(sourceUris: Collection<String>): Flow<Set<String>> =
        if (sourceUris.isEmpty()) {
            flowOf(emptySet())
        } else {
            combine(sourceUris.chunked(QUERY_BATCH_SIZE).map(dao::observeCompletedUris)) { batches ->
                batches.flatMapTo(HashSet<String>()) { it }
            }.distinctUntilChanged()
        }

    /** Those of [sourceUris] that are downloaded and play without a server now. */
    suspend fun downloadedAmong(sourceUris: Collection<String>): Set<String> = withContext(Dispatchers.IO) {
        val connected = locations.connectedNow()
        val downloaded = dao.getComplete()
            .filter { track -> track.localPath?.let(connected::isOnMissingVolume) == false }
            .mapTo(HashSet(), OfflineTrackEntity::sourceUri)
        sourceUris.filterTo(HashSet()) { it in downloaded || canonicalSourceUri(it) in downloaded }
    }

    fun observeAll(): Flow<List<OfflineDownload>> =
        combine(dao.observeAll(), isPaused, locations.connected) { rows, paused, connected ->
            rows.map { it.toModel(paused, connected) }
        }

    suspend fun enqueue(song: Song) {
        enqueueAll(listOf(song))
    }

    /**
     * Queues every cloud track of [songs] and returns how many were new. Runs in the app's scope:
     * a caller that goes away stops waiting, but the whole list still gets queued. Downloading a
     * song from YouTube Music takes it into the library.
     */
    suspend fun enqueueAll(songs: Collection<Song>): Int = appScope.async(Dispatchers.IO) {
        if (songs.any { YouTubeIds.isSongUri(it.contentUriString) }) youTubeLibrary.get().save(songs)
        val queued = mutationMutex.withLock {
            var queued = 0
            var scheduledFirstBatch = false
            var replacesAttempts = false
            val target = locations.target()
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
                    val completedFileAvailable = existing?.localPath?.let(::isKept) == true
                    if (!shouldStartNewAttempt(existing?.state, completedFileAvailable)) {
                        return@mapNotNull null
                    }
                    val attemptId = UUID.randomUUID().toString()
                    val partial = existing?.let {
                        replacesAttempts = true
                        handOverPartial(it, attemptId, target)
                    }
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
            if (replacesAttempts) deleteUnownedFiles()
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
     * start, the others keep waiting. Returns true while any of them has to wait, or all of them for
     * a volume that is not connected. Nothing starts while the user has paused the queue.
     */
    internal suspend fun schedulePendingDownloads(excludeWorkId: UUID? = null): Boolean =
        withContext(NonCancellable + Dispatchers.IO) {
            schedulingMutex.withLock {
                cancelWaitingForInternet()
                val activeIds = activeDownloadIds(excludeWorkId)
                requeueOrphanedDownloads(activeIds)
                val target = locations.target()
                val paused = isPaused.first()
                if (paused || target == null) {
                    CloudDownloadNotifications.dismissWaitingForSpace(context)
                    val waitsForVolume = !paused && dao.getQueuedDownloads(1).isNotEmpty()
                    if (waitsForVolume) enqueueStorageCheck(isLowOnSpace = false)
                    return@withLock waitsForVolume
                }
                val (starting, waiting) = dao.getQueuedWithError(OfflineDownloadError.NO_SPACE.code)
                    .partition { it.downloadId in activeIds }
                val pending = pendingDownloadsToSchedule(
                    queued = if (waiting.isEmpty()) {
                        dao.getQueuedDownloads(MAX_ACTIVE_DOWNLOADS + activeIds.size)
                    } else {
                        tracksThatFit(waiting, starting, target)
                    },
                    activeDownloadIds = activeIds,
                    maxActive = MAX_ACTIVE_DOWNLOADS
                )
                val isWaiting = waiting.isNotEmpty() && pending.size < waiting.size
                if (isWaiting) {
                    enqueueStorageCheck(isLowOnSpace = preferences.volumeId.first() == null)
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
     * Tries a download again later whose server could not be reached yet. It gets new work,
     * because WorkManager would count the wait as a run: [spentRuns] are the runs that ended for
     * another reason, [waits] the waits in a row, each longer than the one before.
     */
    internal suspend fun scheduleAfterWait(
        downloadId: String,
        attemptId: String,
        sourceUri: String,
        spentRuns: Int,
        waits: Int
    ): Unit = withContext(NonCancellable + Dispatchers.IO) {
        schedulingMutex.withLock {
            // It is in the queue and starts when the user resumes that.
            if (isPaused.first()) return@withLock
            workManager.get()
                .enqueue(listOf(downloadRequest(downloadId, attemptId, sourceUri, spentRuns, waits)))
                .await()
        }
    }

    /**
     * Those of the [waiting] tracks that fit into [target] together, next to the ones [starting].
     * Started all at once, tracks that only fit one by one would stop each other every time.
     */
    private fun tracksThatFit(
        waiting: List<OfflineTrackEntity>,
        starting: List<OfflineTrackEntity>,
        target: File
    ): List<OfflineTrackEntity> {
        fun missingBytes(track: OfflineTrackEntity) = (track.totalBytes ?: 0L) - track.bytesDownloaded
        var claimed = starting.sumOf(::missingBytes)
        return waiting.filter { track ->
            val needed = claimed + missingBytes(track)
            storage.hasRoomFor(needed, target).also { fits -> if (fits) claimed = needed }
        }
    }

    /**
     * Starts the waiting queue by itself after the user made room or connected the volume without
     * coming back to the app. [isLowOnSpace] is about the internal storage, the only one that
     * Android watches.
     */
    private suspend fun enqueueStorageCheck(isLowOnSpace: Boolean) {
        workManager.get().enqueueUniqueWork(
            STORAGE_CHECK_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<CloudTrackDownloadWorker>()
                .setInitialDelay(STORAGE_CHECK_DELAY_MINUTES, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, STORAGE_CHECK_DELAY_MINUTES, TimeUnit.MINUTES)
                .setConstraints(
                    onAnyNetwork()
                        .setRequiresStorageNotLow(isLowOnSpace)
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
            .forEach { dao.requeueDownloading(it.downloadId, it.attemptId, updatedAt = System.currentTimeMillis()) }
    }

    /**
     * Resumes tracks left queued by an interrupted batch download and ends interrupted removals.
     * Returns true when the queue has to wait for free storage or for the chosen volume.
     */
    suspend fun resumePendingDownloads(): Boolean {
        withContext(Dispatchers.IO) { mutationMutex.withLock { deleteUnownedFiles() } }
        return schedulePendingDownloads()
    }

    /**
     * Earlier versions let downloads wait for a network with internet access. Such work keeps that
     * condition and its place among the running downloads, so it is cancelled and scheduled anew.
     */
    private suspend fun cancelWaitingForInternet() {
        val workManager = workManager.get()
        workManager.getWorkInfosByTagFlow(CloudTrackDownloadWorker.TAG).first()
            .filter {
                it.state == WorkInfo.State.ENQUEUED && it.constraints.requiredNetworkType == NetworkType.CONNECTED
            }
            .forEach { workManager.cancelWorkById(it.id).await() }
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

            dao.upsert(newAttempt(existing, locations.target()))
            deleteUnownedFiles()
        }
        schedulePendingDownloads()
    }

    /** Puts every failed download back into the queue. While the queue is paused, they wait in it. */
    suspend fun retryAllFailed(): Unit = withContext(NonCancellable + Dispatchers.IO) {
        mutationMutex.withLock {
            val target = locations.target()
            val failed = dao.getFailed()
            failed.chunked(QUEUE_BATCH_SIZE).forEach { batch -> dao.upsertAll(batch.map { newAttempt(it, target) }) }
            if (failed.isNotEmpty()) deleteUnownedFiles()
        }
        schedulePendingDownloads()
    }

    private fun newAttempt(failed: OfflineTrackEntity, target: File?): OfflineTrackEntity {
        val attemptId = UUID.randomUUID().toString()
        val partial = handOverPartial(failed, attemptId, target)
        return failed.copy(
            attemptId = attemptId,
            localPath = null,
            state = OfflineDownloadStatus.QUEUED.storageValue,
            bytesDownloaded = partial?.length ?: 0L,
            totalBytes = partial?.origin()?.totalBytes,
            updatedAt = System.currentTimeMillis(),
            errorCode = null
        )
    }

    /**
     * Lets [attemptId] go on from what [previous] downloaded to [target]. Every other file of
     * [previous] has no owner once the new attempt is saved, see [deleteUnownedFiles].
     */
    private fun handOverPartial(previous: OfflineTrackEntity, attemptId: String, target: File?): PartialDownload? {
        if (target == null) return null
        val partial = partialDownload(target, previous.downloadId, attemptId)
        partialDownload(target, previous.downloadId, previous.attemptId).handOverTo(partial)
        return partial
    }

    /**
     * Stops the queue, also across restarts of the app, until [resumeAll]. Running downloads keep
     * what they have and go on from there. New ones can still be added.
     */
    suspend fun pauseAll(): Unit = withContext(NonCancellable + Dispatchers.IO) {
        // Saved first: if the process ends in between, a run that Android starts again sees it.
        preferences.setPaused(true)
        schedulingMutex.withLock {
            workManager.get().cancelAllWorkByTag(CloudTrackDownloadWorker.TAG).await()
            requeueOrphanedDownloads(activeDownloadIds(excludeWorkId = null))
            CloudDownloadNotifications.dismissWaitingForSpace(context)
        }
    }

    suspend fun resumeAll(): Unit = withContext(NonCancellable + Dispatchers.IO) {
        preferences.setPaused(false)
        schedulePendingDownloads()
    }

    /** Takes every waiting download out of the queue. Running ones go on. */
    suspend fun cancelQueued() = removeWhere(
        matches = { it.state == OfflineDownloadStatus.QUEUED.storageValue },
        // One that has started since the queue was read goes on.
        delete = dao::deleteQueued
    )

    /**
     * Saves new downloads to the volume with this id, or to the internal storage. Finished ones
     * stay where they are until [DownloadMover] moves them, and a running one ends where it began.
     */
    suspend fun chooseLocation(volumeId: String?): Unit = withContext(NonCancellable + Dispatchers.IO) {
        preferences.setVolumeId(volumeId)
        resumePendingDownloads()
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
                deleteAttemptFiles(locations.connectedNow().directories, entity.downloadId, entity.attemptId)
            }
        }
        schedulePendingDownloads()
    }

    /**
     * Removes every download whose source URI [matches], finished, running or waiting, with its
     * files. The next waiting downloads start once at the end instead of after each removal.
     * Running it again finishes a removal that ended with the app's process.
     */
    suspend fun removeAll(matches: (sourceUri: String) -> Boolean) =
        removeWhere(matches = { matches(it.sourceUri) }, delete = dao::deleteBySourceUris)

    private suspend fun removeWhere(
        matches: (OfflineTrackEntity) -> Boolean,
        delete: suspend (sourceUris: List<String>) -> Unit
    ): Unit = withContext(NonCancellable + Dispatchers.IO) {
        mutationMutex.withLock {
            val removed = dao.observeAll().first().filter(matches)
            // Remove ownership first. Any in-flight worker update after this point is a no-op.
            removed.chunked(QUEUE_BATCH_SIZE).forEach { batch ->
                delete(batch.map(OfflineTrackEntity::sourceUri))
            }

            val removedIds = removed.mapTo(HashSet(removed.size)) { it.downloadId }
            dao.getFileOwners().forEach { removedIds -= it.downloadId }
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
     * Deletes the files in the connected download directories that belong to no saved download. A
     * removal and a move change the row first, so the end of the process in between leaves a file
     * without an owner; so does a new attempt or location for what was only partly downloaded. Files
     * on a volume that is not connected wait for its return. Call with [mutationMutex] held.
     */
    private suspend fun deleteUnownedFiles() {
        // The files are listed before the rows are read: a row is always older than its files.
        val files = locations.connectedNow().directories.flatMap { it.listFiles().orEmpty().asList() }
        if (files.isEmpty()) return
        val target = locations.target()
        val owners = dao.getFileOwners().associateBy(OfflineFileOwner::downloadId)
        files.forEach { file ->
            val owner = owners[file.name.substringBefore('.')]
            if (file != fileBeingCopied && (owner == null || !owner.needs(file, target))) file.delete()
        }
    }

    private fun OfflineFileOwner.needs(file: File, target: File?): Boolean = when (state) {
        OfflineDownloadStatus.COMPLETE.storageValue -> {
            val saved = localPath?.let(::File)
            // The only copy left is never deleted, wherever it is.
            saved != null && (saved == file || (saved.name == file.name && !saved.hasContent()))
        }
        // Ends in the location it began in.
        OfflineDownloadStatus.DOWNLOADING.storageValue -> isOfAttempt(file)
        else -> isOfAttempt(file) && (target == null || file.parentFile == target)
    }

    private fun OfflineFileOwner.isOfAttempt(file: File): Boolean =
        file.name.startsWith("${attemptFileStem(downloadId, attemptId)}.")

    internal suspend fun setFileBeingCopied(file: File?): Unit = mutationMutex.withLock { fileBeingCopied = file }

    /**
     * Lets the finished download [track] play from [target], which becomes the complete [copy] of
     * its file, and deletes the original. Does nothing when the download was removed or started
     * again since the copy began.
     */
    internal suspend fun relocate(track: OfflineTrackEntity, copy: File, target: File): Unit = mutationMutex.withLock {
        val source = track.localPath ?: return@withLock
        val current = dao.getByDownloadId(track.downloadId)
        if (current == null || current.attemptId != track.attemptId || current.localPath != source) return@withLock
        if (!copy.renameTo(target)) throw IOException("The copy could not be renamed")
        if (dao.updateLocalPath(track.downloadId, source, target.path) == 0) target.delete() else File(source).delete()
    }

    /**
     * Whether the finished download at [path] is still there. On a volume that was taken out it
     * is: it plays again once the volume returns.
     */
    private fun isKept(path: String): Boolean {
        if (File(path).hasContent()) return true
        // Asked after the file was missed, so a volume that just goes doesn't count as connected.
        val connected = locations.connectedNow()
        return connected.isOnMissingVolume(path) || connected.find(path) != null
    }

    /** Called on ExoPlayer's loading thread; Room I/O is dispatched by the caller. */
    suspend fun resolveLocalUri(requestedUri: String): Uri? =
        withContext(Dispatchers.IO) { findLocalFile(requestedUri)?.let(Uri::fromFile) }

    private suspend fun findLocalFile(requestedUri: String): File? {
        val sourceUri = canonicalSourceUri(requestedUri)
        while (true) {
            val entity = dao.getBySourceUri(sourceUri)
                ?: (if (sourceUri != requestedUri) dao.getBySourceUri(requestedUri) else null)
                ?: return null
            if (entity.state != OfflineDownloadStatus.COMPLETE.storageValue) return null
            val path = entity.localPath
            if (path != null) {
                val savedFile = File(path)
                if (savedFile.hasContent()) return savedFile
                val connected = locations.connectedNow()
                connected.find(path)?.let { return it }
                // Taken out, not deleted: the song is streamed until the volume is back.
                if (connected.isOnMissingVolume(path)) return null
            }
            // If the row has changed, the file was moved since: possibly to a card that is out by
            // now, where it is the only copy. Then look again with the new path.
            if (dao.deleteMissing(entity.downloadId, entity.attemptId, path) != 0) return null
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

        /** Not the name of earlier versions, whose check waits for internet access and would be kept. */
        private const val STORAGE_CHECK_WORK_NAME = "cloud_download_queue_check"
        private const val STORAGE_CHECK_DELAY_MINUTES = 15L

        /** Matches WorkManager's default worker parallelism without flooding the server. */
        internal const val MAX_ACTIVE_DOWNLOADS = 4
        private const val PRUNE_FINISHED_WORK_THRESHOLD = 32
        private const val WORK_NAME_PREFIX = "cloud_track_download_"

        /**
         * Work that waits for a network, with or without internet access: the server may be in the
         * same Wi-Fi. [NetworkType.CONNECTED] asks for a network on which Android could reach the
         * internet. It also allows a VPN and a restricted network, which a request leaves out
         * unless told otherwise.
         */
        internal fun onAnyNetwork(): Constraints.Builder = Constraints.Builder().setRequiredNetworkRequest(
            NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                .build(),
            // Only for Android versions before 9.
            NetworkType.CONNECTED
        )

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
            YouTubeIds.SCHEME -> YouTubeIds.SCHEME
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

        /** Half a minute, doubled with every further wait up to about an hour. */
        internal fun waitSeconds(waits: Int): Long = if (waits == 0) 0L else 30L shl (waits - 1).coerceAtMost(7)

        internal fun attemptFileStem(downloadId: String, attemptId: String): String =
            "$downloadId.$attemptId"

        internal fun partialDownload(directory: File, downloadId: String, attemptId: String) =
            PartialDownload(directory, attemptFileStem(downloadId, attemptId))

        internal fun deleteAttemptFiles(directories: List<File>, downloadId: String, attemptId: String) {
            val prefix = "${attemptFileStem(downloadId, attemptId)}."
            directories.forEach { directory ->
                directory.listFiles { file -> file.name.startsWith(prefix) }?.forEach(File::delete)
            }
        }
    }

    private fun downloadRequest(
        downloadId: String,
        attemptId: String,
        sourceUri: String,
        spentRuns: Int = 0,
        waits: Int = 0
    ) = OneTimeWorkRequestBuilder<CloudTrackDownloadWorker>()
        // No storage-not-low constraint: while the system reports low storage it held every
        // download back without telling anyone, so the queue looked stuck. The worker checks for
        // room itself and says so when there is none.
        .setConstraints(
            onAnyNetwork().build()
        )
        .setInputData(
            workDataOf(
                CloudTrackDownloadWorker.KEY_DOWNLOAD_ID to downloadId,
                CloudTrackDownloadWorker.KEY_ATTEMPT_ID to attemptId,
                CloudTrackDownloadWorker.KEY_SOURCE_URI to sourceUri,
                CloudTrackDownloadWorker.KEY_SPENT_RUNS to spentRuns,
                CloudTrackDownloadWorker.KEY_WAITS to waits
            )
        )
        .setInitialDelay(waitSeconds(waits), TimeUnit.SECONDS)
        .addTag(CloudTrackDownloadWorker.TAG)
        .addTag(workName(downloadId))
        .build()
}

private fun OfflineTrackEntity.toModel(paused: Boolean, connected: DownloadDirectories) = OfflineDownload(
    downloadId = downloadId,
    sourceUri = sourceUri,
    status = OfflineDownloadStatus.fromStorage(state),
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    localPath = localPath,
    error = OfflineDownloadError.fromCode(errorCode),
    title = title,
    provider = provider,
    isPaused = paused && state == OfflineDownloadStatus.QUEUED.storageValue,
    isAvailable = localPath == null || !connected.isOnMissingVolume(localPath)
)

private fun File.hasContent(): Boolean = isFile && length() > 0L
