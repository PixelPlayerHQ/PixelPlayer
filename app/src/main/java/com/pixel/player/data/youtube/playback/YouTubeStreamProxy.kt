package com.pixel.player.data.youtube.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import com.pixel.player.data.stream.CloudStreamProxy
import com.pixel.player.data.stream.CloudStreamSecurity
import com.pixel.player.data.stream.StreamLength
import com.pixel.player.data.youtube.YouTubeAudioQuality
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.http.HttpStatusCode
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Response
import timber.log.Timber

/** The network that streams go over. */
@Singleton
class YouTubeStreamNetwork @Inject constructor(@ApplicationContext context: Context) {
    private val connectivityManager = context.getSystemService(ConnectivityManager::class.java)

    /** Another number for every network, also for the same Wi-Fi after it was gone. 0 without one. */
    fun id(): Long = connectivityManager.activeNetwork?.networkHandle ?: 0L

    /** As Android rates it: a Wi-Fi hotspot can be metered. */
    fun isMetered(): Boolean = connectivityManager.isActiveNetworkMetered
}

/** The song [videoId] as one data source of the player reads it, from opening it to its last seek. */
data class YouTubePlayKey(val videoId: String, val playId: Long)

/**
 * Local HTTP proxy server for the audio of `youtube://<videoId>` songs.
 *
 * A song is asked for in the pieces of [YouTubeStream.pieceFrom] and reaches the player as a whole.
 *
 * An address from YouTube works for some hours and only from the network that asked for it, so it
 * is kept per song, quality and network until shortly before it expires. When YouTube refuses it
 * anyway, the same request gets a new one, and the player notices nothing.
 *
 * The quality is chosen when the player opens a song. The file picked then stays for that
 * [YouTubePlayKey], because the same moment of the song is at another byte in another file. Two
 * players that read the same song, in a crossfade to itself, can have different files.
 *
 * Turning the beta off ends the running streams and forgets every address.
 */
@Singleton
class YouTubeStreamProxy @Inject constructor(
    private val resolver: YouTubeStreamResolver,
    private val preferences: YouTubeMusicPreferences,
    private val network: YouTubeStreamNetwork,
    private val usageMeter: YouTubeDataUsageMeter,
    @AppScope scope: CoroutineScope,
    okHttpClient: OkHttpClient,
) : CloudStreamProxy<YouTubePlayKey>(okHttpClient) {

    override val allowedHostSuffixes = setOf("googlevideo.com")

    /** The addresses are kept here, each as long as it says itself. */
    override val cacheExpirationMs = 0L

    override val proxyTag = "YouTubeStreamProxy"
    override val routePath = "/youtube/{play}"
    override val routeParamName = "play"
    override val uriScheme = YouTubeIds.SCHEME
    override val routePrefix = "/youtube"

    override fun parseRouteParam(value: String): YouTubePlayKey? {
        val videoId = value.substringBefore(KEY_SEPARATOR).takeIf(YouTubeIds::isVideoId) ?: return null
        val playId = value.substringAfter(KEY_SEPARATOR, "").toLongOrNull() ?: return null
        return YouTubePlayKey(videoId, playId)
    }

    override fun validateId(id: YouTubePlayKey): Boolean = YouTubeIds.isVideoId(id.videoId)
    override fun formatIdForUrl(id: YouTubePlayKey): String = "${id.videoId}$KEY_SEPARATOR${id.playId}"
    override fun extractIdFromUri(uri: Uri): String? =
        YouTubeIds.videoIdOf(uri.toString())?.let { formatIdForUrl(YouTubePlayKey(it, playId = 0L)) }

    /** The address of the song at [uriString] for the data source [playId]; null while the server is not running. */
    fun urlFor(uriString: String, playId: Long): String? =
        YouTubeIds.videoIdOf(uriString)?.let { getProxyUrl(YouTubePlayKey(it, playId)) }

    private data class StreamKey(val videoId: String, val quality: YouTubeAudioQuality, val networkId: Long)

    private class CachedStream(val stream: YouTubeStream, val expiresAtMs: Long)

    /** Guarded by itself. */
    private val streams = object : LinkedHashMap<StreamKey, CachedStream>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<StreamKey, CachedStream>) = size > MAX_STREAMS
    }

    /** Lets the player wait for the answer that warming up the same song has already asked for. */
    private val resolving = Array(16) { Mutex() }

    /** What one data source reads. */
    private class Play(val quality: YouTubeAudioQuality) {
        @Volatile var stream: YouTubeStream? = null

        /** The player has bytes of [stream]: there is no way to another file without opening the song again. */
        @Volatile var hasStarted = false
    }

    /** Guarded by itself. Outlives a stop: a paused song goes on in the file it was opened with. */
    private val plays = object : LinkedHashMap<YouTubePlayKey, Play>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<YouTubePlayKey, Play>) = size > MAX_PLAYS
    }

    private class YouTubeStreamPlan(
        val play: Play,
        val stream: YouTubeStream,
        /** What the player asked for and has not got yet, from the first to the last byte. */
        val start: Long,
        val end: Long,
        val isMetered: Boolean,
        /** How many addresses were refused for this request before. */
        val refusals: Int = 0,
    ) : StreamPlan.Upstream(stream.url, stream.pieceFrom(start, end))

    @VisibleForTesting
    internal var elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime

    init {
        scope.launch {
            preferences.enabled.distinctUntilChanged().drop(1).filterNot { it }.collect { stop() }
        }
    }

    override suspend fun planStream(id: YouTubePlayKey, range: CloudStreamSecurity.RangeHeaderValidation): StreamPlan =
        planFor(id.videoId, playOf(id), refusals = 0) { length ->
            if (range.isSuffixRange) {
                (length - (range.endInclusive ?: 0L)).coerceAtLeast(0L)..<length
            } else {
                (range.startInclusive ?: 0L)..minOf(range.endInclusive ?: Long.MAX_VALUE, length - 1)
            }
        }

    /** @param bytesOf The bytes the player wants of a file of the given length. */
    private suspend fun planFor(videoId: String, play: Play, refusals: Int, bytesOf: (length: Long) -> LongRange): StreamPlan = try {
        val started = play.stream?.takeIf { play.hasStarted }
        val stream = streamOf(videoId, play.quality, started)
        val bytes = bytesOf(stream.contentLength)
        when {
            started != null && !stream.isSameFile(started) ->
                StreamPlan.Refused(HttpStatusCode.Conflict, mapOf(YOUTUBE_PROBLEM_HEADER to YOUTUBE_RELOAD), "The file is gone")
            bytes.isEmpty() -> StreamPlan.PastEnd(stream.contentLength)
            else -> {
                play.stream = stream
                YouTubeStreamPlan(play, stream, bytes.first, bytes.last, network.isMetered(), refusals)
            }
        }
    } catch (e: YouTubeException) {
        refused(e)
    }

    private fun refused(failure: YouTubeException): StreamPlan.Refused {
        Timber.w("YouTube stream refused: %s %s", failure.problem, failure.message)
        return StreamPlan.Refused(
            status = failure.problem.proxyStatus,
            headers = mapOf(YOUTUBE_PROBLEM_HEADER to failure.problem.name),
            message = failure.message.orEmpty(),
        )
    }

    /** A new address, then one for a new visitor, then one from another client. */
    override suspend fun planAfterRefusal(id: YouTubePlayKey, plan: StreamPlan.Upstream, status: Int): StreamPlan? {
        if (status != 403 && status != 410) return null
        val refusedPlan = plan as YouTubeStreamPlan
        Timber.w("YouTube answered %d to the stream of %s", status, refusedPlan.stream.client)
        synchronized(streams) { streams.values.removeAll { it.stream.url == refusedPlan.stream.url } }
        when (refusedPlan.refusals) {
            0 -> Unit
            1 -> try {
                resolver.replaceVisitor()
            } catch (e: YouTubeException) {
                return refused(e)
            }
            2 -> resolver.askLast(refusedPlan.stream.client)
            else -> return refused(YouTubeException(YouTubeProblem.BLOCKED, "New addresses are refused"))
        }
        return planFor(id.videoId, refusedPlan.play, refusedPlan.refusals + 1) { length ->
            // Until the song has started, the new file can be a shorter one.
            val isWhole = refusedPlan.end == refusedPlan.stream.contentLength - 1
            refusedPlan.start..(if (isWhole) length - 1 else minOf(refusedPlan.end, length - 1))
        }
    }

    override fun lengthOf(id: YouTubePlayKey, plan: StreamPlan.Upstream, upstream: Response): StreamLength {
        if (upstream.code != 206) return super.lengthOf(id, plan, upstream)
        val youTubePlan = plan as YouTubeStreamPlan
        return StreamLength.Exact(youTubePlan.end - youTubePlan.start + 1)
    }

    override fun contentRangeOf(plan: StreamPlan.Upstream, upstream: Response): String? {
        if (upstream.code != 206) return null
        val youTubePlan = plan as YouTubeStreamPlan
        return "bytes ${youTubePlan.start}-${youTubePlan.end}/${youTubePlan.stream.contentLength}"
    }

    override suspend fun planNextPiece(plan: StreamPlan.Upstream): StreamPlan.Upstream? {
        val youTubePlan = plan as YouTubeStreamPlan
        val next = youTubePlan.start + YouTubeStream.PIECE_BYTES
        if (next > youTubePlan.end) return null
        resolver.ensureEnabled()
        return youTubePlan.run { YouTubeStreamPlan(play, stream, next, end, isMetered) }
    }

    override fun onStreamed(plan: StreamPlan.Upstream, byteCount: Int) {
        val youTubePlan = plan as YouTubeStreamPlan
        youTubePlan.play.hasStarted = true
        usageMeter.add(byteCount, youTubePlan.isMetered)
    }

    override fun onStopped() {
        synchronized(streams) { streams.clear() }
    }

    private suspend fun playOf(key: YouTubePlayKey): Play {
        synchronized(plays) { plays[key] }?.let { return it }
        val created = Play(currentQuality())
        return synchronized(plays) { plays.getOrPut(key) { created } }
    }

    private suspend fun currentQuality(): YouTubeAudioQuality =
        (if (network.isMetered()) preferences.mobileQuality else preferences.wifiQuality).first()

    private suspend fun streamOf(id: String, quality: YouTubeAudioQuality, started: YouTubeStream?): YouTubeStream {
        // Known addresses are not for use either while the beta is off.
        resolver.ensureEnabled()
        val key = StreamKey(id, quality, network.id())
        return resolving[Math.floorMod(key.hashCode(), resolving.size)].withLock {
            cached(key)?.takeIf { started == null || it.isSameFile(started) }
                ?: resolver.resolve(id, quality, started).also { stream ->
                    val expiresAtMs = elapsedRealtimeMs() + stream.expiresInMs - EXPIRY_MARGIN_MS
                    synchronized(streams) { streams[key] = CachedStream(stream, expiresAtMs) }
                }
        }
    }

    private fun cached(key: StreamKey): YouTubeStream? = synchronized(streams) {
        streams[key]?.takeIf { elapsedRealtimeMs() < it.expiresAtMs }?.stream
    }

    /** Asks for the address of a song that may play next, so that it starts at once. */
    suspend fun warmUp(uriString: String) {
        val id = YouTubeIds.videoIdOf(uriString) ?: return
        try {
            streamOf(id, currentQuality(), started = null)
        } catch (e: YouTubeException) {
            // The player asks again, and then it matters.
            Timber.d("Could not warm up %s: %s", id, e.problem)
        }
    }

    /** What brings the song at [uriString] to the loudness YouTube plays at; null when that is unknown. */
    suspend fun trackGainDb(uriString: String): Float? {
        val id = YouTubeIds.videoIdOf(uriString) ?: return null
        // Every file of a song is equally loud.
        val known = synchronized(streams) { streams.entries.lastOrNull { it.key.videoId == id }?.value?.stream }
        val stream = known ?: try {
            streamOf(id, currentQuality(), started = null)
        } catch (_: YouTubeException) {
            null
        }
        return stream?.loudnessDb?.let { -it }
    }

    private companion object {
        const val KEY_SEPARATOR = '~'
        const val MAX_PLAYS = 32
        const val MAX_STREAMS = 64

        /** No address is handed out that would run out while the player fills its buffer. */
        const val EXPIRY_MARGIN_MS = 5 * 60_000L
    }
}
