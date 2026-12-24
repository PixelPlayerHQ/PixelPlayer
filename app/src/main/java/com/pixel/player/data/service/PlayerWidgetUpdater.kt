package com.pixel.player.data.service

import android.os.SystemClock
import com.pixel.player.data.model.PlayerInfo
import com.pixel.player.data.model.WidgetThemeColors
import com.pixel.player.ui.glancewidget.PlayerWidgetBoard
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** Where the cover of a song may be found, and how its colors are made; null for the system's. */
internal data class WidgetArtworkRequest(
    val mediaId: String?,
    val uris: List<String>,
    val embedded: ByteArray?,
    val palette: WidgetPalette?,
)

internal class WidgetArtwork(val cover: ByteArray?, val colors: WidgetThemeColors?)

/** [info] still lacks the cover and its colors, which [artwork] leads to. */
internal class WidgetSong(val info: PlayerInfo, val artwork: WidgetArtworkRequest?)

/** The player at one moment. [describe] looks up what the player itself does not know. */
internal class WidgetPlayback(val isEmpty: Boolean, val describe: suspend () -> WidgetSong)

/**
 * Keeps the player widgets in step with [MusicService], which calls it on the player's thread.
 *
 * The title and the play state do not wait for a slow cover: past [ARTWORK_GRACE_MS] they are shown
 * without one, and the cover follows. When the service goes away, what stays on the widgets is
 * written outside its scope.
 */
internal class PlayerWidgetUpdater(
    private val scope: CoroutineScope,
    private val appScope: CoroutineScope,
    private val board: PlayerWidgetBoard,
    /** Suspends while the saved queue is on its way into the player. */
    private val awaitPlayer: suspend () -> Unit,
    private val readPlayer: () -> WidgetPlayback,
    private val loadArtwork: suspend (WidgetArtworkRequest) -> WidgetArtwork,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private class ArtworkLoad(val request: WidgetArtworkRequest) {
        lateinit var result: Deferred<WidgetArtwork>
        var failedAt: Long? = null
    }

    private val playerThread = scope.coroutineContext[ContinuationInterceptor] ?: EmptyCoroutineContext
    private var updateJob: Job? = null
    private var artworkLoad: ArtworkLoad? = null

    /** What the widgets show; null when unknown, as after a write that did not finish. */
    private var shown: PlayerInfo? = null

    /** What stays on the widgets while the player that was emptied holds no new queue. */
    private var left: WidgetPlayback? = null

    /** Placing a widget calls [refreshRunning], so until then there is nothing to look up. */
    private var isNonePlaced = false

    fun attach() {
        running = this
    }

    /** Something the widgets show may have changed. Player events come in bursts; the last one counts. */
    fun request() {
        updateJob?.cancel()
        if (isNonePlaced) return
        updateJob = scope.launch {
            delay(DEBOUNCE_MS)
            update()
        }
    }

    /** Returns once the widgets show the player as it is now, or after [UPDATE_NOW_TIMEOUT_MS]. */
    suspend fun updateNow() {
        updateJob?.cancel()
        withTimeoutOrNull(UPDATE_NOW_TIMEOUT_MS) { update() } ?: request()
    }

    /**
     * The player is about to be emptied. The widgets then show nothing if this [closesQueue], and
     * otherwise the song it can go on with, paused.
     */
    fun onUnload(closesQueue: Boolean) {
        updateJob?.cancel()
        val playback = readPlayer()
        val staying = when {
            closesQueue -> WidgetPlayback(isEmpty = false) { WidgetSong(PlayerInfo(), artwork = null) }
            !playback.isEmpty -> playback.paused()
            // The saved queue was not back yet, so the widgets are right except for the play state.
            else -> left ?: WidgetPlayback(isEmpty = false) { WidgetSong(board.stored(), artwork = null) }.paused()
        }
        left = staying
        if (isNonePlaced) return
        // Not in the service's scope, which ends with it. On the player's thread like everything here.
        appScope.launch(playerThread) {
            guarded { if (board.isAnyPlaced()) show(staying.describe()) }
        }
    }

    /** The service ends. A song it leaves behind without [onUnload] no longer plays either. */
    fun release() {
        updateJob?.cancel()
        if (left == null) onUnload(closesQueue = false)
        if (running === this) running = null
    }

    /** Lets go of the covers kept in memory. */
    fun trimMemory() {
        if (artworkLoad?.result?.isCompleted == true) artworkLoad = null
        shown = null
    }

    private fun refresh() {
        isNonePlaced = false
        shown = null
        request()
    }

    private fun WidgetPlayback.paused() = WidgetPlayback(isEmpty) {
        describe().let { WidgetSong(it.info.copy(isPlaying = false), it.artwork) }
    }

    private suspend fun update() = guarded {
        if (!board.isAnyPlaced()) {
            isNonePlaced = true
            return@guarded
        }
        awaitPlayer()
        val playback = readPlayer()
        if (!playback.isEmpty) left = null
        show((left ?: playback).describe())
    }

    private suspend fun show(song: WidgetSong) {
        if (song.artwork == null) {
            publish(song.info)
            return
        }
        val load = artworkLoadFor(song.artwork)
        val inTime = withTimeoutOrNull(ARTWORK_GRACE_MS) { load.await() }
        if (inTime == null) {
            val before = shown ?: board.stored()
            publish(
                song.info.copy(
                    albumArt = before.albumArt.takeIf { before.mediaId == song.info.mediaId },
                    // Closer to the next ones than the system's colors would be.
                    themeColors = before.themeColors.takeIf { song.artwork.palette != null },
                )
            )
        }
        val artwork = inTime ?: load.await()
        // Any change of the player since then has cancelled this update.
        publish(song.info.copy(albumArt = artwork.cover, themeColors = artwork.colors))
    }

    /** The updates of a song share one load, which goes on when an update is cancelled. */
    private fun artworkLoadFor(request: WidgetArtworkRequest): Deferred<WidgetArtwork> {
        artworkLoad?.let { last ->
            val mayRetry = last.failedAt?.let { clock() - it >= FAILED_ARTWORK_RETRY_MS } == true
            if (last.request == request && !mayRetry) return last.result
            last.result.cancel()
        }
        val load = ArtworkLoad(request)
        artworkLoad = load
        load.result = appScope.async(playerThread) {
            val artwork = try {
                loadArtwork(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Could not load the cover for the widgets")
                WidgetArtwork(cover = null, colors = null)
            }
            if (artwork.cover == null) load.failedAt = clock()
            artwork
        }
        return load.result
    }

    private suspend fun publish(info: PlayerInfo) = writes.withLock {
        val isReplaced = running.let { it != null && it !== this }
        if (isReplaced || info == shown) return@withLock
        // Until every widget has it, a cut off write must not count as shown.
        shown = null
        board.show(info)
        shown = info
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Could not update the widgets")
        }
    }

    companion object {
        private const val TAG = "PlayerWidgetUpdater"
        const val DEBOUNCE_MS = 250L
        const val ARTWORK_GRACE_MS = 200L
        const val FAILED_ARTWORK_RETRY_MS = 30_000L
        private const val UPDATE_NOW_TIMEOUT_MS = 1_500L

        /** One write at a time, also when a new service starts while the old one still writes. */
        private val writes = Mutex()

        @Volatile
        private var running: PlayerWidgetUpdater? = null

        /** Whether [MusicService] runs in this process. Without it nothing plays, whatever was stored. */
        val isPlayerRunning: Boolean get() = running != null

        /** Shows the player again on every widget. Without a running service they keep what they have. */
        fun refreshRunning() {
            running?.refresh()
        }
    }
}
