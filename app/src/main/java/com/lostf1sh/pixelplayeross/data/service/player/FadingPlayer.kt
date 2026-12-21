package com.lostf1sh.pixelplayeross.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.lostf1sh.pixelplayeross.data.preferences.DEFAULT_PLAY_PAUSE_FADE_DURATION_MS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Wraps the session-facing player so play/pause ramp the volume over a short fade instead
 * of cutting the audio hard.
 *
 * The fade target is captured from the inner player at fade start: ReplayGain writes its
 * normalized volume directly on the engine's master player (not through this wrapper), so
 * tracking only wrapper-side [setVolume] calls would make every fade end at full volume and
 * defeat the normalization. [getVolume] reports the logical volume during a fade rather
 * than the transient mid-ramp value.
 *
 * A pause is reported as soon as its fade starts, not when the engine player stops at the
 * end of it. Controllers show a pause optimistically; a session that went on reporting
 * "playing" for the length of the fade overwrote that, so the pause button answered half a
 * second late and a second tap inside the fade paused again instead of resuming.
 *
 * [fadeDurationMsProvider] supplies the fade length from the user's preference; it is read
 * on every play/pause so a change applies without rebuilding the session player. A duration
 * of 0 disables the fade: play and pause go straight to the engine player at the settled
 * volume, with no ramp and no synthetic state reporting. [stop] never fades, whatever the
 * duration: callers clear the media items right after it, so it has to take effect at once,
 * and it cuts short any play/pause fade still running.
 *
 * [onPauseOrStopRequested] runs before a pause/stop reaches the inner player. During a
 * crossfade the session presents only one of the engine's two players, so the engine
 * needs the heads-up to cancel the transition and silence the other player; otherwise
 * the track the session does not present keeps sounding after the pause. It runs first
 * so a volume the cancellation restores is the one the pause fade then ramps down from.
 */
@OptIn(UnstableApi::class)
class FadingPlayer(
    val innerPlayer: Player,
    private val scope: CoroutineScope,
    private val fadeDurationMsProvider: () -> Int = { DEFAULT_PLAY_PAUSE_FADE_DURATION_MS },
    private val onPauseOrStopRequested: () -> Unit = {},
) : ForwardingPlayer(innerPlayer) {

    private var fadeJob: Job? = null
    // Volume the player should sit at when no fade is running.
    private var logicalVolume = innerPlayer.volume
    // True while a pause fade ramps down: the pause is decided, only the audio trails it.
    private var isFadingToPause = false
    private val listeners = LinkedHashSet<Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        listeners.add(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners.remove(listener)
        super.removeListener(listener)
    }

    override fun getPlayWhenReady(): Boolean = !isFadingToPause && super.getPlayWhenReady()

    override fun isPlaying(): Boolean = !isFadingToPause && super.isPlaying()

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (!playWhenReady) onPauseOrStopRequested()
        if (playWhenReady && isFadingToPause) {
            // The engine player is still playing, so it would ignore this and the fade
            // would go on to pause it.
            play()
        } else {
            super.setPlayWhenReady(playWhenReady)
        }
    }

    /**
     * Enters or leaves the pause fade and tells listeners what that changes in the reported
     * state. The engine player emits nothing here: it keeps playing until the fade ends, and
     * never stopped if the fade is cut short.
     */
    private fun setFadingToPause(fading: Boolean) {
        if (isFadingToPause == fading) return
        val playWhenReadyBefore = playWhenReady
        val isPlayingBefore = isPlaying
        isFadingToPause = fading
        val playWhenReadyNow = playWhenReady
        val isPlayingNow = isPlaying
        if (playWhenReadyBefore == playWhenReadyNow && isPlayingBefore == isPlayingNow) return
        for (listener in listeners.toList()) {
            if (playWhenReadyBefore != playWhenReadyNow) {
                listener.onPlayWhenReadyChanged(
                    playWhenReadyNow,
                    Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
                )
            }
            if (isPlayingBefore != isPlayingNow) {
                listener.onIsPlayingChanged(isPlayingNow)
            }
        }
    }

    override fun setVolume(volume: Float) {
        logicalVolume = volume
        if (fadeJob?.isActive != true) {
            super.setVolume(volume)
        }
    }

    override fun getVolume(): Float {
        return if (fadeJob?.isActive == true) logicalVolume else super.getVolume()
    }

    /**
     * The volume a fade should return the player to. Outside a fade that is the engine
     * player's own volume, where ReplayGain (or the user) set it. Mid-fade the engine player
     * only holds a ramp step, so reading it would make every later fade end near silence.
     */
    private fun settledVolume(): Float =
        if (fadeJob?.isActive == true) logicalVolume else innerPlayer.volume

    override fun play() {
        val fadeDurationMs = fadeDurationMsProvider().coerceAtLeast(0)
        val targetVolume = settledVolume()
        fadeJob?.cancel()
        logicalVolume = targetVolume
        if (innerPlayer.isPlaying || fadeDurationMs == 0) {
            // A pause fade cut short here has left the volume partway down, and with the
            // fade disabled there is no ramp to bring it back up.
            super.setVolume(targetVolume)
            setFadingToPause(false)
            super.play()
            return
        }

        setFadingToPause(false)
        super.setVolume(0f)
        super.play()

        fadeJob = scope.launch(Dispatchers.Main) {
            val stepTime = fadeDurationMs.toLong() / FADE_STEPS
            for (i in 1..FADE_STEPS) {
                if (!isActive) break
                val volume = (i.toFloat() / FADE_STEPS) * logicalVolume
                super.setVolume(volume)
                delay(stepTime)
            }
            super.setVolume(logicalVolume)
        }
    }

    override fun pause() {
        onPauseOrStopRequested()
        val fadeDurationMs = fadeDurationMsProvider().coerceAtLeast(0)
        val settledVolume = settledVolume()
        fadeJob?.cancel()
        logicalVolume = settledVolume
        if (!innerPlayer.isPlaying || fadeDurationMs == 0) {
            super.pause()
            // A play fade cut short while buffering has left the volume partway up, and
            // with the fade disabled the engine player stops at whatever volume it holds.
            super.setVolume(settledVolume)
            setFadingToPause(false)
            return
        }

        setFadingToPause(true)

        // Ramp down from where the volume is now, which is below the settled level when
        // this cuts a play fade short.
        val startVolume = innerPlayer.volume
        fadeJob = scope.launch(Dispatchers.Main) {
            val stepTime = fadeDurationMs.toLong() / FADE_STEPS
            for (i in 1..FADE_STEPS) {
                if (!isActive) break
                val volume = ((FADE_STEPS - i).toFloat() / FADE_STEPS) * startVolume
                super.setVolume(volume)
                delay(stepTime)
            }
            super.setVolume(0f)
            super.pause()
            // Restore the logical volume so the paused player resumes from the right level.
            super.setVolume(logicalVolume)
            setFadingToPause(false)
        }
    }

    override fun stop() {
        onPauseOrStopRequested()
        // No fade here at any duration; see the class doc.
        // Capture the settled volume before cancelling, as pause() does: outside a fade
        // the engine player's own volume is current (ReplayGain writes it directly), and
        // restoring the cached logicalVolume would overwrite it with a stale level.
        val settledVolume = settledVolume()
        fadeJob?.cancel()
        logicalVolume = settledVolume
        super.stop()
        // A fade cut short by the stop would have restored this at its end; leaving the
        // mid-ramp volume behind would make the next play fade end near silence.
        super.setVolume(settledVolume)
        setFadingToPause(false)
    }

    private companion object {
        const val FADE_STEPS = 25
    }
}
