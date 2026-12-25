package com.pixel.player.data.abloop

import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.service.player.DualPlayerEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the A-B repeat on the player the session presents. Instead of polling, it schedules one
 * main-thread check for the moment playback should reach B (scaled by speed) and reschedules
 * on every play/pause, seek, speed change and player swap. The loop ends when the song changes.
 *
 * Main-thread only, like the players.
 */
@Singleton
class AbLoopController internal constructor(
    private val engine: DualPlayerEngine,
    private val scheduleDelayed: (Long, Runnable) -> Unit,
    private val cancelScheduled: (Runnable) -> Unit,
) {
    @Inject
    constructor(engine: DualPlayerEngine) : this(
        engine = engine,
        scheduleDelayed = { delayMs, runnable -> mainHandler.postDelayed(runnable, delayMs) },
        cancelScheduled = { runnable -> mainHandler.removeCallbacks(runnable) },
    )

    private val _markers = MutableStateFlow<AbLoopMarkers?>(null)

    /** Markers for seek bars; compare [AbLoopMarkers.mediaId] with the song on screen. */
    val markers: StateFlow<AbLoopMarkers?> = _markers.asStateFlow()

    private val check = Runnable { reschedule() }
    private var observedPlayer: Player? = null
    private var passedB = false
    private var seekingToLoopStart = false
    private var consecutiveNoProgressSeeks = 0
    private var onRestartInterrupted: () -> Unit = {}

    /**
     * True from the loop's own jump back to A until the player goes on from there. The buffering
     * and play-state events in between are part of one uninterrupted play. A seek, another song, a
     * pause or a stall ends it early, which is passed on to the callback of [attach].
     */
    var isRestarting = false
        private set

    /** [isRestarting] just ended; [listener] tells the callback once all events of the change are out. */
    private var restartEnded = false

    private fun endRestart() {
        if (!isRestarting) return
        isRestarting = false
        restartEnded = true
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            endRestart()
            if (mediaItem?.mediaId != _markers.value?.mediaId) clear() else reschedule()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) = reschedule()

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = reschedule()

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (seekingToLoopStart) return
            when (reason) {
                Player.DISCONTINUITY_REASON_SEEK,
                Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> {
                    if (reason == Player.DISCONTINUITY_REASON_SEEK && !isLoopSeek(oldPosition, newPosition)) {
                        endRestart()
                    }
                    val end = _markers.value?.endMs
                    passedB = end != null && newPosition.positionMs > end
                }
                // The song repeats from its start, so B lies ahead again.
                Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> passedB = false
            }
            reschedule()
        }

        // Runs after every listener got the single events of a change, so all of them see the
        // same isRestarting for it.
        override fun onEvents(player: Player, events: Player.Events) {
            val isRebuffering = player.playbackState == Player.STATE_BUFFERING &&
                player.playWhenReady &&
                player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
            if (!isRebuffering) endRestart()
            if (!restartEnded) return
            restartEnded = false
            if (!player.isPlaying) onRestartInterrupted()
        }
    }

    private val presentedPlayerListener: (Player) -> Unit = { player -> observe(player) }

    /**
     * Starts following the engine's presented player. [onRestartInterrupted] runs when something
     * else (a pause, lost audio focus, an error, a seek, another song) ended [isRestarting] while
     * the player was not playing, which [isRestarting] had hidden until then.
     */
    fun attach(onRestartInterrupted: () -> Unit = {}) {
        this.onRestartInterrupted = onRestartInterrupted
        engine.addTransitionDisplayPlayerListener(presentedPlayerListener)
        engine.addPlayerSwapListener(presentedPlayerListener)
        observe(engine.presentedPlayer)
    }

    fun detach() {
        engine.removeTransitionDisplayPlayerListener(presentedPlayerListener)
        engine.removePlayerSwapListener(presentedPlayerListener)
        observedPlayer?.removeListener(listener)
        observedPlayer = null
        isRestarting = false
        restartEnded = false
        onRestartInterrupted = {}
        clear()
    }

    /** Whether a seek event is the loop's own jump back to A. */
    fun isLoopSeek(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo): Boolean =
        isRestarting &&
            oldPosition.mediaItemIndex == newPosition.mediaItemIndex &&
            newPosition.positionMs == _markers.value?.startMs

    /** Marks A at the current position. False when nothing loopable is playing. */
    fun markA(): Boolean {
        val player = observedPlayer ?: return false
        val mediaId = loopableMediaId(player) ?: return false
        update(AbLoop.markA(_markers.value, mediaId, player.currentPosition))
        return true
    }

    /** Marks B at the current position. False without an A on this song or too close to it. */
    fun markB(): Boolean {
        val player = observedPlayer ?: return false
        val mediaId = loopableMediaId(player) ?: return false
        val next = AbLoop.markB(_markers.value, mediaId, player.currentPosition, player.duration) ?: return false
        update(next)
        return true
    }

    /** A, then B, then off: the seek bar's long-press. */
    fun cycle() {
        val player = observedPlayer ?: return
        val mediaId = loopableMediaId(player) ?: return
        update(AbLoop.cycle(_markers.value, mediaId, player.currentPosition, player.duration))
    }

    fun clear() = update(null)

    private fun loopableMediaId(player: Player): String? {
        val mediaId = player.currentMediaItem?.mediaId ?: return null
        if (RadioStationMedia.isStation(mediaId)) return null
        if (player.isCurrentMediaItemLive || !player.isCurrentMediaItemSeekable) return null
        return mediaId
    }

    private fun update(markers: AbLoopMarkers?) {
        _markers.value = markers
        consecutiveNoProgressSeeks = 0
        // Leaving audio offload can seek to where the song is, which after marking B is just past it.
        engine.setAbLoopActive(markers?.isLooping == true)
        passedB = false
        Timber.tag(TAG).d("A-B loop: %s", markers)
        reschedule()
    }

    private fun observe(player: Player) {
        if (observedPlayer === player) return
        observedPlayer?.removeListener(listener)
        observedPlayer = player
        isRestarting = false
        restartEnded = false
        player.addListener(listener)
        if (player.currentMediaItem?.mediaId != _markers.value?.mediaId) clear() else reschedule()
    }

    internal fun reschedule() {
        if (seekingToLoopStart) return
        cancelScheduled(check)
        val markers = _markers.value ?: return
        val player = observedPlayer ?: return
        if (!player.isPlaying) return
        val mediaId = loopableMediaId(player)
        if (mediaId != markers.mediaId) {
            clear()
            return
        }
        val endMs = markers.endMs
        when (
            val action = AbLoop.decide(
                markers = markers,
                positionMs = player.currentPosition,
                speed = player.playbackParameters.speed,
                passedB = passedB,
            )
        ) {
            AbLoopAction.Idle -> {
                consecutiveNoProgressSeeks = 0
            }
            is AbLoopAction.SeekTo -> {
                isRestarting = true
                seekingToLoopStart = true
                try {
                    player.seekTo(action.positionMs)
                } finally {
                    seekingToLoopStart = false
                }
                val afterSeekMs = player.currentPosition
                if (endMs != null && afterSeekMs >= endMs - AbLoop.EARLY_FIRE_TOLERANCE_MS) {
                    consecutiveNoProgressSeeks++
                    if (consecutiveNoProgressSeeks >= MAX_NO_PROGRESS_SEEKS) {
                        Timber.tag(TAG).w("Clearing A-B loop: seek to %d ms did not move before B (%d ms)", action.positionMs, endMs)
                        clear()
                    } else {
                        scheduleDelayed(NO_PROGRESS_BACKOFF_MS, check)
                    }
                } else {
                    consecutiveNoProgressSeeks = 0
                    scheduleDelayed(MIN_POST_SEEK_CHECK_MS, check)
                }
            }
            // Capped so skip-silence, which moves the position faster than the clock, cannot
            // carry playback far past B before the next look.
            is AbLoopAction.CheckAfter -> {
                consecutiveNoProgressSeeks = 0
                scheduleDelayed(action.delayMs.coerceAtMost(MAX_CHECK_DELAY_MS), check)
            }
        }
    }

    private companion object {
        const val TAG = "AbLoopController"
        const val MAX_CHECK_DELAY_MS = 5_000L
        const val MIN_POST_SEEK_CHECK_MS = 20L
        const val NO_PROGRESS_BACKOFF_MS = 100L
        const val MAX_NO_PROGRESS_SEEKS = 3
        val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    }
}
