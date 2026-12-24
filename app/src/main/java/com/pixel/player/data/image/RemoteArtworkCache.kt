package com.pixel.player.data.image

import com.pixel.player.data.navidrome.NavidromeCoverUri
import com.pixel.player.utils.KeyedMutex

import androidx.annotation.VisibleForTesting
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.SourceResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.FileSystem
import okio.Path.Companion.toPath
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resumeWithException

/**
 * Disk cache shared by the Navidrome and Jellyfin Coil fetchers.
 *
 * Only bodies that carry an image signature are cached: Subsonic servers answer failed
 * `getCoverArt` calls with HTTP 200 and a JSON/XML error, and caching that body would pin a
 * broken cover until the cache is cleared. Downloads land in a temp file that is renamed into
 * place, so a concurrent request never decodes a file another request is still writing.
 *
 * Coil runs these fetchers on the ImageLoader's CPU-sized Default dispatcher, which also
 * decodes every image in the app, so nothing here may block it. Disk reads move to IO, and a
 * download runs on OkHttp's own threads and is cancelled with the fetch: a cover whose list
 * item scrolled away no longer waits on a slow server (Gonic resizes covers on demand) while
 * other artwork queues behind it.
 */
internal object RemoteArtworkCache {

    private const val SIGNATURE_BYTES = 12
    private const val STREAM_BUFFER_SIZE = 8 * 1024
    private const val MAX_COVER_BYTES = 20L * 1024L * 1024L
    private const val MAX_DISK_CACHE_BYTES = 100L * 1024L * 1024L
    private const val EVICTION_CHECK_INTERVAL = 20
    private const val SERVER_UNREACHABLE_BACKOFF_MS = 30_000L
    private const val MISSING_COVER_RETRY_MS = 60 * 60_000L

    /** Reading a cover keeps it from being evicted; more often than this isn't worth the disk write. */
    private const val TOUCH_INTERVAL_MS = 6 * 60 * 60_000L

    /** Starts the names of images the app shrank for other apps, which share this cache's limit. */
    const val SHARED_IMAGE_PREFIX = "shared_image_"

    /** Cover size the fetchers request when the cover URI carries no `size` parameter. */
    const val DEFAULT_COVER_SIZE_PX = 500

    private const val NAVIDROME_SCHEME = NavidromeCoverUri.SCHEME
    private val COVER_SCHEMES = setOf(NAVIDROME_SCHEME, "jellyfin_cover")
    private val CACHE_FILE_PREFIXES = COVER_SCHEMES.map { "${it}_" } + SHARED_IMAGE_PREFIX

    private val downloadLocks = KeyedMutex<String>()
    private val writesSinceEviction = AtomicInteger(0)

    /**
     * Servers (`host:port`) that could not be reached, with the [System.nanoTime] until which their
     * covers are not requested. Without this every uncached cover waits for its own connect timeout.
     */
    private val unreachableServers = ConcurrentHashMap<String, Long>()

    /** Covers the server said it doesn't have, with the [System.nanoTime] until which it isn't asked again. */
    private val missingCovers = ConcurrentHashMap<String, Long>()

    /** The server answered a cover request with [code] instead of the cover. */
    class HttpStatusException(val code: Int) : IOException("HTTP $code")

    /** The cover was not requested because its server could not be reached moments ago. */
    class ServerUnreachableException(server: String) : IOException("$server was unreachable moments ago")

    /**
     * The account legacy `navidrome_cover://<id>` URIs (from the single-server version) belong to,
     * set by [com.pixel.player.data.navidrome.NavidromeAccounts].
     */
    @Volatile
    var legacyNavidromePartition: String? = null

    /**
     * Finds [legacyNavidromePartition] while the accounts are still opening, set by
     * [com.pixel.player.data.navidrome.NavidromeAccountsLoader]. May wait for them, so
     * it is called without holding any lock; it answers null rather than wait on the main thread.
     */
    @Volatile
    var findLegacyNavidromePartition: (() -> String?)? = null

    /**
     * Name of the file the [scheme] fetcher caches cover [coverId] at [sizePx] in. Navidrome covers
     * are cached per account ([partition]): another server can use the same cover id for another image.
     */
    fun cacheFileName(scheme: String, coverId: String, sizePx: Int, partition: String? = null): String {
        val safeCoverId = coverId.replace('/', '_')
        return if (partition != null) {
            "${scheme}_${partition}_${safeCoverId}_$sizePx.jpg"
        } else {
            "${scheme}_${safeCoverId}_$sizePx.jpg"
        }
    }

    /** A cover named by a cloud cover URI, and the size bucket the URI asks for. */
    private class CoverKey(val scheme: String, val coverId: String, val partition: String?, val sizePx: Int) {
        fun fileIn(cacheDir: File, sizePx: Int): File =
            File(cacheDir, cacheFileName(scheme, coverId, sizePx, partition))

        fun smallerFilesIn(cacheDir: File): List<File> =
            (coverSizesLargestFirst - coverSizesServing(sizePx).toSet()).map { fileIn(cacheDir, it) }
    }

    private fun parseCoverUri(rawArtworkUri: String): CoverKey? {
        val scheme = rawArtworkUri.substringBefore("://", missingDelimiterValue = "").lowercase()
        if (scheme !in COVER_SCHEMES) return null
        val afterScheme = rawArtworkUri.substring(scheme.length + "://".length)
        val explicitSize = afterScheme.substringAfter('?', missingDelimiterValue = "")
            .substringBefore('#')
            .split('&')
            .firstOrNull { it.startsWith("size=") }
            ?.removePrefix("size=")
            ?.toIntOrNull()
        val sizePx = resolveCloudCoverSize(explicitSize, requestedSize = null)
        if (scheme == NAVIDROME_SCHEME) {
            val ref = NavidromeCoverUri.parse(rawArtworkUri) ?: return null
            // Hosts with user info or a port would not match the id the fetcher reads.
            if (ref.accountId == null && ref.coverArtId.any { it == '@' || it == ':' || it == '\\' }) return null
            val partition = ref.accountId ?: legacyNavidromePartition ?: findLegacyNavidromePartition?.invoke()
            return CoverKey(scheme, ref.coverArtId, partition, sizePx)
        }
        val coverId = afterScheme.substringBefore('?').substringBefore('#').substringBefore('/')
        // Hosts with user info or a port would not match the id the fetcher reads from Uri.host.
        if (coverId.isBlank() || coverId.any { it == '@' || it == ':' || it == '\\' }) return null
        return CoverKey(scheme, coverId, partition = null, sizePx)
    }

    /**
     * The cache file the Navidrome/Jellyfin fetcher writes for [rawArtworkUri]
     * (`navidrome_cover://<accountId>/<id>`, legacy `navidrome_cover://<id>` or `jellyfin_cover://<id>`,
     * optionally with `?size=`), or null when the URI is not a cloud cover URI this cache can name.
     */
    fun cacheFileFor(cacheDir: File, rawArtworkUri: String): File? =
        parseCoverUri(rawArtworkUri)?.let { it.fileIn(cacheDir, it.sizePx) }

    /**
     * Every file that may hold the cover [rawArtworkUri], best first: the size it asks for, the
     * larger ones, and then the smaller ones, largest first.
     */
    fun cacheFilesFor(cacheDir: File, rawArtworkUri: String): List<File> {
        val key = parseCoverUri(rawArtworkUri) ?: return emptyList()
        return coverSizesServing(key.sizePx).map { key.fileIn(cacheDir, it) } + key.smallerFilesIn(cacheDir)
    }

    /** The files of [cacheFilesFor] that hold the cover in fewer pixels than [rawArtworkUri] asks for. */
    fun smallerCacheFilesFor(cacheDir: File, rawArtworkUri: String): List<File> =
        parseCoverUri(rawArtworkUri)?.smallerFilesIn(cacheDir).orEmpty()

    /** Whether [file] holds a cached image (not an empty file or a cached server error body). */
    fun isCachedImage(file: File): Boolean =
        file.isFile && file.length() > 0L && hasImageSignature(readSignature(file))

    suspend fun cachedResult(file: File): SourceResult? = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() == 0L) return@withContext null
        // A body cached before this check existed is skipped, not deleted: the next successful
        // download renames over it, and deleting here could remove a fresh file another
        // request renamed into place after the signature was read.
        if (!hasImageSignature(readSignature(file))) return@withContext null
        touchIfStale(file)
        SourceResult(
            source = ImageSource(file = file.absolutePath.toPath(), fileSystem = FileSystem.SYSTEM),
            mimeType = "image/jpeg",
            dataSource = DataSource.DISK
        )
    }

    /** The first of [files] that holds a cached image. */
    suspend fun firstCachedResult(files: List<File>): SourceResult? =
        files.firstNotNullOfOrNull { cachedResult(it) }

    /** Marks [file] as used just now, so that eviction takes covers nobody looks at first. */
    fun touchIfStale(file: File) {
        val now = System.currentTimeMillis()
        if (now - file.lastModified() >= TOUCH_INTERVAL_MS) file.setLastModified(now)
    }

    /** Notes that the server has no image for [coverId], so that it isn't asked for every row that shows it. */
    fun rememberMissing(coverId: String) {
        missingCovers[coverId] = System.nanoTime() + MISSING_COVER_RETRY_MS * 1_000_000L
    }

    /** Whether the server said within the last hour that it has no image for [coverId]. */
    fun isKnownMissing(coverId: String): Boolean {
        val retryAt = missingCovers[coverId] ?: return false
        if (System.nanoTime() - retryAt < 0) return true
        missingCovers.remove(coverId)
        return false
    }

    /**
     * Downloads [file] unless another fetch finishes downloading it first.
     *
     * A cover often shows in several places at once (a song row per track of an album, the
     * album grid), and each one fetches it. Only one fetch downloads a given cover at a time;
     * the others wait and then read the file it cached. If the downloading fetch is cancelled,
     * the next one in line downloads the cover itself. With a [limiter], the network request
     * also waits for one of its permits (servers rate-limit parallel cover requests).
     *
     * After a failed connection the server's covers fail with [ServerUnreachableException] for a
     * while instead of trying again.
     */
    @Throws(IOException::class)
    suspend fun download(
        client: OkHttpClient,
        request: Request,
        file: File,
        limiter: Semaphore? = null
    ): SourceResult =
        downloadLocks.withLock(file.path) {
            cachedResult(file) ?: if (limiter == null) {
                fetchAndCache(client, request, file)
            } else {
                limiter.withPermit { fetchAndCache(client, request, file) }
            }
        }

    /** Number of fetches that hold or are waiting for [file]'s download lock. */
    @VisibleForTesting
    internal fun fetchesQueuedFor(file: File): Int = downloadLocks.holdersOf(file.path)

    private suspend fun fetchAndCache(client: OkHttpClient, request: Request, file: File): SourceResult {
        val server = "${request.url.host}:${request.url.port}"
        val unreachableUntil = unreachableServers[server]
        if (unreachableUntil != null && System.nanoTime() - unreachableUntil < 0) {
            throw ServerUnreachableException(server)
        }
        return try {
            executeAndCache(client, request, file).also { unreachableServers.remove(server) }
        } catch (e: IOException) {
            if (isConnectionFailure(e)) {
                unreachableServers[server] = System.nanoTime() + SERVER_UNREACHABLE_BACKOFF_MS * 1_000_000L
            }
            throw e
        }
    }

    /** Connect failures only: a read timeout means the server is up but slow. */
    private fun isConnectionFailure(e: IOException): Boolean =
        e is ConnectException ||
            e is NoRouteToHostException ||
            e is UnknownHostException ||
            (e is SocketTimeoutException && e.message?.contains("connect", ignoreCase = true) == true)

    @VisibleForTesting
    internal fun resetServerReachability() = unreachableServers.clear()

    private suspend fun executeAndCache(client: OkHttpClient, request: Request, file: File): SourceResult =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    // After a cancel this is the call reporting it; resuming then is a no-op.
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    // The body is read here rather than after resuming, so a cancel that lands
                    // while it is still streaming aborts the read as well.
                    continuation.resumeWith(runCatching { response.use { cacheResponse(it, file) } })
                }
            })
        }

    private fun cacheResponse(response: Response, file: File): SourceResult {
        if (!response.isSuccessful) throw HttpStatusException(response.code)
        val contentLength = response.body.contentLength()
        if (contentLength > MAX_COVER_BYTES) {
            throw IOException("Artwork response exceeds max size ($contentLength bytes)")
        }

        val input = response.body.byteStream()
        val header = ByteArray(SIGNATURE_BYTES)
        var headerRead = 0
        while (headerRead < SIGNATURE_BYTES) {
            val count = input.read(header, headerRead, SIGNATURE_BYTES - headerRead)
            if (count < 0) break
            headerRead += count
        }
        val signature = if (headerRead == SIGNATURE_BYTES) header else header.copyOf(headerRead)
        if (!hasImageSignature(signature)) {
            throw IOException("Response is not an image (Content-Type: ${response.header("Content-Type")})")
        }

        store(file) { output ->
            output.write(signature, 0, headerRead)
            var totalBytes = headerRead.toLong()
            val buffer = ByteArray(STREAM_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                totalBytes += count
                if (totalBytes > MAX_COVER_BYTES) {
                    throw IOException("Artwork response exceeded $MAX_COVER_BYTES bytes while streaming")
                }
                output.write(buffer, 0, count)
            }
        }

        return SourceResult(
            source = ImageSource(file = file.absolutePath.toPath(), fileSystem = FileSystem.SYSTEM),
            mimeType = response.header("Content-Type") ?: "image/jpeg",
            dataSource = DataSource.NETWORK
        )
    }

    /**
     * Puts what [write] writes into [file], which readers see either not at all or as a whole, and
     * now and then deletes the images used longest ago when the cache is over its limit.
     */
    @Throws(IOException::class)
    fun store(file: File, write: (OutputStream) -> Unit) {
        val tempFile = File.createTempFile(file.name, ".tmp", file.parentFile)
        try {
            tempFile.outputStream().use(write)
            if (!tempFile.renameTo(file)) throw IOException("Could not move artwork into $file")
        } finally {
            tempFile.delete()
        }
        if (writesSinceEviction.incrementAndGet() >= EVICTION_CHECK_INTERVAL) {
            writesSinceEviction.set(0)
            file.parentFile?.let { evictOldEntriesIfNeeded(it, preserve = file) }
        }
    }

    /** Deletes all cached remote cover files in [cacheDir]. */
    fun clearCache(cacheDir: File) {
        missingCovers.clear()
        val files = cacheDir.listFiles { candidate ->
            candidate.isFile && CACHE_FILE_PREFIXES.any { candidate.name.startsWith(it) }
        } ?: return
        files.forEach { it.delete() }
    }

    /** Deletes only [accountId]'s cached Navidrome cover files in [cacheDir]. */
    fun clearNavidromeAccountCache(cacheDir: File, accountId: String) {
        val prefix = "${NAVIDROME_SCHEME}_${accountId}_"
        val files = cacheDir.listFiles { candidate ->
            candidate.isFile && candidate.name.startsWith(prefix)
        } ?: return
        files.forEach { it.delete() }
    }

    private fun evictOldEntriesIfNeeded(cacheDir: File, preserve: File) {
        val files = cacheDir.listFiles { candidate ->
            candidate.isFile && CACHE_FILE_PREFIXES.any { candidate.name.startsWith(it) }
        } ?: return
        var totalSize = files.sumOf { it.length() }
        if (totalSize <= MAX_DISK_CACHE_BYTES) return
        val targetSize = (MAX_DISK_CACHE_BYTES * 3L) / 4L
        files.sortedBy { it.lastModified() }.forEach { candidate ->
            if (totalSize <= targetSize) return
            if (candidate.path == preserve.path) return@forEach
            val size = candidate.length()
            if (candidate.delete()) {
                totalSize -= size
            }
        }
    }

    internal fun hasImageSignature(header: ByteArray): Boolean = imageMimeType(header) != null

    /** MIME type of the image cached in [file], read from its signature, or null if it is not an image. */
    fun imageMimeType(file: File): String? = imageMimeType(readSignature(file))

    internal fun imageMimeType(header: ByteArray): String? {
        fun matches(offset: Int, vararg expected: Int): Boolean =
            header.size >= offset + expected.size &&
                expected.indices.all { header[offset + it].toInt() and 0xFF == expected[it] }

        return when {
            matches(0, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
            matches(0, 0x89, 0x50, 0x4E, 0x47) -> "image/png"
            matches(0, 0x47, 0x49, 0x46, 0x38) -> "image/gif" // GIF8
            matches(0, 0x52, 0x49, 0x46, 0x46) && matches(8, 0x57, 0x45, 0x42, 0x50) -> "image/webp" // RIFF....WEBP
            // ISO-BMFF ftyp box; the major brand tells AVIF from HEIF.
            matches(4, 0x66, 0x74, 0x79, 0x70) ->
                if (matches(8, 0x61, 0x76, 0x69, 0x66) || matches(8, 0x61, 0x76, 0x69, 0x73)) "image/avif" else "image/heif"
            matches(0, 0x42, 0x4D) -> "image/bmp"
            else -> null
        }
    }

    private fun readSignature(file: File): ByteArray = runCatching {
        file.inputStream().use { input ->
            val buffer = ByteArray(SIGNATURE_BYTES)
            var read = 0
            while (read < SIGNATURE_BYTES) {
                val count = input.read(buffer, read, SIGNATURE_BYTES - read)
                if (count < 0) break
                read += count
            }
            buffer.copyOf(read)
        }
    }.getOrDefault(ByteArray(0))
}
