package com.lostf1sh.pixelplayeross.data.navidrome

import android.net.Uri
import android.os.SystemClock
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeStreamProfileSelector
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeProfile
import com.lostf1sh.pixelplayeross.data.navidrome.playback.TranscodedStreamMode
import com.lostf1sh.pixelplayeross.data.navidrome.playback.decideTranscodedStreamMode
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

/** A song of one account, as the stream proxy serves it: `/navidrome/<accountId>~<songId>`. */
data class NavidromeStreamKey(val accountId: String, val songId: String)

/**
 * Local HTTP proxy server for streaming Navidrome/Subsonic audio.
 *
 * Resolves `navidrome://<accountId>/<songId>` URIs (and legacy `navidrome://<songId>` ones, of the
 * migrated account) to authenticated `stream` URLs of that account's server with the transcoding
 * profile of the current network, and proxies the audio to ExoPlayer. Sessions and cached URLs
 * are kept per account and song.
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
    private val accounts: dagger.Lazy<NavidromeAccounts>,
    private val profileSelector: NavidromeStreamProfileSelector,
    okHttpClient: OkHttpClient
) : CloudStreamProxy<NavidromeStreamKey>(okHttpClient) {

    override val allowedHostSuffixes: Set<String> = emptySet()

    override fun allowedHostSuffixesFor(id: NavidromeStreamKey): Set<String> =
        repositoryFor(id)?.serverUrl?.toHttpUrlOrNull()?.host?.let { setOf(it) } ?: emptySet()

    private fun repositoryFor(id: NavidromeStreamKey): NavidromeRepository? =
        accounts.get().get(id.accountId)?.takeIf { it.isLoggedIn }

    override val cacheExpirationMs = 30L * 60 * 1000

    override val proxyTag = "NavidromeStreamProxy"
    override val routePath = "/navidrome/{songId}"
    override val routeParamName = "songId"
    override val uriScheme = "navidrome"
    override val routePrefix = "/navidrome"

    /** A song's pinned profile and, once the first response was seen, how it is served. */
    private class StreamSession(
        val profile: NavidromeTranscodeProfile,
        val offsetSupported: Boolean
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
        val song: NavidromeStreamKey,
        val profileKey: String,
        val authMethod: NavidromeAuthMethod
    )

    private val sessions = ConcurrentHashMap<NavidromeStreamKey, StreamSession>()

    override fun parseRouteParam(value: String): NavidromeStreamKey? {
        val separator = value.indexOf(KEY_SEPARATOR)
        if (separator <= 0) return null
        val accountId = value.substring(0, separator).takeIf(NavidromeAccountKey::isAccountId) ?: return null
        val songId = value.substring(separator + 1).takeIf { it.isNotBlank() } ?: return null
        return NavidromeStreamKey(accountId, songId)
    }

    override fun validateId(id: NavidromeStreamKey): Boolean =
        NavidromeAccountKey.isAccountId(id.accountId) && CloudStreamSecurity.validateNavidromeSongId(id.songId)

    override fun formatIdForUrl(id: NavidromeStreamKey): String =
        "${id.accountId}$KEY_SEPARATOR${NavidromeSongUri.encodeId(id.songId)}"

    override suspend fun resolveStreamUrl(id: NavidromeStreamKey): String? {
        val repository = repositoryFor(id) ?: return null
        return streamUrl(id, profileSelector.streamProfile(repository.api))
    }

    internal suspend fun resolveStreamUrlForTest(id: NavidromeStreamKey): String? = resolveStreamUrl(id)

    private suspend fun streamUrl(id: NavidromeStreamKey, profile: NavidromeTranscodeProfile): String? = try {
        val repository = repositoryFor(id) ?: return null
        cachedStreamUrl(StreamUrlKey(id, profile.cacheKey, repository.api.activeAuthMethod)) {
            repository.getStreamUrl(id.songId, profile.streamParams()).takeIf { it.isNotBlank() }
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Timber.w(e, "NavidromeStreamProxy: Failed to resolve stream URL for song ${id.songId}")
        null
    }

    override suspend fun planStream(
        id: NavidromeStreamKey,
        range: CloudStreamSecurity.RangeHeaderValidation
    ): StreamPlan? {
        val start = range.startInclusive ?: if (range.isSuffixRange) -1L else 0L
        val session = sessionFor(id, freshOpen = start == 0L)
        val plan = buildPlan(id, range, start, session)
        if (plan != null) synchronized(session) { session.activeStreams++ }
        return plan
    }

    private suspend fun buildPlan(
        id: NavidromeStreamKey,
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
                repositoryFor(id)?.getStreamUrl(id.songId, session.profile.streamParams(timeOffsetSeconds = offsetSeconds))
            }?.takeIf { it.isNotBlank() } ?: return null
            return NavidromeStreamPlan(url, null, null, session, start, range.endInclusive, offsetSeconds)
        }
        if (mode == null && !session.profile.isOriginal && session.offsetSupported && session.songDurationMs == null) {
            session.songDurationMs = runCatching { repositoryFor(id)?.cachedSong(id.songId)?.duration }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }
        val url = streamUrl(id, session.profile)?.takeIf { it.isNotBlank() } ?: return null
        return NavidromeStreamPlan(url, range.normalizedHeader, null, session, start, range.endInclusive, null)
    }

    override fun shapeResponse(id: NavidromeStreamKey, plan: StreamPlan, upstream: Response): StreamShape? {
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

    override fun onStreamFinished(id: NavidromeStreamKey, plan: StreamPlan) {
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
    private suspend fun sessionFor(id: NavidromeStreamKey, freshOpen: Boolean): StreamSession {
        val now = SystemClock.elapsedRealtime()
        val existing = sessions[id]
        if (existing != null && (!freshOpen || synchronized(existing) { existing.isBusy(now) })) {
            existing.lastUsedRealtimeMs = now
            return existing
        }
        val api = repositoryFor(id)?.api
        val profile = profileSelector.streamProfile(api)
        if (existing != null && existing.profile == profile) {
            existing.lastUsedRealtimeMs = now
            return existing
        }
        val created = StreamSession(profile, api?.supports(OpenSubsonicExtension.TRANSCODE_OFFSET) == true)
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

    /** The route parameter ([parseRouteParam]'s form) of a song URI, with legacy URIs given the migrated account. */
    override fun extractIdFromUri(uri: Uri): String? = keyOf(uri.toString())?.let { "${it.accountId}$KEY_SEPARATOR${it.songId}" }

    private fun keyOf(uriString: String): NavidromeStreamKey? {
        val ref = NavidromeSongUri.parse(uriString) ?: return null
        val accountId = accounts.get().accountIdOf(ref) ?: return null
        return NavidromeStreamKey(accountId, ref.songId)
    }

    fun resolveNavidromeUri(uriString: String): String? = resolveUri(uriString)

    /**
     * Evicts cached stream URLs and active transcoding sessions for [accountId], e.g. when its
     * credentials change or the account is disabled or removed.
     */
    fun invalidateAccount(accountId: String) {
        removeCachedUrls { key -> key is StreamUrlKey && key.song.accountId == accountId }
        sessions.keys.removeIf { it.accountId == accountId }
    }

    /**
     * Pre-builds and caches the stream URL for a song for the current profile, so the proxy can
     * serve it instantly when ExoPlayer makes its HTTP request.
     */
    suspend fun warmUpStreamUrl(uriString: String) {
        val key = keyOf(uriString) ?: return
        if (!validateId(key)) return
        try {
            resolveStreamUrl(key)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.w(e, "warmUpStreamUrl failed for ${key.songId}")
        }
    }

    private companion object {
        const val KEY_SEPARATOR = '~'
        /** A track reopened within this time of its last read is the same playback (a seek). */
        const val PIN_GRACE_MS = 5_000L
        const val MAX_SESSIONS = 32
    }
}
