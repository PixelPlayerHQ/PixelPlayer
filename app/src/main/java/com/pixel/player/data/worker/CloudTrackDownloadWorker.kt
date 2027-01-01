package com.pixel.player.data.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.pixel.player.R
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.navidrome.playback.NavidromeStreamProfileSelector
import com.pixel.player.data.offline.CloudDownloadExports
import com.pixel.player.data.offline.CloudDownloadNotifications
import com.pixel.player.data.offline.CloudExportResult
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.offline.DownloadLocations
import com.pixel.player.data.offline.DownloadStorage
import com.pixel.player.data.offline.OfflineDownloadError
import com.pixel.player.data.offline.OfflineDownloadException
import com.pixel.player.data.offline.OfflineDownloadStatus
import com.pixel.player.data.offline.PartialDownload
import com.pixel.player.data.stream.CloudStreamSecurity
import com.pixel.player.data.stream.UnsafeStreamException
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.playback.YouTubeStreamResolver
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import timber.log.Timber

/**
 * Downloads one track of the queue in [CloudOfflineRepository], then starts the next ones. A run
 * that ends early keeps what it has, and the next one asks the server for the rest. Without a
 * track in its input it only checks whether a queue waiting for its storage can go on.
 */
@HiltWorker
class CloudTrackDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val dao: OfflineTrackDao,
    private val musicDao: MusicDao,
    private val navidromeAccounts: NavidromeAccounts,
    private val navidromeStreamProfileSelector: NavidromeStreamProfileSelector,
    private val jellyfinRepository: JellyfinRepository,
    private val youTubeStreamResolver: dagger.Lazy<YouTubeStreamResolver>,
    private val exports: CloudDownloadExports,
    private val cloudOfflineRepository: CloudOfflineRepository,
    private val locations: DownloadLocations,
    private val storage: DownloadStorage,
    baseOkHttpClient: OkHttpClient
) : CoroutineWorker(appContext, workerParams) {
    // Redirects are followed hop by hop in CloudStreamSecurity.executeSafeStreamCall.
    private val client = baseOkHttpClient.newBuilder()
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(CloudStreamSecurity.createSafeStreamDns(baseOkHttpClient.dns))
        .build()

    /** Size of the whole track, once the server has told it. */
    private var totalBytes: Long? = null

    /** Where this run took over an earlier one, null while it starts from the beginning. */
    private var resumedFrom: Long? = null

    /** What this run has downloaded. */
    private var receivedBytes = 0L

    /** Runs of this download so far, without those that only waited for a connection. */
    private val spentRuns get() = inputData.getInt(KEY_SPENT_RUNS, 0) + runAttemptCount

    private val startedAtNanos = System.nanoTime()
    private var publishedAtNanos: Long? = null
    private var inForeground = false
    private var foregroundRefused = false
    private var shownPercent: Int? = null

    override suspend fun doWork(): Result {
        val downloadId = inputData.getString(KEY_DOWNLOAD_ID)
            ?: return if (startQueuedDownloads()) Result.retry() else Result.success()
        val result = storage.withTrack(downloadId) { download(downloadId) }
        // Retry reschedules the same track; filling its slot now would over-subscribe the queue.
        if (result != Result.retry()) startQueuedDownloads()
        return result
    }

    /** Returns true while the queue has to wait for free storage or for the chosen volume. */
    private suspend fun startQueuedDownloads(): Boolean = try {
        cloudOfflineRepository.schedulePendingDownloads(excludeWorkId = id)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Timber.tag(TAG).w(error, "Could not start the next queued download")
        false
    }

    private suspend fun download(downloadId: String): Result = withContext(Dispatchers.IO) {
        val attemptId = inputData.getString(KEY_ATTEMPT_ID)
            ?: return@withContext Result.failure()
        val sourceUri = inputData.getString(KEY_SOURCE_URI)
            ?: return@withContext Result.failure()
        val entity = dao.getByDownloadId(downloadId)
            ?: return@withContext Result.success()
        if (entity.attemptId != attemptId || entity.sourceUri != sourceUri) {
            return@withContext Result.success()
        }
        if (entity.state == OfflineDownloadStatus.COMPLETE.storageValue) {
            val file = entity.localPath?.let(::File)
            if (file != null && file.isFile && file.length() > 0L) finishExport(entity)
            return@withContext Result.success()
        }

        // Android starts running work again after the process ended, also if the user paused it since.
        if (cloudOfflineRepository.isPaused.first()) return@withContext Result.success()
        // The queue waits for the volume; a download of its own would only fail.
        val directory = locations.target() ?: return@withContext Result.success()

        val partial = CloudOfflineRepository.partialDownload(directory, downloadId, attemptId)
        val origin = partial.origin()
        if (!update(
                entity,
                OfflineDownloadStatus.DOWNLOADING,
                bytes = if (origin != null) partial.length else 0L,
                total = origin?.totalBytes
            )
        ) return@withContext Result.success()

        var completedFile: File? = null
        val result = try {
            if (spentRuns > MAX_RESTARTS && origin == null) {
                throw OfflineDownloadException(OfflineDownloadError.INTERRUPTED, "Stopped $spentRuns times")
            }
            val audio = fetchAudio(entity, resolveSource(sourceUri), partial, directory)
            ensureActive()
            withContext(NonCancellable) {
                val file = directory.resolve(
                    "${CloudOfflineRepository.attemptFileStem(downloadId, attemptId)}." +
                        extensionFor(audio.contentType, entity.mimeType)
                )
                partial.moveTo(file)
                val updated = update(
                    entity,
                    OfflineDownloadStatus.COMPLETE,
                    bytes = audio.bytes,
                    total = audio.bytes,
                    localPath = file.absolutePath
                )
                if (updated) completedFile = file else file.delete()
            }
            Result.success()
        } catch (_: StaleDownloadAttemptException) {
            deleteFiles(entity)
            Result.success()
        } catch (error: Throwable) {
            // A stopped run can also surface as the failure of the request it cancelled.
            if (error is CancellationException || !isActive) {
                if (completedFile == null) {
                    withContext(NonCancellable) {
                        leaveUnfinished(entity, partial, OfflineDownloadStatus.QUEUED, error = null)
                    }
                }
                ensureActive()
                throw error
            }
            Timber.tag(TAG).w(error, "Cloud track download failed for %s", sourceUri)
            val failure = failureOf(error, directory)
            endFailedRun(entity, partial, if (isAnsweredByLoginPage(failure)) connectionLost() else failure)
        } finally {
            storage.release(downloadId)
        }
        if (completedFile != null) {
            cacheCover(entity)
            finishExport(entity)
        }
        result
    }

    /** Offline, the player and the notification can only show a cover that is on disk. */
    private suspend fun cacheCover(entity: OfflineTrackEntity) {
        val coverUri = musicDao.getAlbumArtUriByContentUri(entity.sourceUri) ?: return
        // A cover that can't be loaded comes back as an error result.
        applicationContext.imageLoader.execute(
            ImageRequest.Builder(applicationContext)
                .data(coverUri)
                .size(COVER_SIZE_PX)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
        )
    }

    /** Downloads what [partial] still lacks, or everything when the server can't go on from there. */
    private suspend fun fetchAudio(
        entity: OfflineTrackEntity,
        source: DownloadSource,
        partial: PartialDownload,
        directory: File,
        origin: PartialDownload.Origin? = partial.origin()?.takeIf { it.variant == source.variant }
    ): DownloadedAudio {
        val answer = request(entity, source, partial, directory, origin)
        return when {
            answer == null -> fetchAudio(entity, source, partial, directory, origin = null)
            answer.isComplete -> answer
            partial.origin() == null -> throw IOException("The next piece can't be told from another file")
            else -> fetchAudio(entity, source, partial, directory)
        }
    }

    /** One request of [fetchAudio]; null when the server can't go on from [origin]. */
    private suspend fun request(
        entity: OfflineTrackEntity,
        source: DownloadSource,
        partial: PartialDownload,
        directory: File,
        origin: PartialDownload.Origin?
    ): DownloadedAudio? {
        source.ensureAllowed()
        val length = partial.length
        val request = Request.Builder().url(source.url)
            // Compressed bytes would not match the length and the positions of the file.
            .header("Accept-Encoding", "identity")
        source.headers.forEach { (name, value) -> request.header(name, value) }
        val start = if (origin != null) length else 0L
        val range = source.rangeFrom?.invoke(start) ?: "bytes=$start-".takeIf { origin != null }
        range?.let { request.header("Range", it) }
        origin?.let { request.header("If-Range", it.validator) }

        return CloudStreamSecurity.executeSafeStreamCall(
            client = client,
            initialRequest = request.build(),
            allowedHostSuffixes = setOfNotNull(source.allowedHost?.toHttpUrlOrNull()?.host),
            allowHttpForAllowedHosts = true
        ) { response ->
            val continues = origin != null && origin.isContinuedBy(response, length)
            // A part that doesn't belong to the file, or a file that ends sooner by now.
            if (origin != null && !continues && (response.code == 206 || response.code == 416)) {
                null
            } else {
                receive(entity, partial, directory, response, continued = origin.takeIf { continues }, source)
            }
        }
    }

    private suspend fun receive(
        entity: OfflineTrackEntity,
        partial: PartialDownload,
        directory: File,
        response: Response,
        continued: PartialDownload.Origin?,
        source: DownloadSource
    ): DownloadedAudio {
        if (response.code == 403 && source.onRefused != null) {
            source.onRefused()
            throw OfflineDownloadException(OfflineDownloadError.SERVER, "The address was refused", canRetry = true)
        }
        if (!response.isSuccessful) throw OfflineDownloadException.forHttpStatus(response.code)
        val contentType = response.header("Content-Type")
        if (!CloudStreamSecurity.isSupportedAudioContentType(contentType)) {
            throw OfflineDownloadException(OfflineDownloadError.NOT_AUDIO, "Server sent $contentType")
        }
        if (!CloudStreamSecurity.isAcceptableContentLength(response.header("Content-Length"))) {
            throw tooLarge()
        }

        if (continued != null && resumedFrom == null) resumedFrom = partial.length
        val total = continued?.totalBytes ?: PartialDownload.Origin.totalOf(response)
            ?: response.body.contentLength().takeIf { it >= 0L }
        totalBytes = total
        val start = if (continued != null) partial.length else 0L
        // Before the claim: the old part makes room, and its size says nothing about this file.
        if (continued == null) partial.startOver(PartialDownload.Origin.of(response, source.variant))
        claimSpace(entity, directory, total, start)

        var copied = start
        var claimedAt = start
        response.body.byteStream().use { input ->
            partial.append().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    copied += count
                    receivedBytes += count
                    if (copied > CloudStreamSecurity.MAX_STREAM_CONTENT_LENGTH_BYTES) throw tooLarge()
                    if (copied - claimedAt >= SPACE_CHECK_BYTES) {
                        claimSpace(entity, directory, total, copied)
                        claimedAt = copied
                    }
                    publishProgress(entity, copied, total)
                }
            }
        }
        if (copied <= 0L) throw IOException("Downloaded file is empty")
        val isPiece = source.rangeFrom != null && total != null && copied in (start + 1)..<total
        if (total != null && copied != total && !isPiece) {
            throw IOException("Download ended early ($copied/$total bytes)")
        }
        return DownloadedAudio(copied, contentType, isComplete = !isPiece)
    }

    private fun claimSpace(entity: OfflineTrackEntity, directory: File, total: Long?, copied: Long) {
        val expected = total ?: neededBefore(entity)
        if (!storage.claim(entity.downloadId, (expected - copied).coerceAtLeast(0L), directory)) {
            throw storageFailure(directory)
        }
    }

    /** A volume that was taken out has no free space either. */
    private fun storageFailure(directory: File): OfflineDownloadException =
        if (isConnected(directory)) {
            OfflineDownloadException(OfflineDownloadError.NO_SPACE, "Not enough free storage")
        } else {
            OfflineDownloadException(OfflineDownloadError.LOCATION_UNAVAILABLE, "The volume is not connected")
        }

    private fun isConnected(directory: File): Boolean = directory in locations.connectedNow().directories

    /** The room that a track of unknown size turned out to need when it last didn't fit. */
    private fun neededBefore(entity: OfflineTrackEntity): Long =
        entity.totalBytes?.takeIf { entity.errorCode == OfflineDownloadError.NO_SPACE.code } ?: 0L

    private suspend fun publishProgress(
        entity: OfflineTrackEntity,
        copied: Long,
        total: Long?
    ) {
        val now = System.nanoTime()
        publishedAtNanos?.let { if (now - it < PROGRESS_INTERVAL_NANOS) return }
        publishedAtNanos = now
        if (!update(entity, OfflineDownloadStatus.DOWNLOADING, copied, total)) {
            throw StaleDownloadAttemptException()
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(now - startedAtNanos)
        if (inForeground || isLongDownload(elapsedMs, receivedBytes, total?.minus(copied))) {
            stayInForeground(entity, total?.let { (copied * 100L / it).toInt() })
        }
    }

    /**
     * Keeps a long download from being stopped at the time limit of background work. Android may
     * refuse that while the app is in the background; the next run then goes on where this one is
     * stopped.
     */
    private suspend fun stayInForeground(entity: OfflineTrackEntity, percent: Int?) {
        if (foregroundRefused || (inForeground && percent == shownPercent)) return
        try {
            setForeground(
                CloudDownloadNotifications.progress(applicationContext, entity.downloadId, entity.title, percent)
            )
            inForeground = true
            shownPercent = percent
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IllegalStateException) {
            Timber.tag(TAG).w(error, "Could not move a long download to the foreground")
            foregroundRefused = true
        }
    }

    private fun failureOf(error: Throwable, directory: File): OfflineDownloadException = when (error) {
        is OfflineDownloadException -> error
        is UnsafeStreamException -> OfflineDownloadException(error = null, "Unsafe redirect")
        is YouTubeException -> when (error.problem) {
            YouTubeProblem.OFFLINE -> connectionLost()
            YouTubeProblem.UNAVAILABLE ->
                OfflineDownloadException(OfflineDownloadError.NOT_FOUND, "Not on YouTube Music: ${error.message}")
            YouTubeProblem.BLOCKED ->
                OfflineDownloadException(OfflineDownloadError.SERVER, "YouTube is turning us away", canRetry = true)
            // Streams use no account, so SIGNED_OUT never gets here.
            YouTubeProblem.CHANGED, YouTubeProblem.SIGNED_OUT ->
                OfflineDownloadException(OfflineDownloadError.SERVER, "YouTube has changed: ${error.message}")
        }
        is IOException ->
            if (storage.isFull(directory) || !isConnected(directory)) {
                storageFailure(directory)
            } else {
                connectionLost()
            }
        else -> OfflineDownloadException(error = null, error.toString())
    }

    private fun connectionLost() =
        OfflineDownloadException(OfflineDownloadError.CONNECTION, "Connection lost", canRetry = true)

    /** In a Wi-Fi with a login page, that page answers for the server until the user has signed in. */
    private fun isAnsweredByLoginPage(failure: OfflineDownloadException): Boolean =
        failure.error != OfflineDownloadError.NO_SPACE &&
            failure.error != OfflineDownloadError.LOCATION_UNAVAILABLE &&
            networkCapabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true

    private fun networkCapabilities(): NetworkCapabilities? {
        val connectivityManager = applicationContext.getSystemService(ConnectivityManager::class.java)
        return connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
    }

    private suspend fun endFailedRun(
        entity: OfflineTrackEntity,
        partial: PartialDownload,
        failure: OfflineDownloadException
    ): Result {
        val waitsForSpace = failure.error == OfflineDownloadError.NO_SPACE
        val waitsForStorage = waitsForSpace || failure.error == OfflineDownloadError.LOCATION_UNAVAILABLE
        // A shaky connection may need many runs. Each one that gets further is followed by new work,
        // which starts at once and counts its retries from zero.
        val gotFurther = resumedFrom?.let { partial.length - it >= MIN_PROGRESS_BYTES } == true
        // Without internet access a server elsewhere can't be reached yet, so the queue waits
        // instead of failing track by track.
        val waitsForServer = failure.error == OfflineDownloadError.CONNECTION &&
            networkCapabilities()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true
        val goesOn = failure.canRetry && (gotFurther || waitsForServer || spentRuns < MAX_RETRIES)
        if (!failure.canRetry && !waitsForStorage) partial.delete()

        val isCurrent = leaveUnfinished(
            entity,
            partial,
            if (waitsForStorage || goesOn) OfflineDownloadStatus.QUEUED else OfflineDownloadStatus.FAILED,
            failure.error
        )
        return when {
            !isCurrent -> Result.success()
            waitsForSpace -> {
                CloudDownloadNotifications.showWaitingForSpace(applicationContext)
                Result.success()
            }
            waitsForStorage -> Result.success()
            gotFurther && goesOn -> Result.success()
            waitsForServer -> {
                tryAgainLater(entity)
                Result.success()
            }
            goesOn -> Result.retry()
            else -> {
                CloudDownloadNotifications.showFailed(applicationContext, entity.title, dao.countFailed())
                Result.failure()
            }
        }
    }

    private suspend fun tryAgainLater(entity: OfflineTrackEntity) {
        try {
            cloudOfflineRepository.scheduleAfterWait(
                downloadId = entity.downloadId,
                attemptId = entity.attemptId,
                sourceUri = entity.sourceUri,
                spentRuns = spentRuns,
                waits = inputData.getInt(KEY_WAITS, 0) + 1
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // The track is still in the queue, which starts it again.
            Timber.tag(TAG).w(error, "Could not schedule a download for later")
        }
    }

    /**
     * Ends this run without a finished file; what a later run can go on from stays. Returns false
     * when the download was removed or started again meanwhile.
     */
    private suspend fun leaveUnfinished(
        entity: OfflineTrackEntity,
        partial: PartialDownload,
        status: OfflineDownloadStatus,
        error: OfflineDownloadError?
    ): Boolean {
        val origin = partial.origin()
        val total = origin?.totalBytes ?: totalBytes
        val isCurrent = update(
            entity,
            status,
            bytes = if (origin != null) partial.length else 0L,
            // Of a track of unknown size only that much is known: it needs more room than it had.
            // Without this the queue would start it again at once, with the same end.
            total = if (total == null && error == OfflineDownloadError.NO_SPACE) {
                maxOf(neededBefore(entity), partial.length + SPACE_CHECK_BYTES)
            } else {
                total
            },
            error = error
        )
        if (!isCurrent || origin == null) deleteFiles(entity)
        return isCurrent
    }

    private fun deleteFiles(entity: OfflineTrackEntity) = CloudOfflineRepository.deleteAttemptFiles(
        locations.connectedNow().directories,
        entity.downloadId,
        entity.attemptId
    )

    /** Returns false when the download was removed or started again meanwhile. */
    private suspend fun update(
        entity: OfflineTrackEntity,
        status: OfflineDownloadStatus,
        bytes: Long,
        total: Long?,
        localPath: String? = null,
        error: OfflineDownloadError? = null
    ): Boolean = dao.updateState(
        downloadId = entity.downloadId,
        attemptId = entity.attemptId,
        state = status.storageValue,
        bytesDownloaded = bytes,
        totalBytes = total,
        localPath = localPath,
        errorCode = error?.code,
        updatedAt = System.currentTimeMillis()
    ) != 0

    private suspend fun finishExport(entity: OfflineTrackEntity) {
        val export = exports.export(entity.downloadId)
        if (!dao.isCurrentAttempt(entity.downloadId, entity.attemptId)) return
        CloudDownloadNotifications.showSaved(
            applicationContext,
            entity.title,
            when (export) {
                CloudExportResult.DISABLED -> R.string.cloud_download_saved_offline
                CloudExportResult.EXPORTED -> R.string.cloud_download_saved_and_exported
                CloudExportResult.FAILED -> R.string.cloud_download_saved_export_failed
            },
            failed = export == CloudExportResult.FAILED
        )
    }

    private suspend fun resolveSource(sourceUri: String): DownloadSource =
        when (CloudOfflineRepository.providerFor(sourceUri)) {
            "navidrome" -> {
                val ref = NavidromeSongUri.parse(sourceUri)
                if (ref == null || !CloudStreamSecurity.validateNavidromeSongId(ref.songId)) {
                    throw OfflineDownloadException(error = null, "Invalid Navidrome track identifier")
                }
                // The account the song belongs to; switched off or removed means no download.
                val repository = navidromeAccounts.forSong(ref) ?: throw accountUnavailable()
                val profile = navidromeStreamProfileSelector.downloadProfile(repository.api)
                DownloadSource(
                    url = repository.getStreamUrl(ref.songId, profile.streamParams()),
                    allowedHost = repository.serverUrl,
                    variant = profile.cacheKey
                )
            }
            "jellyfin" -> {
                val id = sourceUri.substringAfter("://")
                if (!CloudStreamSecurity.validateJellyfinItemId(id)) {
                    throw OfflineDownloadException(error = null, "Invalid Jellyfin track identifier")
                }
                DownloadSource(
                    url = jellyfinRepository.getStreamUrl(id),
                    headers = jellyfinRepository.getAuthorizationHeader()
                        ?.let { mapOf("Authorization" to it) }
                        .orEmpty(),
                    allowedHost = jellyfinRepository.serverUrl,
                    variant = "original"
                )
            }
            YouTubeIds.SCHEME -> {
                val videoId = YouTubeIds.videoIdOf(sourceUri)
                    ?: throw OfflineDownloadException(error = null, "Invalid YouTube track identifier")
                val resolver = youTubeStreamResolver.get()
                val stream = resolver.resolveForDownload(videoId)
                DownloadSource(
                    url = stream.url,
                    allowedHost = "https://googlevideo.com",
                    variant = "youtube-${stream.itag}",
                    rangeFrom = { start -> stream.pieceFrom(start) },
                    ensureAllowed = { resolver.ensureEnabled() },
                    onRefused = { resolver.askLast(stream.client) }
                )
            }
            else -> throw OfflineDownloadException(error = null, "Unsupported cloud provider")
        }.also { source ->
            val host = source.allowedHost
                ?.toHttpUrlOrNull()
                ?.host
                ?: throw accountUnavailable()
            if (!CloudStreamSecurity.isSafeRemoteStreamUrl(
                    url = source.url,
                    allowedHostSuffixes = setOf(host),
                    allowHttpForAllowedHosts = true
                )
            ) {
                throw OfflineDownloadException(error = null, "Unsafe cloud download URL")
            }
        }

    private fun accountUnavailable() =
        OfflineDownloadException(OfflineDownloadError.ACCOUNT_UNAVAILABLE, "The account of this track is not available")

    private fun tooLarge() = OfflineDownloadException(OfflineDownloadError.TOO_LARGE, "Audio file is too large")

    /**
     * [variant] names the quality that [url] asks for. [rangeFrom] is set when the track has to be
     * asked for in pieces: the `Range` header of the one from a byte on. [ensureAllowed] throws
     * before a request the user does not want any more. [onRefused] is set when a refusal is about
     * [url] and not about the track, so that another try can get a better one.
     */
    private class DownloadSource(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val allowedHost: String?,
        val variant: String,
        val rangeFrom: ((start: Long) -> String)? = null,
        val ensureAllowed: suspend () -> Unit = {},
        val onRefused: (() -> Unit)? = null
    )

    /** [bytes] of the track so far; not all of it when [isComplete] is false. */
    private class DownloadedAudio(val bytes: Long, val contentType: String?, val isComplete: Boolean)

    private class StaleDownloadAttemptException : Exception()

    companion object {
        const val TAG = "cloud_track_download"
        const val KEY_DOWNLOAD_ID = "download_id"
        const val KEY_ATTEMPT_ID = "attempt_id"
        const val KEY_SOURCE_URI = "source_uri"
        const val KEY_SPENT_RUNS = "spent_runs"
        const val KEY_WAITS = "waits"
        private const val PROGRESS_INTERVAL_NANOS = 500_000_000L
        private const val SPACE_CHECK_BYTES = 4L * 1024L * 1024L
        private const val MIN_PROGRESS_BYTES = 1024L * 1024L
        private const val MAX_RETRIES = 3
        private const val COVER_SIZE_PX = 800

        /** Runs that Android may stop before a track that always starts over is given up. */
        private const val MAX_RESTARTS = 10

        /**
         * Whether the rest of a download may take longer than Android lets background work run,
         * which is 10 minutes on Android 11. An unknown rest counts as long after half a minute.
         */
        internal fun isLongDownload(elapsedMs: Long, receivedBytes: Long, remainingBytes: Long?): Boolean = when {
            elapsedMs < 5_000L -> false
            remainingBytes == null -> elapsedMs >= 30_000L
            else -> remainingBytes.toDouble() / receivedBytes * elapsedMs >= 240_000.0
        }

        internal fun extensionFor(responseType: String?, fallbackType: String?): String {
            val type = responseType?.substringBefore(';')?.trim()?.lowercase()
                ?: fallbackType?.substringBefore(';')?.trim()?.lowercase()
            return when (type) {
                "audio/flac", "audio/x-flac", "application/x-flac" -> "flac"
                "audio/ogg", "application/ogg", "video/ogg" -> "ogg"
                "audio/opus" -> "opus"
                "audio/mp4", "audio/m4a", "audio/x-m4a", "application/mp4", "video/mp4" -> "m4a"
                "audio/aac", "audio/aacp" -> "aac"
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/webm", "video/webm" -> "webm"
                "audio/x-matroska", "video/x-matroska" -> "mka"
                "audio/3gpp", "video/3gpp" -> "3gp"
                else -> "mp3"
            }
        }
    }
}
