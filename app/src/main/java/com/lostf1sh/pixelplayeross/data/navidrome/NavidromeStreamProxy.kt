package com.lostf1sh.pixelplayeross.data.navidrome

import android.net.Uri
import android.os.SystemClock
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeStreamProfileSelector
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeProfile
import com.lostf1sh.pixelplayeross.data.navidrome.playback.TranscodedStreamMode
import com.lostf1sh.pixelplayeross.data.navidrome.playback.decideTranscodedStreamMode
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.OpenSubsonicExtension
import com.lostf1sh.pixelplayeross.data.stream.CloudStreamProxy
import com.lostf1sh.pixelplayeross.data.stream.CloudStreamSecurity
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local HTTP proxy server for streaming Navidrome/Subsonic audio.
 *
 * Resolves `navidrome://{songId}` URIs to authenticated `stream` URLs with the transcoding
 * profile of the current network, and proxies the audio to ExoPlayer.
 *
 * The profile is chosen when the player opens a track from its start and stays pinned while the
 * track is being read, so a network change applies from the next track on.
 *
 * Transcoded streams have no byte ranges on the server. When the server lists `transcodeOffset`,
 * the proxy serves them as a seekable file anyway: the length is fixed from the duration and
 * bitrate, and a request for byte N restarts the transcode at the matching time with
 * `timeOffset` (see [TranscodedStreamMode]). Otherwise ranges are forwarded as before.
 */
@Singleton
class NavidromeStreamProxy @Inject constructor(
    private val repository: NavidromeRepository,
    private val api: NavidromeApiService,
    private val navidromeDao: NavidromeDao,
    private val profileSelector: NavidromeStreamProfileSelector,
    okHttpClient: OkHttpClient
) : CloudStreamProxy<String>(okHttpClient) {

    override val allowedHostSuffixes: Set<String>
        get() = repository.serverUrl?.toHttpUrlOrNull()?.host?.let { setOf(it) } ?: emptySet()

    override val cacheExpirationMs = 30L * 60 * 1000

    override val proxyTag = "NavidromeStreamProxy"
    override val routePath = "/navidrome/{songId}"
    override val routeParamName = "songId"
    override val uriScheme = "navidrome"
    override val routePrefix = "/navidrome"

    /** A song's pinned profile and, once the first response was seen, how it is served. */
    private class StreamSession(
        val profile: NavidromeTranscodeProfile,
        val offsetSupported: Boolean,
        val credentialEpoch: Long
    ) {
        @Volatile var mode: TranscodedStreamMode? = null
        @Volatile var songDurationMs: Long? = null
        var activeStreams = 0
        var lastClosedRealtimeMs = 0L
        var lastUsedRealtimeMs = 0L

        fun isBusy(nowRealtimeMs: Long): Boolean =
            activeStreams > 0 || nowRealtimeMs - lastClosedRealtimeMs < PIN_GRACE_MS
    }

    private class NavidromeStreamPlan(
        url: String,
        rangeHeader: String?,
        unsatisfiableLength: Long? = null,
        val session: StreamSession,
        val start: Long,
        val endInclusive: Long?,
        /** Set when [url] restarts the transcode at this many seconds. */
        val offsetSeconds: Int?
    ) : StreamPlan(url, rangeHeader, unsatisfiableLength)

    private data class StreamUrlKey(
        val songId: String,
        val profileKey: String,
        val credentialEpoch: Long,
        val authMethod: NavidromeAuthMethod
    )

    private val sessions = ConcurrentHashMap<String, StreamSession>()

    @Volatile
    private var cachedCredentialEpoch: Long = repository.credentialEpoch

    private fun currentCredentialEpoch(): Long {
        val epoch = repository.credentialEpoch
        if (epoch != cachedCredentialEpoch) {
            synchronized(sessions) {
                if (epoch != cachedCredentialEpoch) {
                    clearUrlCache()
                    sessions.clear()
                    cachedCredentialEpoch = epoch
                }
            }
        }
        return epoch
    }

    internal fun sessionCount(): Int = sessions.size

    internal suspend fun resolveStreamUrlForTest(id: String): String? = resolveStreamUrl(id)

    override fun parseRouteParam(value: String): String? =
        value.takeIf { it.isNotBlank() }

    override fun validateId(id: String): Boolean =
        CloudStreamSecurity.validateNavidromeSongId(id)

    override fun formatIdForUrl(id: String): String = NavidromeSongUri.encodeId(id)

    override suspend fun resolveStreamUrl(id: String): String? = streamUrl(id, profileSelector.streamProfile())

    private suspend fun streamUrl(id: String, profile: NavidromeTranscodeProfile): String? = try {
        val epoch = currentCredentialEpoch()
        cachedStreamUrl(StreamUrlKey(id, profile.cacheKey, epoch, api.activeAuthMethod)) {
            repository.getStreamUrl(id, profile.streamParams()).takeIf { it.isNotBlank() }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Timber.w(e, "NavidromeStreamProxy: Failed to resolve stream URL for song $id")
        null
    }

    override suspend fun planStream(
        id: String,
        range: CloudStreamSecurity.RangeHeaderValidation
    ): StreamPlan? {
        val start = range.startInclusive ?: if (range.isSuffixRange) -1L else 0L
        val session = sessionFor(id, freshOpen = start == 0L)
        val plan = buildPlan(id, range, start, session)
        if (plan != null) synchronized(session) { session.activeStreams++ }
        return plan
    }

    private suspend fun buildPlan(
        id: String,
        range: CloudStreamSecurity.RangeHeaderValidation,
        start: Long,
        session: StreamSession
    ): NavidromeStreamPlan? {
        val mode = session.mode
        if (mode is TranscodedStreamMode.Seekable && start >= 0) {
            if (start >= mode.totalLength) {
                return NavidromeStreamPlan(
                    url = streamUrl(id, session.profile)?.takeIf { it.isNotBlank() } ?: return null,
                    rangeHeader = null,
                    unsatisfiableLength = mode.totalLength,
                    session = session,
                    start = start,
                    endInclusive = range.endInclusive,
                    offsetSeconds = null
                )
            }
            val offsetSeconds = mode.offsetSecondsFor(start).takeIf { it > 0 }
            val url = if (offsetSeconds == null) {
                streamUrl(id, session.profile)
            } else {
                repository.getStreamUrl(id, session.profile.streamParams(timeOffsetSeconds = offsetSeconds))
            }?.takeIf { it.isNotBlank() } ?: return null
            return NavidromeStreamPlan(url, null, null, session, start, range.endInclusive, offsetSeconds)
        }
        if (mode == null && !session.profile.isOriginal && session.offsetSupported && session.songDurationMs == null) {
            session.songDurationMs = runCatching { navidromeDao.getSongByNavidromeId(id)?.duration }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }
        val url = streamUrl(id, session.profile)?.takeIf { it.isNotBlank() } ?: return null
        return NavidromeStreamPlan(url, range.normalizedHeader, null, session, start, range.endInclusive, null)
    }

    override fun shapeResponse(id: String, plan: StreamPlan, upstream: Response): StreamShape? {
        val navidromePlan = plan as? NavidromeStreamPlan ?: return null
        val session = navidromePlan.session
        val mode = session.mode ?: decideTranscodedStreamMode(
            profile = session.profile,
            offsetSupported = session.offsetSupported,
            upstreamStatus = upstream.code,
            acceptRanges = upstream.header("Accept-Ranges"),
            contentType = upstream.header("Content-Type"),
            contentLength = upstream.header("Content-Length")?.toLongOrNull(),
            contentDurationSeconds = upstream.header("X-Content-Duration")?.toDoubleOrNull(),
            songDurationMs = session.songDurationMs
        ).also { session.mode = it }
        if (mode !is TranscodedStreamMode.Seekable || navidromePlan.start < 0) return null
        return mode.shape(
            start = navidromePlan.start,
            endInclusive = navidromePlan.endInclusive,
            offsetSeconds = navidromePlan.offsetSeconds
        )?.let { shape ->
            StreamShape(
                partial = shape.partial,
                contentLength = shape.contentLength,
                contentRange = shape.contentRange,
                skipBytes = shape.skipBytes,
                transform = shape.transform
            )
        }
    }

    override fun onStreamFinished(id: String, plan: StreamPlan) {
        val session = (plan as? NavidromeStreamPlan)?.session ?: return
        synchronized(session) {
            session.activeStreams = (session.activeStreams - 1).coerceAtLeast(0)
            session.lastClosedRealtimeMs = SystemClock.elapsedRealtime()
        }
    }

    /**
     * The session to serve [id] with. A request from the start of the track picks the profile
     * again unless the track is still being read (a seek back to the start), so the same song
     * played later follows the network of that moment.
     */
    private suspend fun sessionFor(id: String, freshOpen: Boolean): StreamSession {
        val epoch = currentCredentialEpoch()
        val now = SystemClock.elapsedRealtime()
        val existing = sessions[id]?.takeIf { it.credentialEpoch == epoch }
        if (existing != null && (!freshOpen || synchronized(existing) { existing.isBusy(now) })) {
            existing.lastUsedRealtimeMs = now
            return existing
        }
        val profile = profileSelector.streamProfile()
        if (existing != null && existing.profile == profile) {
            existing.lastUsedRealtimeMs = now
            return existing
        }
        val created = StreamSession(profile, api.supports(OpenSubsonicExtension.TRANSCODE_OFFSET), epoch)
        created.lastUsedRealtimeMs = now
        sessions[id] = created
        trimSessions()
        return created
    }

    private fun trimSessions() {
        val excess = sessions.size - MAX_SESSIONS
        if (excess <= 0) return
        sessions.entries
            .sortedBy { it.value.lastUsedRealtimeMs }
            .take(excess)
            .forEach { (key, session) -> sessions.remove(key, session) }
    }

    override fun extractIdFromUri(uri: Uri): String? = NavidromeSongUri.parseId(uri.toString())

    fun resolveNavidromeUri(uriString: String): String? = resolveUri(uriString)

    /**
     * Pre-builds and caches the stream URL for a song for the current profile, so the proxy can
     * serve it instantly when ExoPlayer makes its HTTP request.
     */
    suspend fun warmUpStreamUrl(uriString: String) {
        val songId = NavidromeSongUri.parseId(uriString) ?: return
        if (!CloudStreamSecurity.validateNavidromeSongId(songId)) return
        try {
            resolveStreamUrl(songId)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.w(e, "warmUpStreamUrl failed for $songId")
        }
    }

    private companion object {
        /** A track reopened within this time of its last read is the same playback (a seek). */
        const val PIN_GRACE_MS = 5_000L
        const val MAX_SESSIONS = 32
    }
}
