package com.pixel.player.data.radio

import android.os.SystemClock
import com.pixel.player.BuildConfig
import com.pixel.player.data.network.executeCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** A Radio Browser server answered with an error that another server would answer the same way. */
class RadioBrowserRequestException(val code: Int, message: String) : IOException(message)

/**
 * HTTP access to the Radio Browser API with mirror discovery and failover.
 *
 * Every request names the app in its User-Agent, as the API asks. Mirrors are discovered once
 * per process (DNS first, then the servers list, then a built-in list) and a working one is kept
 * for the whole session; a mirror that fails is skipped for [FAILURE_COOL_DOWN_MS].
 */
@Singleton
class RadioBrowserClient @Inject constructor(
    baseClient: OkHttpClient,
) {
    private val client = baseClient.newBuilder()
        .readTimeout(12, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
            )
        }
        .build()

    private val discoveryMutex = Mutex()
    @Volatile private var hosts: List<String>? = null
    @Volatile private var currentHost: String? = null
    private val failedAt = ConcurrentHashMap<String, Long>()
    private val random = Random.Default

    /**
     * GETs `https://<mirror>/<path>` with [query] and returns the body. Network errors and server
     * errors move on to the next mirror; a 4xx answer is the request's fault and is thrown as is.
     */
    suspend fun get(path: String, query: Map<String, String> = emptyMap()): String =
        get(path.trim('/').split('/').filter { it.isNotEmpty() }, query)

    /**
     * GETs `https://<mirror>/<pathSegments>` with [query], encoding each segment verbatim so
     * caller-supplied ids cannot introduce `/` or `..` traversal.
     */
    suspend fun get(pathSegments: List<String>, query: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val candidates = RadioBrowserServers.attemptOrder(
            hosts = discoverHosts(),
            current = currentHost,
            recentlyFailed = recentlyFailedHosts(),
            random = random,
        )
        var lastError: IOException? = null
        for (host in candidates) {
            try {
                val body = execute(buildUrl(host, pathSegments, query))
                currentHost = host
                failedAt.remove(host)
                return@withContext body
            } catch (e: RadioBrowserRequestException) {
                if (e.code in 400..499 && e.code != 429) throw e
                lastError = e
            } catch (e: IOException) {
                lastError = e
            }
            Timber.tag(TAG).w(lastError, "Radio Browser mirror %s failed", host)
            failedAt[host] = SystemClock.elapsedRealtime()
            if (currentHost == host) currentHost = null
        }
        // Every mirror failed: look them up again next time, the list may have changed.
        hosts = null
        throw lastError ?: IOException("No Radio Browser server available")
    }

    private suspend fun execute(url: HttpUrl): String {
        val request = Request.Builder().url(url).get().build()
        return client.newCall(request).executeCancellable { response ->
            if (!response.isSuccessful) {
                throw RadioBrowserRequestException(response.code, "HTTP ${response.code} from ${url.host}")
            }
            readBoundedUtf8(response.body, MAX_RESPONSE_BYTES)
        }
    }

    internal fun buildUrl(host: String, pathSegments: List<String>, query: Map<String, String>): HttpUrl {
        val builder = HttpUrl.Builder().scheme("https").host(host)
        pathSegments.forEach { segment ->
            require(segment.isNotEmpty() && segment != "." && segment != ".." && '/' !in segment && '\\' !in segment) {
                "Invalid Radio Browser path segment: $segment"
            }
            builder.addPathSegment(segment)
        }
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private fun recentlyFailedHosts(): Set<String> {
        val now = SystemClock.elapsedRealtime()
        return failedAt.filterValues { now - it < FAILURE_COOL_DOWN_MS }.keys
    }

    private suspend fun discoverHosts(): List<String> {
        hosts?.let { return it }
        return discoveryMutex.withLock {
            hosts ?: (lookUpHostsByDns().ifEmpty { lookUpHostsFromServerList() }
                .ifEmpty { RadioBrowserServers.FALLBACK_HOSTS })
                .also { hosts = it }
        }
    }

    /** Each address behind the discovery name, reverse resolved to the mirror's own name. */
    private fun lookUpHostsByDns(): List<String> = runCatching {
        val names = InetAddress.getAllByName(RadioBrowserServers.DISCOVERY_HOST).map { address ->
            InetAddress.getByAddress(address.address).canonicalHostName
        }
        RadioBrowserServers.normalize(names)
    }.onFailure { Timber.tag(TAG).w(it, "Radio Browser DNS discovery failed") }
        .getOrDefault(emptyList())

    private suspend fun lookUpHostsFromServerList(): List<String> = runCatching {
        val url = buildUrl(RadioBrowserServers.DISCOVERY_HOST, listOf("json", "servers"), emptyMap())
        RadioBrowserServers.normalize(RadioBrowserParser.serverNames(execute(url)))
    }.onFailure { if (it is CancellationException) throw it }
        .onFailure { Timber.tag(TAG).w(it, "Radio Browser server list unavailable") }
        .getOrDefault(emptyList())

    internal companion object {
        const val TAG = "RadioBrowser"
        const val FAILURE_COOL_DOWN_MS = 5 * 60 * 1000L
        const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024L
        const val USER_AGENT =
            "PixelPlayer/${BuildConfig.VERSION_NAME} (Android; +https://github.com/PixelPlayerHQ/PixelPlayer)"

        /** Reads at most [maxBytes] from [body] as UTF-8, rejecting oversized payloads before OOM. */
        fun readBoundedUtf8(body: okhttp3.ResponseBody, maxBytes: Long = MAX_RESPONSE_BYTES): String {
            val declaredLength = body.contentLength()
            if (declaredLength > maxBytes) {
                throw IOException("Radio Browser response too large: $declaredLength bytes")
            }
            val source = body.source()
            if (source.request(maxBytes + 1)) {
                throw IOException("Radio Browser response exceeded $maxBytes bytes")
            }
            return source.readUtf8()
        }
    }
}
