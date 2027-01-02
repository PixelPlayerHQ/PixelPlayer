package com.pixel.player.data.stream

import android.net.Uri
import androidx.annotation.VisibleForTesting
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.HttpRequestLifecycle
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.util.cio.ChannelWriteException
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.ClosedByteChannelException
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Abstract base class for local HTTP proxy servers that stream cloud music audio.
 *
 * Subclasses define the route, ID type, validation, allowed hosts, and the upstream request.
 * The base class handles the full Ktor CIO server lifecycle, URL caching, and OkHttp
 * proxying with security checks via [CloudStreamSecurity]. What the player is told about a
 * stream's length, and how its end is treated, follows from [StreamLength].
 *
 * @param K The service-specific song identifier type.
 */
abstract class CloudStreamProxy<K : Any>(
    private val okHttpClient: OkHttpClient
) {

    protected abstract val allowedHostSuffixes: Set<String>
    protected abstract val cacheExpirationMs: Long
    protected abstract val proxyTag: String

    /** Route path registered with Ktor, e.g. "/navidrome/{songId}" */
    protected abstract val routePath: String
    /** The parameter name inside the route path, e.g. "songId" */
    protected abstract val routeParamName: String
    /** URI scheme this proxy handles, e.g. "navidrome" or "jellyfin" */
    protected abstract val uriScheme: String
    /** URL path prefix for proxy URLs, e.g. "/navidrome" or "/jellyfin" */
    protected abstract val routePrefix: String

    /** Parse the raw route parameter string into the typed ID, or null if invalid */
    protected abstract fun parseRouteParam(value: String): K?
    /** Validate whether the given ID is acceptable */
    protected abstract fun validateId(id: K): Boolean
    /** Convert the ID to a string for use in URLs */
    protected abstract fun formatIdForUrl(id: K): String

    private class RunningServer(
        val server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>,
        val port: Int,
        val token: String
    )

    private val proxyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleLock = Any()
    private var startJob: Job? = null
    private val running = MutableStateFlow<RunningServer?>(null)

    /** Redirects are followed hop by hop in [CloudStreamSecurity.executeSafeStreamCall]. */
    private val streamingClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .readTimeout(STREAM_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(CloudStreamSecurity.createSafeStreamDns(okHttpClient.dns))
            .build()
    }

    private val urlCache = ConcurrentHashMap<Any, CachedUrl>()

    private data class CachedUrl(val url: String, val timestamp: Long, val expirationMs: Long) {
        fun isExpired(): Boolean = System.currentTimeMillis() - timestamp > expirationMs
    }

    private companion object {
        /** The one limit on a silent upstream: the player waits for the proxy as long as it takes. */
        const val STREAM_READ_TIMEOUT_SECONDS = 15L
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val MAX_URL_CACHE_ENTRIES = 256

        /** Waits before asking for the rest of a transcode whose connection broke. */
        val RECONNECT_DELAYS_MS = longArrayOf(0, 1_000, 2_000, 4_000, 8_000)

        /** So close to its end, a transcode that has nothing more to give is complete. */
        const val SONG_END_SECONDS = 5.0

        val RANGE_NOT_SATISFIABLE = HttpStatusCode(416, "Range Not Satisfiable")
    }

    /** What answers one player request. */
    protected sealed interface StreamPlan {
        /** The upstream request to forward: [url], plus the `Range` header to send. */
        open class Upstream(val url: String, val rangeHeader: String?) : StreamPlan

        /** The requested range starts past the end of a stream of [totalLength] bytes. */
        class PastEnd(val totalLength: Long) : StreamPlan

        /** Nothing can be streamed: the player gets [status], [headers] and the reason in [message]. */
        class Refused(val status: HttpStatusCode, val headers: Map<String, String>, val message: String) : StreamPlan

        /** [content] and then zeros up to [length], without asking upstream. */
        class Local(val contentType: ContentType, val content: ByteArray, val length: StreamLength.Estimated) : StreamPlan

        /**
         * The rest of a stream that was given up before the player had all of it: first [kept],
         * the bytes served last, and then what [source] is continued with.
         */
        class Resumed(
            val source: Upstream,
            val contentType: ContentType,
            val kept: ByteArray,
            val length: StreamLength.Estimated
        ) : StreamPlan
    }

    /** At the end of the data that is at hand, which makes [writeSong] ask upstream for the rest. */
    private object BrokenOff : InputStream() {
        override fun read(): Int = throw IOException("Upstream stream broke off")
    }

    @VisibleForTesting
    internal var reconnectDelaysMs: LongArray = RECONNECT_DELAYS_MS

    fun isReady(): Boolean = running.value != null

    /** True only for URLs to the server that is running now, not to one stopped before it. */
    fun isProxyUri(uri: Uri): Boolean {
        val server = running.value ?: return false
        val url = uri.toString()
        return url.startsWith("http://127.0.0.1:${server.port}$routePrefix/") && url.endsWith("?t=${server.token}")
    }

    private fun startIfNeeded() {
        synchronized(lifecycleLock) {
            if (isReady() || startJob?.isActive == true) return
            startJob = proxyScope.launch { startServer() }
        }
    }

    private suspend fun startServer() {
        val token = generateSessionToken()
        val server = createServer(token)
        var published = false
        try {
            server.start(wait = false)
            val port = server.engine.resolvedConnectors().first().port
            val job = currentCoroutineContext().job
            synchronized(lifecycleLock) {
                // stop() takes the job away: a server that comes up after it must not be used.
                if (startJob === job) {
                    running.value = RunningServer(server, port, token)
                    published = true
                }
            }
            if (published) Timber.d("$proxyTag started on port $port")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to start $proxyTag")
        } finally {
            if (!published) runCatching { server.stop(0, 0) }
        }
    }

    /** Starts the server unless it runs, and waits until it can be used; false when it can't. */
    suspend fun ensureReady(timeoutMs: Long = 10_000L): Boolean {
        startIfNeeded()
        return withTimeoutOrNull(timeoutMs) { running.first { it != null } } != null
    }

    fun stop() {
        val stopped = synchronized(lifecycleLock) {
            startJob?.cancel()
            startJob = null
            running.value.also { running.value = null }
        }
        urlCache.clear()
        onStopped()
        if (stopped != null) {
            proxyScope.launch {
                runCatching { stopped.server.stop(1000, 2000) }
                Timber.d("$proxyTag stopped")
            }
        }
    }

    /** The URL that plays [id] through the running server; null while there is none. */
    fun getProxyUrl(id: K): String? {
        val server = running.value ?: return null
        if (!validateId(id)) return null
        return "http://127.0.0.1:${server.port}$routePrefix/${formatIdForUrl(id)}?t=${server.token}"
    }

    /**
     * Parse a cloud URI (e.g. "navidrome://song-id" or "jellyfin://item-id") and return
     * the local proxy URL. Returns null if the URI doesn't match this proxy's scheme or the
     * server isn't running.
     */
    fun resolveUri(uriString: String): String? {
        val uri = Uri.parse(uriString)
        if (uri.scheme != uriScheme) return null
        val id = extractIdFromUri(uri)?.let(::parseRouteParam) ?: return null
        return getProxyUrl(id)
    }

    /** Hosts the upstream request for [id] may go to; [allowedHostSuffixes] unless the server depends on the id. */
    protected open fun allowedHostSuffixesFor(id: K): Set<String> = allowedHostSuffixes

    /** Extract the raw ID string from a parsed URI. Override for custom URI layouts. */
    protected open fun extractIdFromUri(uri: Uri): String? = uri.host

    /**
     * Extra headers for the upstream stream request. Lets subclasses send auth tokens as
     * headers instead of baking them into the cached stream URL (where they'd end up in
     * URL caches and server access logs).
     */
    protected open fun upstreamHeaders(): Map<String, String> = emptyMap()

    private fun generateSessionToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val hex = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hex[v ushr 4]).append(hex[v and 0x0F])
        }
        return sb.toString()
    }

    /** Constant-time check of the per-session token supplied in the request. */
    private fun isAuthorized(provided: String?, expected: String): Boolean =
        provided != null && MessageDigest.isEqual(
            provided.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )

    internal fun urlCacheSize(): Int = urlCache.size

    /** A stream URL cached under [cacheKey] (which must name everything the URL depends on). */
    protected suspend fun cachedStreamUrl(cacheKey: Any, resolve: suspend () -> String?): String? {
        urlCache[cacheKey]?.let { cached ->
            if (!cached.isExpired()) return cached.url
            urlCache.remove(cacheKey, cached)
        }
        return resolve()?.also { url ->
            pruneUrlCacheIfNeeded()
            urlCache[cacheKey] = CachedUrl(url, System.currentTimeMillis(), cacheExpirationMs)
        }
    }

    /** Evicts cached upstream stream URLs whose cache key matches [predicate]. */
    protected fun removeCachedUrls(predicate: (Any) -> Boolean) {
        urlCache.keys.removeIf { predicate(it) }
    }

    private fun pruneUrlCacheIfNeeded() {
        if (urlCache.size < MAX_URL_CACHE_ENTRIES) return
        val now = System.currentTimeMillis()
        urlCache.entries.removeIf { now - it.value.timestamp > it.value.expirationMs }
        val excess = urlCache.size - MAX_URL_CACHE_ENTRIES + 1
        if (excess > 0) {
            urlCache.entries
                .sortedBy { it.value.timestamp }
                .take(excess)
                .forEach { (key, value) -> urlCache.remove(key, value) }
        }
    }

    /** What answers a player request for [id] with the validated [range]; null when nothing can. */
    protected abstract suspend fun planStream(id: K, range: CloudStreamSecurity.RangeHeaderValidation): StreamPlan?

    /**
     * The request for bytes [start]..[endInclusive] of a stream whose connection broke while
     * [plan] was served. Only asked for when [lengthOf] returned [StreamLength.Estimated].
     */
    protected open suspend fun planContinuation(
        id: K,
        plan: StreamPlan.Upstream,
        start: Long,
        endInclusive: Long
    ): StreamPlan.Upstream? = null

    /**
     * What to answer after upstream refused [plan] with [status], before the player got anything.
     * Called again when that is refused too, so it has to give up at some point. Null passes the
     * refusal on.
     */
    protected open suspend fun planAfterRefusal(id: K, plan: StreamPlan.Upstream, status: Int): StreamPlan? = null

    /** What to tell the player about the length of [upstream] (status 200/206, audio), the answer to [plan]. */
    protected open fun lengthOf(id: K, plan: StreamPlan.Upstream, upstream: Response): StreamLength =
        StreamLength.of(upstream)

    /** The `Content-Range` for the player in the answer to [plan], which holds [lengthOf] bytes. */
    protected open fun contentRangeOf(plan: StreamPlan.Upstream, upstream: Response): String? =
        upstream.header("Content-Range")

    /**
     * The request for what follows the range upstream just sent for [plan], when a stream is asked
     * for in pieces. The player gets them as one answer, so [lengthOf] and [contentRangeOf] have to
     * count all of them. Null after the last one.
     */
    protected open suspend fun planNextPiece(plan: StreamPlan.Upstream): StreamPlan.Upstream? = null

    /** Called with the size of everything upstream sent for [plan], bit by bit, once the player has it. */
    protected open fun onStreamed(plan: StreamPlan.Upstream, byteCount: Int) {}

    /** Called when the stream of [plan] is given up after its bytes up to [position] were written. */
    protected open fun onGivenUp(plan: StreamPlan.Upstream, position: Long) {}

    /** Called once the response for [plan] is finished, failed or abandoned. */
    protected open fun onStreamFinished(id: K, plan: StreamPlan.Upstream) {}

    protected open fun onStopped() {}

    private fun createServer(token: String): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> {
        return embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            // A seek or a skipped song closes the player's connection. Without this the upstream
            // request would go on for as long as nothing is written to the closed connection.
            install(HttpRequestLifecycle) { cancelCallOnClose = true }
            routing {
                get(routePath) {
                    if (!isAuthorized(call.request.queryParameters["t"], token)) {
                        call.respond(HttpStatusCode.NotFound, "Not found")
                        return@get
                    }
                    val rawParam = call.parameters[routeParamName]
                    val id = rawParam?.let { parseRouteParam(it) }
                    if (id == null || !validateId(id)) {
                        call.respond(HttpStatusCode.BadRequest, "Invalid ID")
                        return@get
                    }
                    val range = CloudStreamSecurity.validateRangeHeader(call.request.headers["Range"])
                    if (!range.isValid) {
                        call.respond(RANGE_NOT_SATISFIABLE, "Invalid range header")
                        return@get
                    }

                    try {
                        when (val plan = planStream(id, range)) {
                            null -> call.respond(HttpStatusCode.NotFound, "No stream URL available")
                            is StreamPlan.PastEnd -> {
                                call.response.header("Content-Range", "bytes */${plan.totalLength}")
                                call.respond(RANGE_NOT_SATISFIABLE, "Range not satisfiable")
                            }
                            is StreamPlan.Refused -> respondRefused(call, plan)
                            is StreamPlan.Local -> serveLocal(call, plan)
                            is StreamPlan.Upstream -> try {
                                serveUpstream(call, id, plan)
                            } finally {
                                onStreamFinished(id, plan)
                            }
                            is StreamPlan.Resumed -> try {
                                serveResumed(call, id, plan)
                            } finally {
                                onStreamFinished(id, plan.source)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: ClosedByteChannelException) {
                        // The player closed the connection.
                    } catch (_: ChannelWriteException) {
                        // Likewise.
                    } catch (e: Exception) {
                        Timber.w(e, "$proxyTag stream failed")
                        if (!call.response.isCommitted) {
                            val status = if (e is UnsafeStreamException) HttpStatusCode.Forbidden else HttpStatusCode.BadGateway
                            runCatching { call.respond(status, "Upstream stream request failed") }
                        }
                    }
                }
            }
        }
    }

    private suspend fun respondRefused(call: ApplicationCall, plan: StreamPlan.Refused) {
        plan.headers.forEach { (name, value) -> call.response.header(name, value) }
        call.respond(plan.status, plan.message)
    }

    private suspend fun serveLocal(call: ApplicationCall, plan: StreamPlan.Local) {
        call.respondStream(plan.length, plan.contentType, plan.length.contentRange) {
            val written = minOf(plan.content.size.toLong(), plan.length.bytes)
            writeFully(plan.content, 0, written.toInt())
            writeZeros(plan.length.bytes - written)
        }
    }

    private suspend fun serveResumed(call: ApplicationCall, id: K, plan: StreamPlan.Resumed) {
        val input = SequenceInputStream(ByteArrayInputStream(plan.kept), BrokenOff)
        call.respondStream(plan.length, plan.contentType, plan.length.contentRange) {
            writeZeros(plan.length.bytes - writeSong(id, plan.source, plan.length, input))
        }
    }

    private suspend fun serveUpstream(call: ApplicationCall, id: K, plan: StreamPlan.Upstream) {
        val refusal = forwardUpstream(call, id, plan) ?: return
        when (val next = planAfterRefusal(id, plan, refusal)) {
            is StreamPlan.Upstream -> serveUpstream(call, id, next)
            is StreamPlan.Refused -> respondRefused(call, next)
            else -> call.respond(
                CloudStreamSecurity.mapUpstreamStatusToProxyStatus(refusal),
                "Upstream stream request failed"
            )
        }
    }

    /** Answers the player with what upstream sends; the status instead when upstream refused, with no answer given yet. */
    private suspend fun forwardUpstream(call: ApplicationCall, id: K, plan: StreamPlan.Upstream): Int? =
        requestUpstream(id, plan) { upstream ->
            val upstreamType = upstream.header("Content-Type")
            if (upstream.code != 200 && upstream.code != 206) return@requestUpstream upstream.code
            if (!CloudStreamSecurity.isSupportedAudioContentType(upstreamType)) {
                call.respond(HttpStatusCode.UnsupportedMediaType, "Unsupported stream content type")
                return@requestUpstream null
            }
            val contentType = upstreamType
                ?.substringBefore(';')
                ?.trim()
                ?.let { raw -> runCatching { ContentType.parse(raw) }.getOrNull() }
                ?: ContentType.Audio.Any

            when (val length = lengthOf(id, plan, upstream)) {
                is StreamLength.Estimated -> {
                    // Whatever comes before the answer is dropped before it starts, while the
                    // player can still give up on its request.
                    val input = length.open(upstream)
                    call.respondStream(length, contentType, length.contentRange) {
                        writeZeros(length.bytes - writeSong(id, plan, length, input))
                    }
                }
                is StreamLength.Exact, StreamLength.Unknown -> {
                    if (length is StreamLength.Exact && length.bytes > CloudStreamSecurity.MAX_STREAM_CONTENT_LENGTH_BYTES) {
                        call.respond(HttpStatusCode.PayloadTooLarge, "Stream content too large")
                        return@requestUpstream null
                    }
                    call.respondStream(length, contentType, contentRangeOf(plan, upstream), upstream.code) {
                        copyFrom(upstream.body.byteStream(), plan).failure?.let { throw it }
                        if (upstream.code == 206) writeNextPieces(id, plan)
                    }
                }
            }
            null
        }

    /** A piece that fails breaks the answer off, and the player asks for the rest. */
    private suspend fun ByteWriteChannel.writeNextPieces(id: K, first: StreamPlan.Upstream) {
        var plan = planNextPiece(first) ?: return
        while (true) {
            requestUpstream(id, plan) { upstream ->
                if (upstream.code != 206) throw IOException("Upstream answered ${upstream.code} to the next piece")
                copyFrom(upstream.body.byteStream(), plan).failure?.let { throw it }
            }
            plan = planNextPiece(plan) ?: return
        }
    }

    private suspend fun <T> requestUpstream(
        id: K,
        plan: StreamPlan.Upstream,
        block: suspend (Response) -> T
    ): T {
        val url = plan.url.toHttpUrlOrNull() ?: throw UnsafeStreamException("Invalid upstream stream URL")
        val request = Request.Builder().url(url)
        plan.rangeHeader?.let { request.header("Range", it) }
        upstreamHeaders().forEach { (name, value) -> request.header(name, value) }
        return CloudStreamSecurity.executeSafeStreamCall(
            client = streamingClient,
            initialRequest = request.build(),
            allowedHostSuffixes = allowedHostSuffixesFor(id),
            allowHttpForAllowedHosts = true,
            block = block
        )
    }

    private suspend fun ApplicationCall.respondStream(
        length: StreamLength,
        contentType: ContentType,
        contentRange: String?,
        status: Int = if (contentRange != null) 206 else 200,
        write: suspend ByteWriteChannel.() -> Unit
    ) {
        response.header("Accept-Ranges", if (length == StreamLength.Unknown) "none" else "bytes")
        contentRange?.let { response.header("Content-Range", it) }
        if (length is StreamLength.Estimated) {
            response.header(StreamLength.SONG_SECONDS_HEADER, length.songSeconds.toString())
        }
        respondBytesWriter(
            contentType = contentType,
            status = HttpStatusCode.fromValue(status),
            contentLength = when (length) {
                is StreamLength.Exact -> length.bytes
                is StreamLength.Estimated -> length.bytes
                StreamLength.Unknown -> null
            },
            producer = write
        )
    }

    /** The body of [upstream] from the first byte that belongs to the answer. */
    private fun StreamLength.Estimated.open(upstream: Response): InputStream {
        val input = transform(upstream.body.byteStream())
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var remaining = skipBytes
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read == -1) break
            remaining -= read
        }
        return input
    }

    /**
     * Writes the song's bytes from [input], at most as many as [length] promises. When the
     * connection breaks, upstream is asked to go on from there: the player would lose what is still
     * on its way to it, and couldn't pick an Ogg stream up again in the middle of a page.
     *
     * @return the number of bytes written until the song ended.
     */
    private suspend fun ByteWriteChannel.writeSong(
        id: K,
        plan: StreamPlan.Upstream,
        length: StreamLength.Estimated,
        input: InputStream
    ): Long {
        var written = 0L
        var latest = length
        var attempt = 0
        var isOver = false

        suspend fun write(answer: StreamLength.Estimated, data: InputStream) {
            val copied = copyFrom(data, plan, limit = length.bytes - written)
            if (copied.bytes > 0) {
                written += copied.bytes
                latest = answer
                attempt = 0
            }
            isOver = copied.failure == null
        }

        write(length, input)
        while (!isOver) {
            val position = length.start + written
            if (attempt == reconnectDelaysMs.size) {
                onGivenUp(plan, position)
                throw IOException("Upstream stream broke off")
            }
            delay(reconnectDelaysMs[attempt++])
            try {
                val next = planContinuation(id, plan, position, length.endInclusive)
                    ?: throw IOException("Upstream stream broke off")
                requestUpstream(id, next) { upstream ->
                    val answer = if (upstream.code == 200) lengthOf(id, next, upstream) else null
                    if (answer !is StreamLength.Estimated) throw IOException("Upstream answered ${upstream.code}")
                    write(answer, answer.open(upstream))
                    // A server that promised too much breaks the connection at the end of the song.
                    val hasMore = length.start + written > position
                    if (!hasMore && latest.secondsLeft(position - latest.start) < SONG_END_SECONDS) isOver = true
                }
            } catch (e: ClosedByteChannelException) {
                throw e
            } catch (e: UnsafeStreamException) {
                throw e
            } catch (e: IOException) {
                Timber.d(e, "$proxyTag could not continue a stream yet")
            }
        }
        return written
    }

    /** @property failure Set when upstream broke off, rather than reaching the end of its data or the limit. */
    private class Copied(val bytes: Long, val failure: IOException?)

    private suspend fun ByteWriteChannel.copyFrom(
        input: InputStream,
        plan: StreamPlan.Upstream,
        limit: Long = Long.MAX_VALUE
    ): Copied {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var copied = 0L
        while (copied < limit) {
            val read = try {
                input.read(buffer, 0, minOf(buffer.size.toLong(), limit - copied).toInt())
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                return Copied(copied, e)
            }
            if (read == -1) break
            writeFully(buffer, 0, read)
            // Ktor would hold back up to 1 MB, a minute of music, before the player gets any of it.
            flush()
            copied += read
            onStreamed(plan, read)
        }
        return Copied(copied, failure = null)
    }

    private suspend fun ByteWriteChannel.writeZeros(count: Long) {
        val zeros = ByteArray(minOf(COPY_BUFFER_BYTES.toLong(), count.coerceAtLeast(0L)).toInt())
        var remaining = count
        while (remaining > 0) {
            val size = minOf(zeros.size.toLong(), remaining).toInt()
            writeFully(zeros, 0, size)
            remaining -= size
        }
    }
}
