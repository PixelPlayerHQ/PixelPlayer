package com.pixel.player.data.navidrome

import android.net.Uri
import android.os.SystemClock
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.playback.NavidromeStreamProfileSelector
import com.pixel.player.data.navidrome.playback.NavidromeTranscodeProfile
import com.pixel.player.data.navidrome.playback.OggCursor
import com.pixel.player.data.navidrome.playback.StreamBitRate
import com.pixel.player.data.navidrome.playback.TranscodeRestart
import com.pixel.player.data.navidrome.playback.TranscodedStreamMode
import com.pixel.player.data.navidrome.playback.decideTranscodedStreamMode
import com.pixel.player.data.network.navidrome.OpenSubsonicExtension
import com.pixel.player.data.stream.CloudStreamProxy
import com.pixel.player.data.stream.CloudStreamSecurity
import com.pixel.player.data.stream.StreamLength
import io.ktor.http.ContentType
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
 * Transcoded streams have no byte ranges on the server. The proxy serves them as a seekable file
 * anyway: the length is fixed from the duration and bitrate, and a request for byte N restarts the
 * transcode at the matching time when the server lists `transcodeOffset`, or drops everything
 * before that byte when it doesn't (see [TranscodedStreamMode]).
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

    /** An Ogg stream of [session] that was given up where [cursor] stands. */
    private class GivenUpStream(val session: StreamSession, val cursor: OggCursor)

    /** At most one per session and two in all, since each holds megabytes. Guarded by itself. */
    private val givenUpStreams = ArrayDeque<GivenUpStream>()

    private class NavidromeStreamPlan(
        url: String,
        rangeHeader: String?,
        val session: StreamSession,
        /** The first byte the player asked for, -1 for a range counted from the end. */
        val start: Long,
        val endInclusive: Long?,
        /** Set when [url] restarts the transcode in the middle of the song. */
        val restart: TranscodeRestart?,
        /** Follows an Ogg stream from the player's request on, through all its continuations. */
        val cursor: OggCursor
    ) : StreamPlan.Upstream(url, rangeHeader)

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

    private suspend fun resolveStreamUrl(id: NavidromeStreamKey): String? {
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
        val mode = session.mode
        if (mode is TranscodedStreamMode.Seekable && start >= 0) {
            if (start >= mode.totalLength) return StreamPlan.PastEnd(mode.totalLength)
            val endPage = mode.endPageFor(start)
            val length = endPage?.let { mode.answer(start, range.endInclusive, restart = null) }
            if (endPage != null && length != null) return StreamPlan.Local(ContentType.Audio.OGG, endPage, length)
        }
        val plan = planResumption(id, session, start, range.endInclusive)
            ?: planTranscode(id, session, start, range.endInclusive, OggCursor())
            ?: planForwarding(id, session, start, range)
        if (plan != null) synchronized(session) { session.activeStreams++ }
        return plan
    }

    /** Goes on with an Ogg stream of [session] that was given up at or after byte [start]; null when there is none. */
    private suspend fun planResumption(
        id: NavidromeStreamKey,
        session: StreamSession,
        start: Long,
        endInclusive: Long?
    ): StreamPlan? {
        val mode = session.mode as? TranscodedStreamMode.Seekable ?: return null
        val cursor = synchronized(givenUpStreams) {
            givenUpStreams.find { it.session === session && it.cursor.holds(start) }?.cursor?.copy()
        } ?: return null
        val source = planTranscode(id, session, cursor.position, endInclusive, cursor)
        if (source == null || start == cursor.position) return source
        val length = mode.answer(start, endInclusive, restart = null, cursor = cursor) ?: return null
        return StreamPlan.Resumed(source, ContentType.Audio.OGG, cursor.bytesFrom(start), length)
    }

    /** The request for bytes [start]..[endInclusive] of a [TranscodedStreamMode.Seekable] stream, null for any other. */
    private suspend fun planTranscode(
        id: NavidromeStreamKey,
        session: StreamSession,
        start: Long,
        endInclusive: Long?,
        cursor: OggCursor
    ): NavidromeStreamPlan? {
        val mode = session.mode as? TranscodedStreamMode.Seekable ?: return null
        if (start < 0) return null
        val restart = mode.restartFor(start, cursor)
        val url = if (restart == null) {
            streamUrl(id, session.profile)
        } else {
            repositoryFor(id)?.getStreamUrl(id.songId, session.profile.streamParams(restart.offsetSeconds))
        }?.takeIf { it.isNotBlank() } ?: return null
        return NavidromeStreamPlan(url, rangeHeader = null, session, start, endInclusive, restart, cursor)
    }

    private suspend fun planForwarding(
        id: NavidromeStreamKey,
        session: StreamSession,
        start: Long,
        range: CloudStreamSecurity.RangeHeaderValidation
    ): NavidromeStreamPlan? {
        if (session.mode == null && !session.profile.isOriginal && session.songDurationMs == null) {
            session.songDurationMs = runCatching { repositoryFor(id)?.cachedSong(id.songId)?.duration }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }
        val url = streamUrl(id, session.profile)?.takeIf { it.isNotBlank() } ?: return null
        return NavidromeStreamPlan(url, range.normalizedHeader, session, start, range.endInclusive, restart = null, OggCursor())
    }

    override suspend fun planContinuation(
        id: NavidromeStreamKey,
        plan: StreamPlan.Upstream,
        start: Long,
        endInclusive: Long
    ): StreamPlan.Upstream? {
        val navidromePlan = plan as NavidromeStreamPlan
        return planTranscode(id, navidromePlan.session, start, endInclusive, navidromePlan.cursor)
    }

    override fun onGivenUp(plan: StreamPlan.Upstream, position: Long) {
        val navidromePlan = plan as NavidromeStreamPlan
        // Only an Ogg stream moves its cursor; the others can be picked up at any byte.
        if (navidromePlan.cursor.position != position) return
        synchronized(givenUpStreams) {
            givenUpStreams.removeAll { it.session === navidromePlan.session }
            if (givenUpStreams.size == MAX_GIVEN_UP_STREAMS) givenUpStreams.removeFirst()
            givenUpStreams.addLast(GivenUpStream(navidromePlan.session, navidromePlan.cursor))
        }
    }

    override fun onStopped() = forgetGivenUpStreams()

    private fun forgetGivenUpStreams() = synchronized(givenUpStreams) { givenUpStreams.clear() }

    override fun lengthOf(id: NavidromeStreamKey, plan: StreamPlan.Upstream, upstream: Response): StreamLength {
        val navidromePlan = plan as NavidromeStreamPlan
        val session = navidromePlan.session
        val mode = session.mode ?: decideTranscodedStreamMode(
            profile = session.profile,
            canRestart = session.offsetSupported,
            upstreamStatus = upstream.code,
            acceptRanges = upstream.header("Accept-Ranges"),
            contentType = upstream.header("Content-Type"),
            contentDurationSeconds = upstream.header("X-Content-Duration")?.toDoubleOrNull(),
            songDurationMs = session.songDurationMs,
            measureBitRate = { container -> StreamBitRate.measure(container, upstream.body.source().peek()) }
        ).also { session.mode = it }
        return when (mode) {
            TranscodedStreamMode.PassThrough -> StreamLength.of(upstream)
            TranscodedStreamMode.Unsized -> StreamLength.Unknown
            is TranscodedStreamMode.Seekable -> if (navidromePlan.start < 0) {
                StreamLength.Unknown
            } else {
                mode.answer(
                    start = navidromePlan.start,
                    endInclusive = navidromePlan.endInclusive,
                    restart = navidromePlan.restart,
                    cursor = navidromePlan.cursor
                ) ?: StreamLength.Unknown
            }
        }
    }

    override fun onStreamFinished(id: NavidromeStreamKey, plan: StreamPlan.Upstream) {
        val navidromePlan = plan as NavidromeStreamPlan
        val session = navidromePlan.session
        synchronized(givenUpStreams) {
            // The player got past it.
            givenUpStreams.removeAll { it.session === session && it.cursor.position < navidromePlan.cursor.position }
        }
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
        forgetGivenUpStreams()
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
        const val MAX_GIVEN_UP_STREAMS = 2
    }
}
