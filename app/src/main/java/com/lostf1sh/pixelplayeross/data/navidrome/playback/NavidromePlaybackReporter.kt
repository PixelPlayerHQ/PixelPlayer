package com.lostf1sh.pixelplayeross.data.navidrome.playback

import android.os.SystemClock
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccounts
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongRef
import com.lostf1sh.pixelplayeross.data.network.navidrome.HttpStatusException
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicException
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicNowPlayingSource
import com.lostf1sh.pixelplayeross.data.network.navidrome.isUnsupportedOrNotFoundError
import com.lostf1sh.pixelplayeross.di.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Time sources of [NavidromePlaybackReporter], replaceable in tests. */
open class NavidromePlaybackClock @Inject constructor() {
    open fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    open fun currentTimeMs(): Long = System.currentTimeMillis()
}

/**
 * Reports Navidrome/Subsonic playback to the server, fed by the player's events.
 *
 * - "Now playing": `reportPlayback(..., ignoreScrobble=true)` on every state change and every
 *   [REPORT_INTERVAL_MS] while playing, or `scrobble(submission=false)` on servers without
 *   `playbackReport` (only on start/resume there: those servers have no paused/position state).
 * - Plays: `scrobble(submission=true, time=<start>)` once per play, as soon as the time actually
 *   listened reaches half the track or 4 minutes, whichever is shorter; a skip or stop after
 *   that point still counts. `ignoreScrobble` keeps the server from counting the play again.
 * - A play the server can't take right now waits in [NavidromeScrobbleQueue] under its account
 *   and is sent later with its original time, oldest first.
 *
 * Event methods are called from the player thread; network work runs in order on [scope].
 */
@Singleton
class NavidromePlaybackReporter @Inject constructor(
    private val accounts: NavidromeAccounts,
    private val queue: NavidromeScrobbleQueue,
    private val clock: NavidromePlaybackClock,
    @AppScope private val scope: CoroutineScope
) {
    private class Session(
        val songId: String,
        val accountId: String,
        val accountKey: String,
        val startedAtEpochMs: Long,
        var durationMs: Long
    ) {
        var listenedMs = 0L
        var playingSinceRealtimeMs: Long? = null
        var submitted = false
    }

    private sealed interface Command {
        data class NowPlaying(
            val accountId: String,
            val songId: String,
            val positionMs: Long,
            val state: String,
            val rate: Float
        ) : Command
        data class Scrobble(val accountId: String, val accountKey: String, val scrobble: PendingScrobble) : Command
        data class Flush(val accountId: String, val accountKey: String) : Command
    }

    private val commands = Channel<Command>(Channel.UNLIMITED)
    private var session: Session? = null

    init {
        scope.launch {
            for (command in commands) {
                try {
                    execute(command)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Subsonic playback report failed")
                }
            }
        }
        scope.launch {
            accounts.enabledRepositories.value.forEach { repository ->
                commands.trySend(Command.Flush(repository.accountId, repository.accountKey.value))
            }
        }
    }

    /**
     * A new item became current (null: none, or not a Navidrome song). Ends the previous play.
     * The play is reported to the server of the song's account.
     */
    @Synchronized
    fun onTrackChanged(song: NavidromeSongRef?, durationMs: Long, positionMs: Long, isPlaying: Boolean, playbackRate: Float) {
        val previous = finishSession()
        val repository = song?.let(accounts::forSong)
        if (song == null || repository == null) {
            previous?.let { report(it, it.durationMs, STATE_STOPPED, playbackRate) }
            return
        }
        val now = clock.elapsedRealtimeMs()
        session = Session(
            songId = song.songId,
            accountId = repository.accountId,
            accountKey = repository.accountKey.value,
            startedAtEpochMs = clock.currentTimeMs(),
            durationMs = durationMs.coerceAtLeast(0L)
        ).also { if (isPlaying) it.playingSinceRealtimeMs = now }
        session?.let { report(it, positionMs, STATE_STARTING, playbackRate) }
    }

    @Synchronized
    fun onPlayingChanged(
        isPlaying: Boolean,
        positionMs: Long,
        playbackRate: Float,
        durationMs: Long = 0L,
        song: NavidromeSongRef? = null
    ) {
        val current = session ?: run {
            // Replaying the same track after STATE_ENDED fires onIsPlayingChanged(true) without
            // onMediaItemTransition; start a fresh session so now-playing and scrobbling still run.
            if (!isPlaying || song == null) return
            val repository = accounts.forSong(song) ?: return
            val now = clock.elapsedRealtimeMs()
            session = Session(
                songId = song.songId,
                accountId = repository.accountId,
                accountKey = repository.accountKey.value,
                startedAtEpochMs = clock.currentTimeMs(),
                durationMs = durationMs.coerceAtLeast(0L)
            ).also { it.playingSinceRealtimeMs = now }
            session?.let { report(it, positionMs, STATE_STARTING, playbackRate) }
            return
        }
        updateDuration(current, durationMs)
        val now = clock.elapsedRealtimeMs()
        accumulate(current, now)
        current.playingSinceRealtimeMs = if (isPlaying) now else null
        submitIfListened(current)
        report(current, positionMs, if (isPlaying) STATE_PLAYING else STATE_PAUSED, playbackRate)
    }

    @Synchronized
    fun onSeek(positionMs: Long, isPlaying: Boolean, playbackRate: Float) {
        val current = session ?: return
        report(current, positionMs, if (isPlaying) STATE_PLAYING else STATE_PAUSED, playbackRate)
    }

    /** Periodic call while playing; see [nextTickDelayMs]. */
    @Synchronized
    fun onTick(positionMs: Long, playbackRate: Float, durationMs: Long = 0L) {
        val current = session ?: return
        updateDuration(current, durationMs)
        if (current.playingSinceRealtimeMs == null) return
        submitIfListened(current)
        if (reportsPosition(current.accountId)) report(current, positionMs, STATE_PLAYING, playbackRate)
    }

    /** The queue ended or playback is being released: ends the play and clears "now playing". */
    @Synchronized
    fun onPlaybackStopped(positionMs: Long, playbackRate: Float) {
        val previous = finishSession() ?: return
        report(previous, positionMs, STATE_STOPPED, playbackRate)
    }

    /** Delay until the next [onTick]: the report interval, or sooner when a play is about to count. */
    @Synchronized
    fun nextTickDelayMs(): Long {
        val current = session ?: return REPORT_INTERVAL_MS
        val since = current.playingSinceRealtimeMs ?: return REPORT_INTERVAL_MS
        if (current.submitted) return REPORT_INTERVAL_MS
        val listened = current.listenedMs + (clock.elapsedRealtimeMs() - since).coerceAtLeast(0L)
        val untilThreshold = scrobbleThresholdMs(current.durationMs) - listened
        return untilThreshold.coerceIn(MIN_TICK_MS, REPORT_INTERVAL_MS)
    }

    private fun finishSession(): Session? {
        val current = session ?: return null
        session = null
        accumulate(current, clock.elapsedRealtimeMs())
        current.playingSinceRealtimeMs = null
        submitIfListened(current)
        return current
    }

    private fun updateDuration(session: Session, durationMs: Long) {
        if (durationMs > 0L) session.durationMs = durationMs
    }

    private fun accumulate(session: Session, nowRealtimeMs: Long) {
        val since = session.playingSinceRealtimeMs ?: return
        session.listenedMs += (nowRealtimeMs - since).coerceAtLeast(0L)
        session.playingSinceRealtimeMs = nowRealtimeMs
    }

    private fun submitIfListened(session: Session) {
        if (session.submitted) return
        val listened = session.listenedMs +
            (session.playingSinceRealtimeMs?.let { clock.elapsedRealtimeMs() - it }?.coerceAtLeast(0L) ?: 0L)
        if (listened < scrobbleThresholdMs(session.durationMs)) return
        session.submitted = true
        commands.trySend(
            Command.Scrobble(session.accountId, session.accountKey, PendingScrobble(session.songId, session.startedAtEpochMs))
        )
    }

    private fun report(session: Session, positionMs: Long, state: String, rate: Float) {
        commands.trySend(Command.NowPlaying(session.accountId, session.songId, positionMs.coerceAtLeast(0L), state, rate))
    }

    /** The API client of [accountId] while it is signed in and switched on. */
    private fun apiOf(accountId: String): NavidromeApiService? = accounts.get(accountId)?.takeIf { it.isLoggedIn }?.api

    /** Only `reportPlayback` keeps a position worth refreshing; legacy "now playing" is set once. */
    private fun reportsPosition(accountId: String): Boolean = apiOf(accountId)?.let(::reportsPosition) == true

    private fun reportsPosition(api: NavidromeApiService): Boolean =
        api.cachedCapabilities?.nowPlayingSource != SubsonicNowPlayingSource.SCROBBLE &&
            !api.isEndpointMissing(ENDPOINT_REPORT_PLAYBACK)

    private suspend fun execute(command: Command) {
        when (command) {
            is Command.NowPlaying -> {
                val api = apiOf(command.accountId) ?: return
                if (api.isEndpointMissing(ENDPOINT_SCROBBLE) && !reportsPosition(api)) return
                val result = api.reportNowPlaying(
                    mediaId = command.songId,
                    positionMs = command.positionMs,
                    state = command.state,
                    playbackRate = command.rate,
                    ignoreScrobble = true
                )
                // The server is reachable again: send what queued up while it wasn't.
                if (result.isSuccess) {
                    accounts.get(command.accountId)?.let { flushIfPending(it.accountId, it.accountKey.value) }
                }
            }
            is Command.Scrobble -> submit(command.accountId, command.accountKey, command.scrobble)
            is Command.Flush -> flushIfPending(command.accountId, command.accountKey)
        }
    }

    private suspend fun submit(accountId: String, accountKey: String, scrobble: PendingScrobble) {
        val api = apiOf(accountId)
        if (api == null) {
            // Keep scrobbles while an account is merely switched off; drop them if it was removed.
            if (accounts.get(accountId) != null) queue.enqueue(accountKey, scrobble)
            return
        }
        if (api.isEndpointMissing(ENDPOINT_SCROBBLE)) return
        if (queue.hasPending(accountKey)) {
            queue.enqueue(accountKey, scrobble)
            flush(accountId, accountKey)
            return
        }
        if (send(api, scrobble) == ScrobbleSendOutcome.RETRY_LATER) queue.enqueue(accountKey, scrobble)
    }

    private suspend fun flushIfPending(accountId: String, accountKey: String) {
        if (queue.hasPending(accountKey)) flush(accountId, accountKey)
    }

    private suspend fun flush(accountId: String, accountKey: String) {
        queue.flush(accountKey) { pending ->
            apiOf(accountId)?.let { send(it, pending) } ?: ScrobbleSendOutcome.RETRY_LATER
        }
    }

    private suspend fun send(api: NavidromeApiService, scrobble: PendingScrobble): ScrobbleSendOutcome {
        val error = api.scrobble(id = scrobble.songId, submission = true, timeMs = scrobble.timeMs)
            .exceptionOrNull() ?: return ScrobbleSendOutcome.SENT
        return scrobbleOutcomeFor(error)
    }

    companion object {
        const val REPORT_INTERVAL_MS = 30_000L
        private const val MIN_TICK_MS = 1_000L
        private val FOUR_MINUTES_MS = TimeUnit.MINUTES.toMillis(4)

        private const val ENDPOINT_SCROBBLE = "scrobble"
        private const val ENDPOINT_REPORT_PLAYBACK = "reportPlayback"

        const val STATE_STARTING = "starting"
        const val STATE_PLAYING = "playing"
        const val STATE_PAUSED = "paused"
        const val STATE_STOPPED = "stopped"

        /** Half the track or 4 minutes, whichever is shorter; 4 minutes when the length is unknown. */
        fun scrobbleThresholdMs(durationMs: Long): Long =
            if (durationMs > 0L) minOf(durationMs / 2, FOUR_MINUTES_MS) else FOUR_MINUTES_MS

        /**
         * Unknown songs, a missing endpoint and other refusals are final; auth failures, rate
         * limits, server and network errors are retried later.
         */
        internal fun scrobbleOutcomeFor(error: Throwable): ScrobbleSendOutcome = when {
            isUnsupportedOrNotFoundError(error) -> ScrobbleSendOutcome.DROPPED
            error is SubsonicException && !error.isAuthenticationFailure -> ScrobbleSendOutcome.DROPPED
            error is HttpStatusException && error.status in 400..499 && error.status != 401 &&
                error.status != 403 && error.status != 408 && error.status != 429 -> ScrobbleSendOutcome.DROPPED
            else -> ScrobbleSendOutcome.RETRY_LATER
        }
    }
}
