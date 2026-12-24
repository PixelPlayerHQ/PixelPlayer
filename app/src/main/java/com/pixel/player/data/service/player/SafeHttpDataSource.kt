package com.pixel.player.data.service.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.pixel.player.data.radio.RadioUrlValidator
import com.pixel.player.data.stream.CloudStreamSecurity
import com.pixel.player.data.stream.StreamLength
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Media3 [HttpDataSource] that hardens external HTTP/HTTPS playback (internet radio & HLS)
 * against SSRF while allowing the app's own local `CloudStreamProxy` loopback URIs.
 *
 * - External URLs must pass [RadioUrlValidator.isSafePublicHttpUrl], and only addresses that pass
 *   [RadioUrlValidator.isAllowedDnsAnswer] are connected to.
 * - Redirects (including `http <-> https`, which internet radio stations rely on) are followed
 *   manually hop-by-hop up to [CloudStreamSecurity.MAX_REDIRECT_HOPS], validating every target
 *   URL/IP and stripping sensitive headers on cross-origin hops.
 * - Local `CloudStreamProxy` URIs ([isAllowedLoopbackUri]) connect directly to loopback without
 *   following redirects (their upstream security is enforced inside `CloudStreamProxy`).
 *
 * The length it reports, and so whether the player can seek, is the one [StreamLength] reads from
 * the answer.
 */
@OptIn(UnstableApi::class)
internal class SafeHttpDataSource(
    private val publicClient: Lazy<OkHttpClient>,
    private val loopbackClient: Lazy<OkHttpClient>,
    private val isAllowedLoopbackUri: (Uri) -> Boolean,
    private val defaultRequestProperties: HttpDataSource.RequestProperties = HttpDataSource.RequestProperties(),
    private val maxRedirects: Int = CloudStreamSecurity.MAX_REDIRECT_HOPS,
) : BaseDataSource(/* isNetwork= */ true), HttpDataSource {

    class Factory(
        private val baseClientProvider: () -> OkHttpClient,
        private val isAllowedLoopbackUri: (Uri) -> Boolean,
        private val dns: Dns = Dns.SYSTEM,
    ) : HttpDataSource.Factory {
        constructor(
            baseClient: OkHttpClient,
            isAllowedLoopbackUri: (Uri) -> Boolean,
            dns: Dns = Dns.SYSTEM,
        ) : this(
            baseClientProvider = { baseClient },
            isAllowedLoopbackUri = isAllowedLoopbackUri,
            dns = dns,
        )

        private val defaultRequestProperties = HttpDataSource.RequestProperties()

        // Deferred until an HTTP/HTTPS stream is actually opened so local-only playback never
        // constructs OkHttpClient / SSLContext / connection pools during ExoPlayer startup.
        private val publicClient = lazy {
            newClient().readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS).dns(PublicOnlyDns(dns)).build()
        }

        // The proxy limits how long a server may stay silent. It can take longer until the player
        // gets its first byte, when everything before the one it asked for has to be dropped.
        private val loopbackClient = lazy {
            newClient().readTimeout(LOOPBACK_READ_TIMEOUT_MINUTES, TimeUnit.MINUTES).build()
        }

        /** With its own dispatcher, so that a stream never queues behind artwork or sync requests. */
        private fun newClient(): OkHttpClient.Builder = baseClientProvider().newBuilder()
            .dispatcher(Dispatcher())
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)

        override fun createDataSource(): HttpDataSource = SafeHttpDataSource(
            publicClient = publicClient,
            loopbackClient = loopbackClient,
            isAllowedLoopbackUri = isAllowedLoopbackUri,
            defaultRequestProperties = defaultRequestProperties,
        )

        override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }
    }

    private val requestProperties = HttpDataSource.RequestProperties()

    private var currentDataSpec: DataSpec? = null
    private var response: Response? = null
    private var responseStream: InputStream? = null
    private var opened = false
    private var bytesToRead: Long = C.LENGTH_UNSET.toLong()
    private var bytesRead: Long = 0L

    override fun open(dataSpec: DataSpec): Long {
        currentDataSpec = dataSpec
        bytesRead = 0L
        bytesToRead = 0L
        transferInitializing(dataSpec)

        val initialUri = dataSpec.uri
        val allowLoopback = isAllowedLoopbackUri(initialUri)
        val initialUrl = initialUri.toString().toHttpUrlOrNull()
            ?: throw openException("Invalid HTTP URL: $initialUri", dataSpec)

        if (!allowLoopback && !RadioUrlValidator.isSafePublicHttpUrl(initialUrl)) {
            throw openException("Blocked non-public HTTP URL: ${initialUrl.host}", dataSpec)
        }

        val activeResponse = executeWithValidatedRedirects(dataSpec, initialUrl, allowLoopback)
        response = activeResponse
        val code = activeResponse.code

        if (code == HTTP_RANGE_NOT_SATISFIABLE && startsAtEnd(activeResponse, dataSpec.position)) {
            opened = true
            transferStarted(dataSpec)
            return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else 0L
        }
        if (!activeResponse.isSuccessful) {
            val headers = activeResponse.headers.toMultimap()
            val errorBody = runCatching {
                activeResponse.peekBody(MAX_ERROR_BODY_BYTES).bytes()
            }.getOrNull() ?: ByteArray(0)
            closeConnectionQuietly()
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                activeResponse.message,
                if (code == HTTP_RANGE_NOT_SATISFIABLE) {
                    DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
                } else {
                    null
                },
                headers,
                dataSpec,
                errorBody,
            )
        }

        val stream = activeResponse.body.byteStream()
        responseStream = stream

        // A 200 answer to a range request holds the whole stream.
        val leadingBytes = if (code == HTTP_OK) dataSpec.position else 0L
        val length = StreamLength.of(activeResponse)
        bytesToRead = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            length is StreamLength.Exact -> (length.bytes - leadingBytes).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }
        try {
            skipFully(stream, leadingBytes, dataSpec)
        } catch (e: IOException) {
            closeConnectionQuietly()
            throw e
        }

        opened = true
        transferStarted(dataSpec)
        return bytesToRead
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val remaining = bytesToRead
        var maxRead = length
        if (remaining != C.LENGTH_UNSET.toLong()) {
            val left = remaining - bytesRead
            if (left <= 0L) return C.RESULT_END_OF_INPUT
            maxRead = min(maxRead.toLong(), left).toInt()
        }
        val stream = responseStream ?: return C.RESULT_END_OF_INPUT
        val read = try {
            stream.read(buffer, offset, maxRead)
        } catch (e: IOException) {
            val spec = currentDataSpec
            if (spec != null) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    spec,
                    HttpDataSource.HttpDataSourceException.TYPE_READ,
                )
            }
            throw e
        }
        if (read == -1) return C.RESULT_END_OF_INPUT
        bytesRead += read
        bytesTransferred(read)
        return read
    }

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
        }
        closeConnectionQuietly()
        currentDataSpec = null
    }

    override fun getUri(): Uri? = response?.request?.url?.toString()?.toUri() ?: currentDataSpec?.uri

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): Map<String, List<String>> =
        response?.headers?.toMultimap() ?: emptyMap()

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    /** Whether [response] refused a range only because it starts right at the end of the stream. */
    private fun startsAtEnd(response: Response, position: Long): Boolean =
        response.header("Content-Range")?.substringAfter("bytes */", "")?.toLongOrNull() == position

    private fun skipFully(stream: InputStream, count: Long, dataSpec: DataSpec) {
        if (count <= 0L) return
        val buffer = ByteArray(SKIP_BUFFER_BYTES)
        var remaining = count
        while (remaining > 0L) {
            val read = try {
                if (Thread.interrupted()) throw InterruptedIOException()
                stream.read(buffer, 0, min(buffer.size.toLong(), remaining).toInt())
            } catch (e: IOException) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    dataSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN,
                )
            }
            if (read == -1) {
                throw HttpDataSource.HttpDataSourceException(
                    dataSpec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN,
                )
            }
            remaining -= read
        }
    }

    /**
     * Waits for the answer in a way that the player can interrupt. It does so when the user seeks
     * again, and the next request only starts once this one is over.
     */
    private fun execute(call: Call): Response {
        val result = CompletableFuture<Response>()
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                result.completeExceptionally(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (!result.complete(response)) response.close()
            }
        })
        return try {
            result.get()
        } catch (_: InterruptedException) {
            call.cancel()
            // The answer can have come in at the same moment.
            if (!result.cancel(false)) result.whenComplete { response, _ -> response?.close() }
            throw InterruptedIOException()
        } catch (e: ExecutionException) {
            throw e.cause as? IOException ?: IOException(e.cause)
        }
    }

    private fun executeWithValidatedRedirects(
        dataSpec: DataSpec,
        initialUrl: HttpUrl,
        allowLoopback: Boolean,
    ): Response {
        var currentUrl = initialUrl
        var stripSensitiveHeaders = false
        val client = (if (allowLoopback) loopbackClient else publicClient).value

        for (hop in 0..maxRedirects) {
            val request = buildRequest(dataSpec, currentUrl, stripSensitiveHeaders)
            val hopResponse = try {
                execute(client.newCall(request))
            } catch (e: IOException) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    e,
                    dataSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN,
                )
            }
            if (hopResponse.code !in REDIRECT_CODES) {
                return hopResponse
            }
            val location = hopResponse.header("Location")
            hopResponse.close()

            if (allowLoopback) {
                throw openException("Unexpected redirect from local stream proxy", dataSpec)
            }
            if (hop >= maxRedirects || location.isNullOrBlank()) {
                throw openException("Too many or invalid redirects ($hop)", dataSpec)
            }
            val nextUrl = currentUrl.resolve(location)
                ?: throw openException("Unresolvable redirect target", dataSpec)
            if (!RadioUrlValidator.isSafePublicHttpUrl(nextUrl)) {
                throw openException("Blocked redirect to non-public host: ${nextUrl.host}", dataSpec)
            }
            if (!sameOrigin(currentUrl, nextUrl)) {
                stripSensitiveHeaders = true
            }
            currentUrl = nextUrl
        }
        throw openException("Exceeded redirect limit ($maxRedirects)", dataSpec)
    }

    private fun buildRequest(
        dataSpec: DataSpec,
        url: HttpUrl,
        stripSensitiveHeaders: Boolean,
    ): Request {
        val builder = Request.Builder().url(url)
        val mergedHeaders = LinkedHashMap<String, String>()
        mergedHeaders.putAll(defaultRequestProperties.snapshot)
        mergedHeaders.putAll(requestProperties.snapshot)
        mergedHeaders.putAll(dataSpec.httpRequestHeaders)

        for ((name, value) in mergedHeaders) {
            if (stripSensitiveHeaders && name.lowercase() in SENSITIVE_HEADERS) continue
            builder.header(name, value)
        }

        buildRangeHeader(dataSpec.position, dataSpec.length)?.let { range ->
            builder.header("Range", range)
        }

        if (!dataSpec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)) {
            builder.header("Accept-Encoding", "identity")
        }

        val bodyBytes = dataSpec.httpBody
        val requestBody = when {
            bodyBytes != null -> bodyBytes.toRequestBody(null)
            dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST -> ByteArray(0).toRequestBody("application/octet-stream".toMediaTypeOrNull())
            else -> null
        }
        builder.method(dataSpec.httpMethodString, requestBody)
        return builder.build()
    }

    private fun closeConnectionQuietly() {
        runCatching { responseStream?.close() }
        responseStream = null
        runCatching { response?.close() }
        response = null
    }

    private fun openException(message: String, dataSpec: DataSpec): HttpDataSource.HttpDataSourceException =
        HttpDataSource.HttpDataSourceException(
            IOException(message),
            dataSpec,
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN,
        )

    private fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme == b.scheme && a.host.equals(b.host, ignoreCase = true) && a.port == b.port

    private fun buildRangeHeader(position: Long, length: Long): String? {
        if (position == 0L && length == C.LENGTH_UNSET.toLong()) return null
        val start = position.coerceAtLeast(0L)
        return if (length != C.LENGTH_UNSET.toLong()) {
            "bytes=$start-${start + length - 1L}"
        } else {
            "bytes=$start-"
        }
    }

    internal class PublicOnlyDns(private val delegate: Dns = Dns.SYSTEM) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val allowed = delegate.lookup(hostname).filter(RadioUrlValidator::isAllowedDnsAnswer)
            if (allowed.isEmpty()) throw UnknownHostException("Blocked non-public address for $hostname")
            return allowed
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_SECONDS = 10L
        const val READ_TIMEOUT_SECONDS = 15L
        const val LOOPBACK_READ_TIMEOUT_MINUTES = 5L
        const val MAX_ERROR_BODY_BYTES = 16L * 1024L
        const val SKIP_BUFFER_BYTES = 16 * 1024
        const val HTTP_OK = 200
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val SENSITIVE_HEADERS = setOf("authorization", "proxy-authorization", "cookie")
    }
}
