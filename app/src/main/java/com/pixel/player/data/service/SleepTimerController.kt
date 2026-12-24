package com.pixel.player.data.service

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.service.SleepTimerSession.CountedPlay
import com.pixel.player.data.service.SleepTimerSession.Event
import com.pixel.player.data.service.SleepTimerSession.Timer
import com.pixel.player.data.service.player.DualPlayerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Enforces the sleep timers inside MusicService:
 *
 * - Duration: a wall-clock countdown on the service scope, for which the engine keeps the CPU
 *   awake while music plays, plus an [SleepTimerAlarmScheduler] alarm as a backstop. An inexact
 *   alarm may fire well after the requested time, so the alarm alone is not enough.
 * - End of track: a [DualPlayerEngine.SleepTimerHold] that turns crossfade off and pauses the
 *   master when the current item ends, whatever the queue, repeat or shuffle mode.
 * - Counted play: repeat-one with crossfade off (each loop is then a REPEAT transition we can
 *   count), and the same pause-at-end hold armed for the final loop.
 *
 * A duration countdown can be paused, resumed and extended; a paused one holds no alarm and
 * does not keep the CPU awake.
 *
 * Every state change is published to [SleepTimerSession] so the UI can mirror it.
 */
internal class SleepTimerController(
    private val engine: DualPlayerEngine,
    private val session: SleepTimerSession,
    private val scope: CoroutineScope,
    private val alarmScheduler: SleepTimerAlarmScheduler,
    /** The MediaSession's player, so a timed pause goes through the play/pause fade. */
    private val sessionPlayer: () -> Player,
    /** Remembers a newly chosen duration so the Quick Settings tile can start it again. */
    private val onDurationChosen: (minutes: Int) -> Unit,
    /** Keeps a timer that has to wait for the music, also when the service ends before that. */
    private val onTimerRequested: (SleepTimerRequest) -> Unit,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private var durationJob: Job? = null
    private var countdownEndsAtElapsed = 0L
    private var countedPlaysStarted = 0
    private var repeatModeBeforeCountedPlay: Int? = null

    private val pausedAtEndOfItemListener: () -> Unit = { onPausedAtEndOfItem() }

    fun attach() {
        engine.addPausedAtEndOfItemListener(pausedAtEndOfItemListener)
    }

    fun release() {
        engine.removePausedAtEndOfItemListener(pausedAtEndOfItemListener)
        cancelTimer()
        stopCountedPlay(restoreRepeatMode = false)
    }

    // ------------------------
    // Duration
    // ------------------------

    fun setDurationTimer(minutes: Int) {
        cancelTimer()
        if (minutes <= 0) return
        val clampedMinutes = minutes.coerceAtMost(SleepTimerCommands.MAX_MINUTES)
        onDurationChosen(clampedMinutes)
        val durationMs = clampedMinutes * 60_000L
        runCountdown(totalMillis = durationMs, remainingMillis = durationMs)
        Timber.tag(TAG).d("Duration sleep timer set for %d minutes", clampedMinutes)
    }

    /**
     * For timers set from outside the app. While nothing plays the service can end at any time and
     * take a countdown with it, so the timer is then left as a [SleepTimerRequest].
     */
    fun startTimerWithMusic(minutes: Int) {
        if (SleepTimerRequest.isNeeded(sessionPlayer().hasForegroundPlaybackIntent(), session.timer.value)) {
            onTimerRequested(SleepTimerRequest.of(minutes, wallClock()))
        } else {
            setDurationTimer(minutes)
        }
    }

    /** Freezes a running countdown; playback is not touched. */
    fun pauseDurationTimer() {
        val timer = session.timer.value as? Timer.Duration ?: return
        if (timer.isPaused) return
        val remaining = (countdownEndsAtElapsed - elapsedRealtime()).coerceAtLeast(0L)
        stopCountdown()
        session.setTimer(timer.copy(pausedRemainingMillis = remaining))
        applyEngineHold()
        Timber.tag(TAG).d("Duration sleep timer paused with %d ms left", remaining)
    }

    fun resumeDurationTimer() {
        val timer = session.timer.value as? Timer.Duration ?: return
        val remaining = timer.pausedRemainingMillis ?: return
        runCountdown(totalMillis = timer.totalMillis, remainingMillis = remaining)
        Timber.tag(TAG).d("Duration sleep timer resumed with %d ms left", remaining)
    }

    /** Adds [minutes] to a running or paused countdown, capped at [SleepTimerCommands.MAX_MINUTES]. */
    fun extendDurationTimer(minutes: Int) {
        val timer = session.timer.value as? Timer.Duration ?: return
        if (minutes <= 0) return
        val maxTotalMillis = SleepTimerCommands.MAX_MINUTES * 60_000L
        val extraMillis = minutes.coerceAtMost(SleepTimerCommands.MAX_MINUTES) * 60_000L
        val total = (timer.totalMillis + extraMillis).coerceAtMost(maxTotalMillis)
        val pausedRemaining = timer.pausedRemainingMillis
        if (pausedRemaining != null) {
            val nextRemaining = (pausedRemaining + extraMillis).coerceAtMost(maxTotalMillis)
            session.setTimer(timer.copy(totalMillis = total, pausedRemainingMillis = nextRemaining))
        } else {
            val remaining = (countdownEndsAtElapsed - elapsedRealtime()).coerceAtLeast(0L)
            val nextRemaining = (remaining + extraMillis).coerceAtMost(maxTotalMillis)
            runCountdown(totalMillis = total, remainingMillis = nextRemaining)
        }
        Timber.tag(TAG).d("Duration sleep timer extended by %d minutes", minutes)
    }

    /** Runs a sleep-timer command from the notification, the Quick Settings tile or the UI. */
    fun handleCommand(command: String, minutes: Int) {
        when (command) {
            SleepTimerCommands.ACTION_START -> startTimerWithMusic(minutes)
            SleepTimerCommands.ACTION_PAUSE -> pauseDurationTimer()
            SleepTimerCommands.ACTION_RESUME -> resumeDurationTimer()
            SleepTimerCommands.ACTION_EXTEND -> extendDurationTimer(minutes)
            SleepTimerCommands.ACTION_CANCEL -> cancelTimer()
            MusicService.ACTION_SLEEP_TIMER_EXPIRED -> onDurationExpired()
            else -> Timber.tag(TAG).w("Unknown sleep timer command %s", command)
        }
    }

    private fun runCountdown(totalMillis: Long, remainingMillis: Long) {
        stopCountdown()
        val endsAtElapsed = elapsedRealtime() + remainingMillis
        val endsAtMillis = wallClock() + remainingMillis
        countdownEndsAtElapsed = endsAtElapsed
        alarmScheduler.schedule(endsAtMillis)
        durationJob = scope.launch {
            // Short slices against elapsedRealtime: a single long delay runs on uptime, which
            // stands still whenever the CPU sleeps.
            while (true) {
                val remaining = endsAtElapsed - elapsedRealtime()
                if (remaining <= 0L) break
                delay(remaining.coerceAtMost(DURATION_CHECK_SLICE_MS))
            }
            onDurationExpired()
        }
        session.setTimer(Timer.Duration(endsAtMillis = endsAtMillis, totalMillis = totalMillis))
        applyEngineHold()
    }

    private fun stopCountdown() {
        durationJob?.cancel()
        durationJob = null
        alarmScheduler.cancel()
    }

    /** The countdown or the backstop alarm ran out, whichever came first. */
    fun onDurationExpired() {
        val timer = session.timer.value as? Timer.Duration ?: return
        if (timer.isPaused) return
        Timber.tag(TAG).d("Duration sleep timer expired. Pausing playback.")
        // Before the timer goes: the engine keeps the CPU awake for it, and then until the pause
        // has faded out.
        sessionPlayer().pause()
        cancelTimer()
        session.emit(Event.DurationExpired)
    }

    // ------------------------
    // End of track
    // ------------------------

    fun setEndOfTrackTimer(enabled: Boolean) {
        if (!enabled) {
            if (session.timer.value is Timer.EndOfTrack) cancelTimer()
            return
        }
        val songId = sessionPlayer().currentMediaItem?.mediaId
        if (songId.isNullOrBlank()) {
            Timber.tag(TAG).d("End-of-track timer ignored: no active song")
            return
        }
        // A live stream never ends.
        if (RadioStationMedia.isStation(songId)) return
        cancelTimer()
        // Both pause at the end of the current item; the end-of-track timer wins.
        stopCountedPlay(restoreRepeatMode = true)
        session.setTimer(Timer.EndOfTrack(songId))
        applyEngineHold()
        Timber.tag(TAG).d("End-of-track timer set for mediaId=%s", songId)
    }

    fun cancelTimer() {
        stopCountdown()
        if (session.timer.value != null) {
            session.setTimer(null)
        }
        applyEngineHold()
    }

    // ------------------------
    // Counted play
    // ------------------------

    /** The repeat mode the user chose, also while counted play repeats the song instead. */
    val userRepeatMode: Int
        get() = repeatModeBeforeCountedPlay ?: sessionPlayer().repeatMode

    fun startCountedPlay(count: Int) {
        val player = sessionPlayer()
        val songId = player.currentMediaItem?.mediaId ?: return
        if (RadioStationMedia.isStation(songId)) return
        stopCountedPlay(restoreRepeatMode = true)
        if (session.timer.value is Timer.EndOfTrack) cancelTimer()

        countedPlaysStarted = 1
        repeatModeBeforeCountedPlay = player.repeatMode
        session.setCountedPlay(CountedPlay(songId, count.coerceAtLeast(1)))
        player.repeatMode = Player.REPEAT_MODE_ONE
        applyEngineHold()
        Timber.tag(TAG).d("Counted play started: %d plays of mediaId=%s", count, songId)
    }

    fun stopCountedPlay(restoreRepeatMode: Boolean = true) {
        if (session.countedPlay.value == null) return
        val previousRepeatMode = repeatModeBeforeCountedPlay
        session.setCountedPlay(null)
        countedPlaysStarted = 0
        repeatModeBeforeCountedPlay = null
        applyEngineHold()
        if (restoreRepeatMode && previousRepeatMode != null) {
            sessionPlayer().repeatMode = previousRepeatMode
        }
    }

    // ------------------------
    // Player events (forwarded from MusicService's session-player listener)
    // ------------------------

    fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val newSongId = mediaItem?.mediaId
        val isNaturalEnd = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT

        (session.timer.value as? Timer.EndOfTrack)?.let { endOfTrack ->
            if (isNaturalEnd) {
                // The pause-at-end hold should have stopped us first; if the track still
                // rolled over, stop on the start of the next one.
                Timber.tag(TAG).w("End-of-track hold missed the boundary; pausing after it.")
                val player = sessionPlayer()
                player.pause()
                player.seekTo(0L)
                finishEndOfTrack(endOfTrack)
            } else if (newSongId != endOfTrack.songId) {
                cancelTimer()
                session.emit(Event.EndOfTrackCancelledBySongChange(endOfTrack.songId, newSongId))
            }
        }

        session.countedPlay.value?.let { countedPlay ->
            if (newSongId != countedPlay.songId) {
                stopCountedPlay(restoreRepeatMode = true)
            } else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                countedPlaysStarted++
                if (countedPlaysStarted > countedPlay.total) {
                    // The hold should have paused before this loop; stop at its start instead.
                    sessionPlayer().pause()
                    finishCountedPlay(countedPlay)
                } else {
                    applyEngineHold()
                }
            }
        }
    }

    fun onRepeatModeChanged(repeatMode: Int) {
        // The user chose another repeat mode mid-count: accept it instead of fighting back.
        if (session.countedPlay.value != null && repeatMode != Player.REPEAT_MODE_ONE) {
            stopCountedPlay(restoreRepeatMode = false)
        }
    }

    fun onPlaybackEnded() {
        // The pause at the end of the last song is reported next. Ending the timer before it would
        // lift the hold that tells the engine to stay paused; onPausedAtEndOfItem ends it.
        if (!sessionPlayer().playWhenReady) return
        (session.timer.value as? Timer.EndOfTrack)?.let { finishEndOfTrack(it) }
    }

    private fun onPausedAtEndOfItem() {
        val endOfTrack = session.timer.value as? Timer.EndOfTrack
        if (endOfTrack != null) {
            finishEndOfTrack(endOfTrack)
            // Park on the start of what would have played next, so pressing play continues
            // the queue instead of finishing a song that already ended.
            val player = sessionPlayer()
            if (player.repeatMode != Player.REPEAT_MODE_ONE && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
            } else {
                player.seekTo(0L)
            }
            return
        }
        session.countedPlay.value?.let { countedPlay ->
            finishCountedPlay(countedPlay)
            sessionPlayer().seekTo(0L)
        }
    }

    private fun finishEndOfTrack(endOfTrack: Timer.EndOfTrack) {
        Timber.tag(TAG).d("End-of-track timer reached for mediaId=%s", endOfTrack.songId)
        cancelTimer()
        session.emit(Event.EndOfTrackReached(endOfTrack.songId))
    }

    private fun finishCountedPlay(countedPlay: CountedPlay) {
        Timber.tag(TAG).d("Counted play finished after %d plays", countedPlay.total)
        stopCountedPlay(restoreRepeatMode = true)
        session.emit(Event.CountedPlayFinished(countedPlay.songId))
    }

    private fun applyEngineHold() {
        val timer = session.timer.value
        val countedPlay = session.countedPlay.value
        val onFinalCountedPlay = countedPlay != null && countedPlaysStarted >= countedPlay.total
        engine.setSleepTimerHold(
            DualPlayerEngine.SleepTimerHold(
                suppressCrossfade = timer is Timer.EndOfTrack || countedPlay != null,
                pauseAtEndOfCurrentItem = timer is Timer.EndOfTrack || onFinalCountedPlay,
                keepCpuAwake = timer is Timer.Duration && !timer.isPaused,
            )
        )
    }

    private companion object {
        const val TAG = "SleepTimerController"
        const val DURATION_CHECK_SLICE_MS = 15_000L
    }
}
