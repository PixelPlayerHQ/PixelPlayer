package com.pixel.player.data.service.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * Calls [onSongStarted] exactly once for every song that starts on the player the MediaSession
 * presents: the player moves on or repeats, the user skips or plays something else, or a
 * crossfade presents the next song. That one starts on the other player before anyone listens to
 * it, so its media item transition is never seen.
 *
 * Neither is there a transition when a song that ended is sought back into. It starts again once
 * it is to play from there, with the reason of a seek.
 *
 * `reason` is a [Player.MediaItemTransitionReason]. A rebuilt player goes on with the same song,
 * which does not start again.
 *
 * Main-thread only, like the players.
 */
internal class SongStartMonitor(
    private val engine: DualPlayerEngine,
    private val onSongStarted: (player: Player, mediaItem: MediaItem?, reason: Int) -> Unit,
) {
    private var observedPlayer: Player? = null
    private var hasEnded = false

    /** The song ended and was sought back into, but has not been played since. */
    private var awaitsReplay = false

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            forgetEnd()
            observedPlayer?.let { onSongStarted(it, mediaItem, reason) }
        }

        // Comes before the media item transition and the playback state of the same seek.
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (hasEnded && reason == Player.DISCONTINUITY_REASON_SEEK) awaitsReplay = true
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                hasEnded = true
                awaitsReplay = false
            } else {
                reportReplay()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = reportReplay()
    }

    private fun reportReplay() {
        val player = observedPlayer ?: return
        if (!awaitsReplay || !player.playWhenReady || player.playbackState == Player.STATE_IDLE) return
        forgetEnd()
        onSongStarted(player, player.currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    private fun forgetEnd() {
        hasEnded = false
        awaitsReplay = false
    }

    private val swapListener: (Player) -> Unit = { player -> observe(player) }

    private val presentedListener: (Player) -> Unit = { player ->
        observe(player)
        val reason = if (player.repeatMode == Player.REPEAT_MODE_ONE) {
            Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
        } else {
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        }
        onSongStarted(player, player.currentMediaItem, reason)
    }

    fun attach() {
        engine.addTransitionDisplayPlayerListener(presentedListener)
        engine.addPlayerSwapListener(swapListener)
        observe(engine.presentedPlayer)
    }

    fun detach() {
        engine.removeTransitionDisplayPlayerListener(presentedListener)
        engine.removePlayerSwapListener(swapListener)
        observedPlayer?.removeListener(listener)
        observedPlayer = null
    }

    private fun observe(player: Player) {
        if (observedPlayer === player) return
        observedPlayer?.removeListener(listener)
        forgetEnd()
        observedPlayer = player
        player.addListener(listener)
    }
}
