package com.lostf1sh.pixelplayeross.data.abloop

import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the A-B repeat on the engine's master player. Instead of polling, it schedules one
 * main-thread check for the moment playback should reach B (scaled by speed) and reschedules
 * on every play/pause, seek, speed change and player swap. The loop ends when the song changes.
 *
 * Main-thread only, like the players.
 */
@Singleton
class AbLoopController @Inject constructor(
    private val engine: DualPlayerEngine,
) {
    private val _markers = MutableStateFlow<AbLoopMarkers?>(null)

    /** Markers for seek bars; compare [AbLoopMarkers.mediaId] with the song on screen. */
    val markers: StateFlow<AbLoopMarkers?> = _markers.asStateFlow()

    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable { reschedule() }
    private var observedPlayer: Player? = null
    private var passedB = false

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem?.mediaId != _markers.value?.mediaId) clear() else reschedule()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) = reschedule()

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = reschedule()

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                val end = _markers.value?.endMs
                passedB = end != null && newPosition.positionMs > end
            }
            reschedule()
        }
    }

    private val swapListener: (Player) -> Unit = { player -> observe(player) }

    fun attach() {
        engine.addPlayerSwapListener(swapListener)
        observe(engine.masterPlayer)
    }

    fun detach() {
        engine.removePlayerSwapListener(swapListener)
        observedPlayer?.removeListener(listener)
        observedPlayer = null
        clear()
    }

    /** Marks A at the current position. False when nothing is playing. */
    fun markA(): Boolean {
        val player = observedPlayer ?: return false
        val mediaId = player.currentMediaItem?.mediaId ?: return false
        update(AbLoop.markA(_markers.value, mediaId, player.currentPosition))
        return true
    }

    /** Marks B at the current position. False without an A on this song or too close to it. */
    fun markB(): Boolean {
        val player = observedPlayer ?: return false
        val mediaId = player.currentMediaItem?.mediaId ?: return false
        val next = AbLoop.markB(_markers.value, mediaId, player.currentPosition, player.duration) ?: return false
        update(next)
        return true
    }

    /** A, then B, then off: the seek bar's long-press. */
    fun cycle() {
        val player = observedPlayer ?: return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        update(AbLoop.cycle(_markers.value, mediaId, player.currentPosition, player.duration))
    }

    fun clear() = update(null)

    private fun update(markers: AbLoopMarkers?) {
        _markers.value = markers
        passedB = false
        engine.setAbLoopActive(markers?.isLooping == true)
        Timber.tag(TAG).d("A-B loop: %s", markers)
        reschedule()
    }

    private fun observe(player: Player) {
        if (observedPlayer === player) return
        observedPlayer?.removeListener(listener)
        observedPlayer = player
        player.addListener(listener)
        if (player.currentMediaItem?.mediaId != _markers.value?.mediaId) clear() else reschedule()
    }

    private fun reschedule() {
        handler.removeCallbacks(check)
        val markers = _markers.value ?: return
        val player = observedPlayer ?: return
        if (!player.isPlaying || player.currentMediaItem?.mediaId != markers.mediaId) return
        when (
            val action = AbLoop.decide(
                markers = markers,
                positionMs = player.currentPosition,
                speed = player.playbackParameters.speed,
                passedB = passedB,
            )
        ) {
            AbLoopAction.Idle -> Unit
            is AbLoopAction.SeekTo -> player.seekTo(action.positionMs)
            // Capped so skip-silence, which moves the position faster than the clock, cannot
            // carry playback far past B before the next look.
            is AbLoopAction.CheckAfter -> handler.postDelayed(check, action.delayMs.coerceAtMost(MAX_CHECK_DELAY_MS))
        }
    }

    private companion object {
        const val TAG = "AbLoopController"
        const val MAX_CHECK_DELAY_MS = 5_000L
    }
}
