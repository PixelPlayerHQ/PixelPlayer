package com.pixel.player.data.service

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.pixel.player.data.media.ReplayGainManager
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.data.youtube.YouTubeIds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Keeps the player volume at the ReplayGain level of the song that plays.
 *
 * While ReplayGain is on it owns the volume; when it is turned off, the volume goes back to full
 * once and is then left alone. The volume of a song is only ever used for that song.
 *
 * It writes to the session's player, so that a play/pause ramp ends at the new level instead of
 * overwriting it. While a crossfade fades a song in, the engine owns the volumes and is told the
 * level the fade has to end at.
 *
 * Main-thread only, like the players; gains are read on an IO thread.
 */
class ReplayGainProcessor(
    private val engine: DualPlayerEngine,
    private val replayGainManager: ReplayGainManager,
    private val scope: CoroutineScope,
    /** The player the MediaSession presents. */
    private val sessionPlayer: () -> Player,
) {
    private var enabled = false
    private var useAlbumGain = false
    private var job: Job? = null

    /** The last song a volume was worked out for; null while the volume is not ReplayGain's. */
    private var levelled: LevelledSong? = null

    private class LevelledSong(val mediaId: String, val volume: Float)

    fun setEnabled(value: Boolean) {
        if (enabled == value) return
        enabled = value
        refresh()
    }

    fun setUseAlbumGain(value: Boolean) {
        if (useAlbumGain == value) return
        useAlbumGain = value
        refresh()
    }

    fun cancel() {
        job?.cancel()
    }

    /** Works out the volume of the current song again, after its gain or a setting changed. */
    fun refresh() = apply(sessionPlayer().currentMediaItem)

    /**
     * Gives [mediaItem], the session's current song, its volume: at once when its gain is known,
     * otherwise as soon as it was read. Until then the volume stays where it was.
     */
    fun apply(mediaItem: MediaItem?) {
        job?.cancel()
        if (!enabled) {
            if (levelled != null) {
                levelled = null
                setVolume(FULL_VOLUME)
            }
            return
        }
        if (mediaItem == null) return

        replayGainManager.cachedReplayGain(mediaItem)?.let { level(mediaItem, it) }
        if (!mayRead(mediaItem)) return
        job = scope.launch {
            val gain = replayGainManager.readReplayGain(mediaItem)
            if (sessionPlayer().currentMediaItem?.mediaId == mediaItem.mediaId) level(mediaItem, gain)
        }
    }

    /** Reads the gain of a song that may play next, so that [apply] knows it at once. */
    fun prefetch(mediaItem: MediaItem) {
        if (!enabled || !mayRead(mediaItem)) return
        scope.launch { replayGainManager.readReplayGain(mediaItem) }
    }

    /**
     * The gain of a YouTube song comes from YouTube, which nobody contacts for a queue that is only
     * there, paused. To be followed by [refresh] when playback starts.
     */
    private fun mayRead(mediaItem: MediaItem): Boolean =
        !YouTubeIds.isSongUri(mediaItem.localConfiguration?.uri?.toString()) || sessionPlayer().playWhenReady

    /**
     * A crossfade ended, or was called off. The fade ends at the right level only when that was
     * known in time, and a setting may have changed meanwhile.
     */
    fun onTransitionFinished() {
        val mediaItem = sessionPlayer().currentMediaItem
        val known = levelled?.takeIf { enabled && it.mediaId == mediaItem?.mediaId }
        if (known != null) setVolume(known.volume) else apply(mediaItem)
    }

    private fun level(mediaItem: MediaItem, gain: ReplayGainManager.ReplayGainValues) {
        val volume = replayGainManager.getVolumeMultiplier(gain, useAlbumGain).coerceIn(0f, FULL_VOLUME)
        levelled = LevelledSong(mediaItem.mediaId, volume)
        setVolume(volume)
        Timber.tag(TAG).d("ReplayGain: volume %.2f for %s", volume, mediaItem.mediaMetadata.title)
    }

    private fun setVolume(volume: Float) {
        if (engine.isIncomingPresented) {
            engine.incomingTrackReplayGainVolume = volume
        } else {
            sessionPlayer().volume = volume
        }
    }

    private companion object {
        const val TAG = "ReplayGainProcessor"
        const val FULL_VOLUME = 1f
    }
}
