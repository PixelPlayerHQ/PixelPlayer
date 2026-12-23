package com.pixel.player.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import com.pixel.player.data.media.TrackBpmRepository
import com.pixel.player.data.model.TransitionMode
import com.pixel.player.data.model.TransitionResolution
import com.pixel.player.data.model.TransitionSource
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.TransitionRepository
import com.pixel.player.utils.MediaItemBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

private data class TransitionSettingsSnapshot(
    val resolution: TransitionResolution,
    val isCrossfadeEnabled: Boolean,
    val isSmartEnabled: Boolean,
)

/**
 * Whether a crossfade dropped by a queue edit can still be prepared again before the song ends:
 * scheduling waits a moment and the next song then loads from scratch. An unknown duration
 * leaves the time.
 */
internal fun hasTimeToRescheduleTransition(durationMs: Long, positionMs: Long, speed: Float): Boolean {
    if (durationMs == C.TIME_UNSET || durationMs <= 0L) return true
    return (durationMs - positionMs) / speed.coerceAtLeast(0.1f) >= MIN_RESCHEDULE_TIME_MS
}

private const val MIN_RESCHEDULE_TIME_MS = 2_000L

/**
 * Orchestrates song transitions by observing the player state and
 * commanding the DualPlayerEngine.
 */
@OptIn(UnstableApi::class)
@Singleton
class TransitionController @Inject constructor(
    private val engine: DualPlayerEngine,
    private val transitionRepository: TransitionRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val trackBpmRepository: TrackBpmRepository,
) {
    private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var transitionListener: Player.Listener? = null
    private var transitionSchedulerJob: Job? = null
    private var currentObservedPlayer: Player? = null
    private var needsDurationReschedule = false

    /** Player and song [transitionSchedulerJob] was started for. */
    private var scheduledPlayer: Player? = null
    private var scheduledMediaId: String? = null

    /** Counts schedules, so a cancelled one cannot release the pause its successor relies on. */
    private var scheduleGeneration = 0L

    private val swapListener: (Player) -> Unit = { newPlayer ->
        Timber.tag("TransitionDebug").d("Controller detected player swap. Moving listener.")
        transitionListener?.let { listener ->
            currentObservedPlayer?.removeListener(listener)
            currentObservedPlayer = newPlayer
            newPlayer.addListener(listener)

            if (newPlayer.isPlaying) {
                val item = newPlayer.currentMediaItem
                if (item != null) {
                    scope.launch {
                        delay(1_000L)
                        if (currentObservedPlayer === newPlayer &&
                            newPlayer.currentMediaItem?.mediaId == item.mediaId
                        ) {
                            scheduleTransitionFor(item)
                        }
                    }
                }
            }
        }
    }

    /**
     * Attaches the controller to the player engine to start listening for state changes.
     */
    fun initialize() {
        if (transitionListener != null) return

        Timber.tag("TransitionDebug").d("Initializing TransitionController...")

        if (scope.coroutineContext[Job]?.isActive != true) {
            scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        }

        transitionListener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                Timber.tag("TransitionDebug").d("onMediaItemTransition: %s (reason=%d)", mediaItem?.mediaId, reason)
                engine.setPauseAtEndOfMediaItems(shouldPause = false)

                mediaItem?.let { scheduleTransitionFor(it) }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    if (!engine.isTransitionRunning()) {
                        transitionSchedulerJob?.cancel()
                        // Also ends the hold of a song that reached its end before the crossfade
                        // could start; the job may not have got far enough to release it.
                        engine.setPauseAtEndOfMediaItems(shouldPause = false)
                    }
                    return
                }
                val job = transitionSchedulerJob
                if (job == null || !job.isActive || needsDurationReschedule ||
                    scheduledPlayer !== engine.masterPlayer
                ) {
                    needsDurationReschedule = false
                    Timber.tag("TransitionDebug").d("Playback resumed. Checking if transition needs scheduling.")
                    engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if ((reason == Player.DISCONTINUITY_REASON_SEEK ||
                        reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) &&
                    !engine.isTransitionRunning() &&
                    engine.masterPlayer.isPlaying
                ) {
                    engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (!engine.isTransitionRunning() && engine.masterPlayer.isPlaying) {
                    engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && needsDurationReschedule) {
                    val player = engine.masterPlayer
                    val duration = player.duration
                    if (duration != C.TIME_UNSET && duration > 0) {
                        needsDurationReschedule = false
                        Timber.tag("TransitionDebug").d("Player became ready with valid duration (%d). Rescheduling transition.", duration)
                        player.currentMediaItem?.let { scheduleTransitionFor(it) }
                    }
                }
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    Timber.tag("TransitionDebug").d("Timeline changed (reason=%d). Cancelling pending transition.", reason)
                    transitionSchedulerJob?.cancel()

                    val player = engine.masterPlayer
                    val currentItem = player.currentMediaItem
                    val sameSong = currentItem != null &&
                        scheduledPlayer === player &&
                        scheduledMediaId == currentItem.mediaId
                    val hasTime = hasTimeToRescheduleTransition(
                        durationMs = player.duration,
                        positionMs = player.currentPosition,
                        speed = player.playbackParameters.speed
                    )
                    engine.cancelNext(keepPauseAtEnd = sameSong && hasTime)
                    if (sameSong && !hasTime) {
                        Timber.tag("TransitionDebug").d("Too close to the end to crossfade after the queue edit.")
                        return
                    }
                    currentItem?.let { scheduleTransitionFor(it, keepPauseAtEnd = sameSong) }
                } else if (needsDurationReschedule) {
                    val duration = engine.masterPlayer.duration
                    if (duration != C.TIME_UNSET && duration > 0) {
                        needsDurationReschedule = false
                        Timber.tag("TransitionDebug").d("Timeline updated with valid duration (%d). Rescheduling transition.", duration)
                        engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
                    }
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                Timber.tag("TransitionDebug").d("Repeat mode changed to %d. Rescheduling transition.", repeatMode)
                transitionSchedulerJob?.cancel()
                engine.cancelNext()
                engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
            }
        }

        currentObservedPlayer = engine.masterPlayer
        currentObservedPlayer?.addListener(transitionListener!!)
        engine.addPlayerSwapListener(swapListener)

        // A sleep timer that stops at the end of the track, or an A-B loop, must not crossfade
        // into the next one; once it clears, the current track gets its transition back. A
        // crossfade that is already running is left alone: the swap reschedules for the
        // incoming track.
        scope.launch {
            engine.crossfadeSuppressionChanges
                .drop(1)
                .collect {
                    if (engine.isTransitionRunning()) return@collect
                    engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
                }
        }
    }

    /** [keepPauseAtEnd]: see [DualPlayerEngine.cancelNext]. */
    private fun scheduleTransitionFor(currentMediaItem: MediaItem, keepPauseAtEnd: Boolean = false) {
        transitionSchedulerJob?.cancel()
        needsDurationReschedule = false
        scheduledPlayer = engine.masterPlayer
        scheduledMediaId = currentMediaItem.mediaId
        scheduleGeneration += 1
        val generation = scheduleGeneration
        if (!keepPauseAtEnd) engine.setPauseAtEndOfMediaItems(shouldPause = false)

        if (engine.isCrossfadeSuppressed()) {
            Timber.tag("TransitionDebug").d("Sleep timer or A-B loop holds the track. No transition.")
            if (!engine.isTransitionRunning()) engine.cancelNext()
            return
        }

        transitionSchedulerJob = scope.launch {
            if (engine.isTransitionRunning()) {
                Timber.tag("TransitionDebug").d("Cancelling active transition to schedule next...")
                engine.cancelNext()
            }

            delay(1500)

            val player = engine.masterPlayer
            if (player.currentMediaItem?.mediaId != currentMediaItem.mediaId) {
                Timber.tag("TransitionDebug").d(
                    "Track changed while waiting to schedule transition (%s -> %s). Skipping.",
                    currentMediaItem.mediaId,
                    player.currentMediaItem?.mediaId,
                )
                return@launch
            }
            val repeatMode = player.repeatMode
            val transitionTarget = engine.getNextTransitionTarget(currentMediaItem, repeatMode)

            if (transitionTarget == null) {
                Timber.tag("TransitionDebug").d(
                    "No next track (currentIndex=%d, count=%d, repeatMode=%d). No transition.",
                    player.currentMediaItemIndex,
                    player.mediaItemCount,
                    repeatMode,
                )
                engine.cancelNext()
                return@launch
            }

            val nextMediaItem = transitionTarget.mediaItem

            val fromTrackId = currentMediaItem.mediaId
            val toTrackId = nextMediaItem.mediaId
            val currentPlaylistId = MediaItemBuilder.playlistIdOf(currentMediaItem)
            val nextPlaylistId = MediaItemBuilder.playlistIdOf(nextMediaItem)
            // A song the user queued from elsewhere carries no playlist tag; next to playlist
            // songs it still takes the playlist's default transition rather than the global one.
            val playlistId = currentPlaylistId ?: nextPlaylistId
            // A pair's own transition only plays while the queue still plays that pair as the
            // playlist has it: both songs queued from the playlist, back to back. Once the user
            // moves, inserts or removes songs around it, it falls back to the playlist default.
            val pairStillFromPlaylist = currentPlaylistId != null && currentPlaylistId == nextPlaylistId

            Timber.tag("TransitionDebug").d(
                "Resolving settings for playlistId=%s, %s -> %s (pairFromPlaylist=%s)",
                playlistId, fromTrackId, toTrackId, pairStillFromPlaylist
            )

            val isCrossfadeEnabledFlow = userPreferencesRepository.isCrossfadeEnabledFlow

            val settingsFlow = if (playlistId != null) {
                transitionRepository.resolveTransitionSettings(
                    playlistId,
                    fromTrackId.takeIf { pairStillFromPlaylist },
                    toTrackId.takeIf { pairStillFromPlaylist },
                )
            } else {
                Timber.tag("TransitionDebug").d("Missing playlistId. Using global settings.")
                transitionRepository.getGlobalSettings().map {
                    TransitionResolution(
                        settings = it,
                        source = TransitionSource.GLOBAL_DEFAULT
                    )
                }
            }

            combine(
                settingsFlow,
                isCrossfadeEnabledFlow,
                userPreferencesRepository.smartCrossfadeEnabledFlow,
            ) { resolution, isEnabled, isSmartEnabled ->
                TransitionSettingsSnapshot(
                    resolution = resolution,
                    isCrossfadeEnabled = isEnabled,
                    isSmartEnabled = isSmartEnabled,
                )
            }.distinctUntilChanged()
            .collectLatest { snapshot ->
                needsDurationReschedule = false
                val resolution = snapshot.resolution
                val isEnabled = snapshot.isCrossfadeEnabled

                val settings = resolution.settings
                Timber.tag("TransitionDebug").d(
                    "Settings resolved: Mode=%s, Duration=%dms, GlobalEnabled=%s, Source=%s",
                    settings.mode, settings.durationMs, isEnabled, resolution.source
                )

                // The global toggle is a master kill-switch, deliberately checked before the
                // resolution source: a playlist or per-track rule picks which settings win, not
                // whether crossfade runs at all.
                if (!isEnabled) {
                    Timber.tag("TransitionDebug").d(
                        "Crossfade globally disabled (source=%s). Using default gap.",
                        resolution.source
                    )
                    engine.cancelNext()
                    engine.setPauseAtEndOfMediaItems(shouldPause = false)
                    return@collectLatest
                }

                if (settings.mode == TransitionMode.NONE || settings.durationMs <= 0) {
                    Timber.tag("TransitionDebug").d("Transition disabled or zero duration.")
                    engine.cancelNext()
                    engine.setPauseAtEndOfMediaItems(shouldPause = false)
                    return@collectLatest
                }

                // Smart crossfade: tag-embedded tempo for both sides of the transition
                // (cached in-memory after the first read — never decodes audio).
                // A user-authored per-pair rule (PLAYLIST_SPECIFIC) is explicit intent and
                // is never overridden by the automatic tempo logic.
                val smartApplies = snapshot.isSmartEnabled &&
                    resolution.source != TransitionSource.PLAYLIST_SPECIFIC
                val outgoingBpm = if (smartApplies) trackBpmRepository.bpmFor(currentMediaItem) else null
                val incomingBpm = if (smartApplies) trackBpmRepository.bpmFor(nextMediaItem) else null

                var duration = player.duration
                var durationWaitAttempts = 0
                while ((duration == C.TIME_UNSET || duration <= 0) && isActive) {
                    if (++durationWaitAttempts > 10) {
                        Timber.tag("TransitionDebug").w("Timed out waiting for duration (%d). Pausing transition scheduling until duration becomes available.", duration)
                        engine.cancelNext()
                        needsDurationReschedule = true
                        return@collectLatest
                    }
                    delay(500)
                    duration = player.duration
                    Timber.tag("TransitionDebug").v("Waiting for duration... (%d)", duration)
                }

                needsDurationReschedule = false
                if (!isActive) return@collectLatest

                val minFade = 500L
                val guardWindow = 150L

                if (duration < minFade + guardWindow) {
                    Timber.tag("TransitionDebug").w("Track too short for crossfade (duration=%d).", duration)
                    engine.cancelNext()
                    engine.setPauseAtEndOfMediaItems(false)
                    return@collectLatest
                }

                val smartPlan = if (smartApplies) {
                    SmartCrossfadePlanner.plan(
                        base = settings,
                        trackDurationMs = duration,
                        outgoingBpm = outgoingBpm,
                        incomingBpm = incomingBpm,
                        minFadeMs = minFade,
                        guardWindowMs = guardWindow,
                    )
                } else {
                    null
                }

                val maxFadeDuration = (duration - guardWindow).coerceAtLeast(minFade)
                val effectiveSettings = smartPlan?.settings ?: settings
                val effectiveDuration = effectiveSettings.durationMs.toLong()
                    .coerceAtLeast(minFade)
                    .coerceAtMost(maxFadeDuration)

                val transitionPoint = smartPlan?.transitionPointMs ?: (duration - effectiveDuration)
                val preparePoint = (transitionPoint - PREPARE_NEXT_LEAD_TIME_MS).coerceAtLeast(0L)

                Timber.tag("TransitionDebug").d(
                    "Scheduled %s at %d ms (SongDur: %d). Fade duration: %d ms (smart=%s)",
                    effectiveSettings.mode, transitionPoint, duration, effectiveDuration,
                    smartPlan?.compatibility
                )

                engine.setPauseAtEndOfMediaItems(shouldPause = true)
                Timber.tag("TransitionDebug").d("Enabled pauseAtEndOfMediaItems to prevent auto-skip.")

                var transitionFired = false
                try {
                    if (transitionPoint <= player.currentPosition) {
                        val remaining = (duration - player.currentPosition).coerceAtLeast(0L)
                        if (remaining > 0L && player.currentMediaItem?.mediaId == currentMediaItem.mediaId) {
                            Timber.tag("TransitionDebug").d("Preparing next track for immediate overlap: %s", nextMediaItem.mediaId)
                            engine.prepareNext(transitionTarget)
                            val adjustedDuration = remaining.coerceAtMost(effectiveDuration)
                            Timber.tag("TransitionDebug").w("Already past transition point! Triggering immediately.")
                            transitionFired = true
                            engine.performTransition(effectiveSettings.copy(durationMs = adjustedDuration.toInt()))
                        } else {
                            Timber.tag("TransitionDebug").w("Too close to end (%d ms left). Skipping to avoid glitch.", remaining)
                            engine.cancelNext()
                        }
                        return@collectLatest
                    }

                    // Wait until shortly before the transition point before spinning up the auxiliary
                    // player so audio offload can stay asleep during the track body.
                    var nextPrepared = false
                    if (player.currentPosition >= preparePoint) {
                        Timber.tag("TransitionDebug").d("Preparing next track for overlap: %s", nextMediaItem.mediaId)
                        engine.prepareNext(transitionTarget)
                        nextPrepared = true
                    }

                    while (isActive) {
                        if (!player.isPlaying) {
                            // onIsPlayingChanged(true) will reschedule once playback resumes.
                            return@collectLatest
                        }
                        if (player.currentMediaItem?.mediaId != currentMediaItem.mediaId) {
                            return@collectLatest
                        }
                        val currentPos = player.currentPosition
                        if (currentPos >= transitionPoint) break

                        val speed = player.playbackParameters.speed.coerceAtLeast(0.1f)
                        if (!nextPrepared) {
                            val untilPrepare = preparePoint - currentPos
                            if (untilPrepare <= 0L) {
                                Timber.tag("TransitionDebug").d("Preparing next track for overlap: %s", nextMediaItem.mediaId)
                                engine.prepareNext(transitionTarget)
                                nextPrepared = true
                                continue
                            }
                            val wallDelayMs = (untilPrepare / speed).toLong().coerceAtLeast(50L)
                            delay(wallDelayMs)
                            continue
                        }

                        val mediaRemaining = transitionPoint - currentPos
                        val wallRemaining = (mediaRemaining / speed).toLong()
                        val sleepMs = if (wallRemaining > FINAL_WAKE_MARGIN_MS) {
                            wallRemaining - FINAL_WAKE_MARGIN_MS
                        } else {
                            wallRemaining.coerceAtLeast(16L)
                        }
                        delay(sleepMs)
                    }

                    if (isActive &&
                        player.isPlaying &&
                        player.currentMediaItem?.mediaId == currentMediaItem.mediaId
                    ) {
                        if (!nextPrepared) {
                            Timber.tag("TransitionDebug").d("Preparing next track for overlap: %s", nextMediaItem.mediaId)
                            engine.prepareNext(transitionTarget)
                        }
                        val remaining = (duration - player.currentPosition).coerceAtLeast(0L)
                        if (remaining > 0L) {
                            val adjustedDuration = remaining.coerceAtMost(effectiveDuration)
                            Timber.tag("TransitionDebug").d("FIRING TRANSITION NOW!")
                            transitionFired = true
                            engine.performTransition(effectiveSettings.copy(durationMs = adjustedDuration.toInt()))
                        } else {
                            Timber.tag("TransitionDebug").w("Too close to end (%d ms left). Skipping to avoid glitch.", remaining)
                            engine.cancelNext()
                        }
                    }
                } finally {
                    // Always release pauseAtEndOfMediaItems unless a transition actually took
                    // ownership of the outgoing player. Without this, cancelling on pause,
                    // buffering, or settings change left ExoPlayer stuck paused at track end.
                    if (!transitionFired && !engine.isTransitionRunning() && generation == scheduleGeneration) {
                        engine.setPauseAtEndOfMediaItems(shouldPause = false)
                    }
                }
            }
        }
    }

    /**
     * Cleans up resources and listeners.
     */
    fun release() {
        Timber.tag("TransitionDebug").d("Releasing controller.")
        transitionSchedulerJob?.cancel()
        engine.removePlayerSwapListener(swapListener)
        transitionListener?.let { currentObservedPlayer?.removeListener(it) }
        transitionListener = null
        currentObservedPlayer = null
        scheduledPlayer = null
        scope.cancel()
    }

    private companion object {
        const val PREPARE_NEXT_LEAD_TIME_MS = 12_000L
        const val FINAL_WAKE_MARGIN_MS = 150L
    }
}
