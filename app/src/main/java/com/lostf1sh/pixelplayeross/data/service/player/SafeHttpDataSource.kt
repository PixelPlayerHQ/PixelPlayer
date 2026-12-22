package com.lostf1sh.pixelplayeross.data.service.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.lostf1sh.pixelplayeross.data.radio.RadioUrlValidator
import com.lostf1sh.pixelplayeross.data.stream.CloudStreamSecurity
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
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Media3 [HttpDataSource] that hardens external HTTP/HTTPS playback (internet radio & HLS)
 * against SSRF while allowing the app's own local `CloudStreamProxy` loopback URIs.
 *
 * - External URLs must pass [RadioUrlValidator.isSafePublicHttpUrl] and every DNS-resolved
 *   [InetAddress] must be globally routable ([RadioUrlValidator.isPublicAddress]).
 * - Redirects (including `http <-> https`, which internet radio stations rely on) are followed
 *   manually hop-by-hop up to [CloudStreamSecurity.MAX_REDIRECT_HOPS], validating every target
 *   URL/IP and stripping sensitive headers on cross-origin hops.
 * - Local `CloudStreamProxy` URIs ([isAllowedLoopbackUri]) connect directly to loopback without
 *   following redirects (their upstream security is enforced inside `CloudStreamProxy`).
 */
@OptIn(UnstableApi::class)
internal class SafeHttpDataSource(
    private val publicClient: OkHttpClient,
    private val loopbackClient: OkHttpClient,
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
        private val publicClient: OkHttpClient by lazy {
            baseClientProvider().newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .dns(PublicOnlyDns(dns))
                .build()
        }

        private val loopbackClient: OkHttpClient by lazy {
            baseClientProvider().newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
        }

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

        if (!activeResponse.isSuccessful) {
            val headers = activeResponse.headers.toMultimap()
            val errorBody = runCatching {
                activeResponse.peekBody(MAX_ERROR_BODY_BYTES).bytes()
            }.getOrNull() ?: ByteArray(0)
            closeConnectionQuietly()
            if (code == 416 && dataSpec.position == 0L) {
                throw HttpDataSource.InvalidResponseCodeException(
                    code,
                    activeResponse.message,
                    IOException("Unsatisfiable range"),
                    headers,
                    dataSpec,
                    errorBody,
                )
            }
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                activeResponse.message,
                null,
                headers,
                dataSpec,
                errorBody,
            )
        }

        val body = activeResponse.body
        responseStream = body.byteStream()

        val contentLength = body.contentLength()
        bytesToRead = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            contentLength >= 0L -> contentLength
            else -> C.LENGTH_UNSET.toLong()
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

    private fun executeWithValidatedRedirects(
        dataSpec: DataSpec,
        initialUrl: HttpUrl,
        allowLoopback: Boolean,
    ): Response {
        var currentUrl = initialUrl
        var stripSensitiveHeaders = false
        val client = if (allowLoopback) loopbackClient else publicClient

        for (hop in 0..maxRedirects) {
            val request = buildRequest(dataSpec, currentUrl, stripSensitiveHeaders)
            val hopResponse = try {
                client.newCall(request).execute()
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
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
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
            val addresses = delegate.lookup(hostname)
            val blocked = addresses.firstOrNull { !RadioUrlValidator.isPublicAddress(it) }
            if (blocked != null) {
                throw UnknownHostException("Blocked non-public address for $hostname")
            }
            return addresses
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_SECONDS = 10L
        const val READ_TIMEOUT_SECONDS = 15L
        const val MAX_ERROR_BODY_BYTES = 16L * 1024L
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val SENSITIVE_HEADERS = setOf("authorization", "proxy-authorization", "cookie")
    }
}
