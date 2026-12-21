package com.lostf1sh.pixelplayeross.data.stream

import android.net.Uri
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import timber.log.Timber
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Abstract base class for local HTTP proxy servers that stream cloud music audio.
 *
 * Subclasses define the route, ID type, validation, allowed hosts, and URL resolution.
 * The base class handles the full Ktor CIO server lifecycle, URL caching, and OkHttp
 * proxying with security checks via [CloudStreamSecurity].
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
    /** Resolve the actual streaming URL for the given song ID */
    protected abstract suspend fun resolveStreamUrl(id: K): String?

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var actualPort: Int = 0
    private val proxyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var startJob: Job? = null

    /** Redirects are followed hop by hop in [CloudStreamSecurity.executeSafeStreamCall]. */
    private val streamingClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .readTimeout(STREAM_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(CloudStreamSecurity.createSafeStreamDns(okHttpClient.dns))
            .build()
    }

    @Volatile
    private var sessionToken: String = ""

    private val urlCache = ConcurrentHashMap<Any, CachedUrl>()

    private data class CachedUrl(val url: String, val timestamp: Long, val expirationMs: Long) {
        fun isExpired(): Boolean = System.currentTimeMillis() - timestamp > expirationMs
    }

    private companion object {
        const val STREAM_READ_TIMEOUT_SECONDS = 60L
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val MAX_URL_CACHE_ENTRIES = 256
    }

    /**
     * The upstream request for one player request: [url], plus the `Range` header to send.
     * [unsatisfiableLength] set means the requested range starts past the end of a stream of that
     * length, and the proxy answers 416 without calling upstream.
     */
    protected open class StreamPlan(
        val url: String,
        val rangeHeader: String?,
        val unsatisfiableLength: Long? = null
    )

    /**
     * How the proxy rewrites an upstream answer: status 206 when [partial], exactly
     * [contentLength] bytes (cut, or padded with zeros when upstream ends early) after skipping
     * [skipBytes] of the possibly [transform]ed upstream body.
     */
    protected class StreamShape(
        val partial: Boolean,
        val contentLength: Long,
        val contentRange: String?,
        val skipBytes: Long = 0L,
        val transform: ((InputStream) -> InputStream)? = null
    )

    fun isReady(): Boolean = actualPort > 0

    /** True only for loopback URLs served by this proxy's currently bound port. */
    fun isProxyUri(uri: Uri): Boolean {
        val port = actualPort
        return port > 0 &&
            uri.scheme.equals("http", ignoreCase = true) &&
            uri.host == "127.0.0.1" &&
            uri.port == port
    }

    fun startIfNeeded() {
        if (isReady() || startJob?.isActive == true) return
        start()
    }

    suspend fun awaitReady(timeoutMs: Long = 10_000L): Boolean {
        if (isReady()) return true
        val stepMs = 50L
        var elapsed = 0L
        while (elapsed < timeoutMs) {
            if (isReady()) return true
            delay(stepMs)
            elapsed += stepMs
        }
        return false
    }

    suspend fun ensureReady(timeoutMs: Long = 10_000L): Boolean {
        startIfNeeded()
        return awaitReady(timeoutMs)
    }

    fun getProxyUrl(id: K): String {
        if (actualPort == 0) return ""
        if (!validateId(id)) return ""
        return "http://127.0.0.1:$actualPort$routePrefix/${formatIdForUrl(id)}?t=$sessionToken"
    }

    /**
     * Parse a cloud URI (e.g. "navidrome://song-id" or "jellyfin://item-id") and return
     * the local proxy URL. Returns null if the URI doesn't match this proxy's scheme.
     */
    fun resolveUri(uriString: String): String? {
        val uri = Uri.parse(uriString)
        if (uri.scheme != uriScheme) return null
        val rawId = extractIdFromUri(uri) ?: return null
        val id = parseRouteParam(rawId) ?: return null
        if (!validateId(id)) return null
        return getProxyUrl(id)
    }

    fun start() {
        startJob?.cancel()
        startJob = proxyScope.launch {
            try {
                sessionToken = generateSessionToken()
                val createdServer = createServer(0)
                createdServer.start(wait = false)
                server = createdServer
                actualPort = createdServer.engine.resolvedConnectors().first().port
                Timber.d("$proxyTag started on port $actualPort")
            } catch (_: CancellationException) {
                Timber.d("$proxyTag start cancelled")
            } catch (e: Exception) {
                Timber.e(e, "Failed to start $proxyTag")
            }
        }
    }

    fun stop() {
        startJob?.cancel()
        startJob = null
        val serverToStop = server
        server = null
        actualPort = 0
        sessionToken = ""
        urlCache.clear()
        proxyScope.coroutineContext.cancelChildren()
        if (serverToStop != null) {
            proxyScope.launch {
                runCatching { serverToStop.stop(1000, 2000) }
                Timber.d("$proxyTag stopped")
            }
        } else {
            Timber.d("$proxyTag stopped")
        }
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
    private fun isAuthorized(provided: String?): Boolean {
        val expected = sessionToken
        if (expected.isEmpty() || provided.isNullOrEmpty()) return false
        return MessageDigest.isEqual(
            provided.toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8)
        )
    }

    protected fun clearUrlCache() {
        urlCache.clear()
    }

    internal fun urlCacheSize(): Int = urlCache.size

    protected suspend fun getOrFetchStreamUrl(id: K): String? = cachedStreamUrl(id) { resolveStreamUrl(id) }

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

    /** The upstream request for a player request for [id] with the validated [range]. */
    protected open suspend fun planStream(
        id: K,
        range: CloudStreamSecurity.RangeHeaderValidation
    ): StreamPlan? = getOrFetchStreamUrl(id)?.let { StreamPlan(it, range.normalizedHeader) }

    /** A rewrite of [upstream] (status 200/206, audio) for [plan], or null to pass it through. */
    protected open fun shapeResponse(id: K, plan: StreamPlan, upstream: Response): StreamShape? = null

    /** Called once the response for [plan] is finished, failed or abandoned. */
    protected open fun onStreamFinished(id: K, plan: StreamPlan) {}

    private fun pruneUrlCache() {
        val now = System.currentTimeMillis()
        val iterator = urlCache.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.timestamp > entry.value.expirationMs) {
                iterator.remove()
            }
        }
        if (urlCache.size >= MAX_URL_CACHE_ENTRIES) {
            val oldestKeys = urlCache.entries
                .sortedBy { it.value.timestamp }
                .take(urlCache.size - MAX_URL_CACHE_ENTRIES / 2)
                .map { it.key }
            oldestKeys.forEach { urlCache.remove(it) }
        }
    }

    private fun createServer(port: Int): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> {
        return embeddedServer(CIO, port = port, host = "127.0.0.1") {
            routing {
                get(routePath) {
                    if (!isAuthorized(call.request.queryParameters["t"])) {
                        call.respond(HttpStatusCode.NotFound, "Not found")
                        return@get
                    }
                    val rawParam = call.parameters[routeParamName]
                    val id = rawParam?.let { parseRouteParam(it) }
                    if (id == null || !validateId(id)) {
                        call.respond(HttpStatusCode.BadRequest, "Invalid ID")
                        return@get
                    }

                    try {
                        val rangeValidation = CloudStreamSecurity.validateRangeHeader(
                            call.request.headers["Range"]
                        )
                        if (!rangeValidation.isValid) {
                            call.respond(
                                HttpStatusCode(416, "Range Not Satisfiable"),
                                "Invalid range header"
                            )
                            return@get
                        }

                        val plan = planStream(id, rangeValidation)
                        if (plan == null || plan.url.isBlank()) {
                            call.respond(HttpStatusCode.NotFound, "No stream URL available")
                            return@get
                        }
                        try {
                            servePlan(call, id, plan)
                        } finally {
                            onStreamFinished(id, plan)
                        }
                    } catch (e: Exception) {
                        val msg = e.toString()
                        if (msg.contains("ChannelWriteException") ||
                            msg.contains("ClosedChannelException") ||
                            msg.contains("Broken pipe") ||
                            msg.contains("JobCancellationException")
                        ) {
                        } else {
                            Timber.w(e, "$proxyTag stream failed")
                            if (!call.response.isCommitted) {
                                runCatching {
                                    call.respond(HttpStatusCode.BadGateway, "Upstream stream request failed")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun servePlan(call: ApplicationCall, id: K, plan: StreamPlan) {
        plan.unsatisfiableLength?.let { length ->
            call.response.header("Content-Range", "bytes */$length")
            call.respond(HttpStatusCode(416, "Range Not Satisfiable"), "Range not satisfiable")
            return
        }
        val streamUrl = plan.url
        val upstreamHosts = allowedHostSuffixesFor(id)
        if (!CloudStreamSecurity.isSafeRemoteStreamUrl(
                url = streamUrl,
                allowedHostSuffixes = upstreamHosts,
                allowHttpForAllowedHosts = true
            )
        ) {
            call.respond(HttpStatusCode.BadGateway, "Rejected upstream stream URL")
            return
        }

        val requestBuilder = Request.Builder().url(streamUrl)
        plan.rangeHeader?.let { requestBuilder.header("Range", it) }
        upstreamHeaders().forEach { (name, value) -> requestBuilder.header(name, value) }

        val response = withContext(Dispatchers.IO) {
            CloudStreamSecurity.executeSafeStreamCall(
                client = streamingClient,
                initialRequest = requestBuilder.build(),
                allowedHostSuffixes = upstreamHosts,
                allowHttpForAllowedHosts = true
            )
        }

        response.use { upstream ->
            if (upstream.code != 200 && upstream.code != 206) {
                call.respond(
                    CloudStreamSecurity.mapUpstreamStatusToProxyStatus(upstream.code),
                    "Upstream stream request failed"
                )
                return
            }

            val contentTypeHeader = upstream.header("Content-Type")
            if (!CloudStreamSecurity.isSupportedAudioContentType(contentTypeHeader)) {
                call.respond(HttpStatusCode.BadGateway, "Unsupported stream content type")
                return
            }

            val shape = shapeResponse(id, plan, upstream)
            val contentLength = shape?.contentLength?.toString() ?: upstream.header("Content-Length")
            if (!CloudStreamSecurity.isAcceptableContentLength(contentLength)) {
                call.respond(HttpStatusCode(413, "Payload Too Large"), "Stream content too large")
                return
            }

            val responseContentType = contentTypeHeader
                ?.substringBefore(';')
                ?.trim()
                ?.let { raw -> runCatching { ContentType.parse(raw) }.getOrNull() }
                ?: ContentType.Audio.Any

            val partial = shape?.partial ?: (upstream.code == 206)
            call.response.status(if (partial) HttpStatusCode.PartialContent else HttpStatusCode.OK)
            // A shaped stream serves any range itself, whatever the server supports.
            call.response.header(
                "Accept-Ranges",
                if (shape != null) "bytes" else upstream.header("Accept-Ranges") ?: "bytes"
            )
            contentLength?.let { call.response.header("Content-Length", it) }
            (if (shape != null) shape.contentRange else upstream.header("Content-Range"))
                ?.let { call.response.header("Content-Range", it) }

            val body = upstream.body
            call.respondBytesWriter(contentType = responseContentType) {
                withContext(Dispatchers.IO) {
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    if (shape == null) {
                        body.byteStream().use { input ->
                            var bytesRead: Int
                            while (input.read(buffer).also { bytesRead = it } != -1) {
                                writeFully(buffer, 0, bytesRead)
                            }
                        }
                    } else {
                        val raw = body.byteStream()
                        (shape.transform?.invoke(raw) ?: raw).use { input ->
                            var remaining = shape.contentLength
                            if (skipFully(input, shape.skipBytes, buffer)) {
                                while (remaining > 0) {
                                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                    if (read == -1) break
                                    writeFully(buffer, 0, read)
                                    remaining -= read
                                }
                            }
                            // The length is promised up front (often an estimate): a stream that
                            // ends early is padded so the player sees a clean end.
                            if (remaining > 0) {
                                buffer.fill(0)
                                while (remaining > 0) {
                                    val count = minOf(buffer.size.toLong(), remaining).toInt()
                                    writeFully(buffer, 0, count)
                                    remaining -= count
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Reads and drops [count] bytes; false when the stream ends first. */
    private fun skipFully(input: InputStream, count: Long, buffer: ByteArray): Boolean {
        var remaining = count
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read == -1) return false
            remaining -= read
        }
        return true
    }
}
