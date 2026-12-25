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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
 * Whether a crossfade can still be prepared before the song ends: scheduling waits a moment and
 * the next song then has to load. An unknown duration leaves the time.
 */
internal fun hasTimeToScheduleTransition(durationMs: Long, positionMs: Long, speed: Float): Boolean {
    if (durationMs == C.TIME_UNSET || durationMs <= 0L) return true
    return (durationMs - positionMs) / speed.coerceAtLeast(MIN_SPEED) >= MIN_SCHEDULE_TIME_MS
}

/** How long a song of [durationMs] plays at [speed], or null while its length is unknown. */
internal fun playTimeMs(durationMs: Long, speed: Float): Long? =
    if (durationMs == C.TIME_UNSET || durationMs <= 0L) {
        null
    } else {
        (durationMs / speed.coerceAtLeast(MIN_SPEED)).toLong()
    }

/**
 * Longest crossfade between two songs with these play times ([playTimeMs]): it may cover a third
 * of the shorter one, so that a short song is still heard on its own.
 */
internal fun maxCrossfadeMs(playTimeMs: Long?, nextPlayTimeMs: Long?): Long {
    val shorterMs = listOfNotNull(playTimeMs, nextPlayTimeMs).minOrNull() ?: return Long.MAX_VALUE
    return shorterMs / 3
}

private const val MIN_SCHEDULE_TIME_MS = 2_000L
private const val MIN_SPEED = 0.1f

/**
 * Orchestrates song transitions by observing the player state and
 * commanding the DualPlayerEngine.
 *
 * A crossfade is scheduled only while the master plays: it starts playback itself, so a paused
 * song has none, and playing again schedules it. Everything that changes when or into what the
 * song ends (a seek, the speed, the queue, repeat, shuffle) schedules it anew. Once the engine
 * runs the crossfade the controller stays out of it until the incoming player is the master.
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

    /** The song's length was unknown when its crossfade was scheduled; the timeline reports it later. */
    private var awaitingDuration = false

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

            transitionSchedulerJob?.cancel()
            // Posted, because the engine is still in the middle of the swap.
            transitionSchedulerJob = scope.launch { scheduleTransitionForCurrentItem() }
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
                mediaItem?.let { scheduleTransitionFor(it) }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // A crossfade that waits for the next song survives a rebuffer of this one.
                if (!engine.isTransitionRunning()) scheduleTransitionForCurrentItem()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if ((reason == Player.DISCONTINUITY_REASON_SEEK ||
                        reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) &&
                    !engine.isTransitionRunning()
                ) {
                    scheduleTransitionForCurrentItem()
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (!engine.isTransitionRunning()) scheduleTransitionForCurrentItem()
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
                    engine.cancelNext(keepPauseAtEnd = sameSong)
                    currentItem?.let { scheduleTransitionFor(it, keepPauseAtEnd = sameSong) }
                } else if (awaitingDuration && !engine.isTransitionRunning()) {
                    scheduleTransitionForCurrentItem()
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) = onPlayOrderChanged()

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = onPlayOrderChanged()

            /** Another song may follow now, so what was prepared for the end of this one is void. */
            private fun onPlayOrderChanged() {
                transitionSchedulerJob?.cancel()
                engine.cancelNext()
                scheduleTransitionForCurrentItem()
            }
        }

        currentObservedPlayer = engine.masterPlayer
        currentObservedPlayer?.addListener(transitionListener!!)
        engine.addPlayerSwapListener(swapListener)

        // A sleep timer that stops at the end of the track, or an A-B loop, must not crossfade
        // into the next one; once it clears, the current track gets its transition back. A
        // crossfade that already presents the next song is left alone: the swap reschedules for
        // the incoming track.
        scope.launch {
            engine.crossfadeSuppressionChanges
                .drop(1)
                .collect { if (!engine.isIncomingPresented) scheduleTransitionForCurrentItem() }
        }
    }

    private fun scheduleTransitionForCurrentItem() {
        engine.masterPlayer.currentMediaItem?.let { scheduleTransitionFor(it) }
    }

    /** The current song ends without a crossfade, so the master loads the next one itself. */
    private fun endWithoutTransition() {
        engine.nextSongFadesIn = false
        engine.cancelNext()
    }

    /** [keepPauseAtEnd]: see [DualPlayerEngine.cancelNext]. */
    private fun scheduleTransitionFor(currentMediaItem: MediaItem, keepPauseAtEnd: Boolean = false) {
        val player = engine.masterPlayer
        transitionSchedulerJob?.cancel()
        awaitingDuration = false
        scheduledPlayer = player
        scheduledMediaId = currentMediaItem.mediaId
        scheduleGeneration += 1
        val generation = scheduleGeneration

        if (engine.isCrossfadeSuppressed()) {
            Timber.tag("TransitionDebug").d("Sleep timer or A-B loop holds the track. No transition.")
            endWithoutTransition()
            return
        }
        if (!hasTimeToScheduleTransition(player.duration, player.currentPosition, player.playbackParameters.speed)) {
            Timber.tag("TransitionDebug").d("Too close to the end of the song. No transition.")
            endWithoutTransition()
            return
        }
        if (!player.isPlaying) {
            // Also ends the hold of a song that reached its end before the crossfade could
            // start; the cancelled job may not have got far enough to release it.
            engine.setPauseAtEndOfMediaItems(shouldPause = false)
            return
        }
        if (!keepPauseAtEnd) engine.setPauseAtEndOfMediaItems(shouldPause = false)

        transitionSchedulerJob = scope.launch {
            delay(SCHEDULE_DELAY_MS)

            val transitionTarget = engine.getNextTransitionTarget(currentMediaItem, player.repeatMode)
            if (transitionTarget == null) {
                Timber.tag("TransitionDebug").d(
                    "No next track (currentIndex=%d, count=%d, repeatMode=%d). No transition.",
                    player.currentMediaItemIndex,
                    player.mediaItemCount,
                    player.repeatMode,
                )
                endWithoutTransition()
                return@launch
            }

            transitionSettings(currentMediaItem, transitionTarget.mediaItem).collectLatest { snapshot ->
                crossfadeWhenDue(player, currentMediaItem, transitionTarget, snapshot, generation)
            }
        }
    }

    /** The settings for this pair of songs, emitted again whenever the user changes them. */
    private fun transitionSettings(
        currentMediaItem: MediaItem,
        nextMediaItem: MediaItem,
    ): Flow<TransitionSettingsSnapshot> {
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

        val settingsFlow = if (playlistId != null) {
            transitionRepository.resolveTransitionSettings(
                playlistId,
                fromTrackId.takeIf { pairStillFromPlaylist },
                toTrackId.takeIf { pairStillFromPlaylist },
            )
        } else {
            transitionRepository.getGlobalSettings().map {
                TransitionResolution(
                    settings = it,
                    source = TransitionSource.GLOBAL_DEFAULT
                )
            }
        }

        return combine(
            settingsFlow,
            userPreferencesRepository.isCrossfadeEnabledFlow,
            userPreferencesRepository.smartCrossfadeEnabledFlow,
        ) { resolution, isEnabled, isSmartEnabled ->
            TransitionSettingsSnapshot(
                resolution = resolution,
                isCrossfadeEnabled = isEnabled,
                isSmartEnabled = isSmartEnabled,
            )
        }.distinctUntilChanged()
    }

    /**
     * Waits for the point where the crossfade out of [currentMediaItem] is due and hands it to
     * the engine. Runs only while the song plays: a pause or a rebuffer cancels it.
     */
    private suspend fun crossfadeWhenDue(
        player: Player,
        currentMediaItem: MediaItem,
        target: DualPlayerEngine.TransitionTarget,
        snapshot: TransitionSettingsSnapshot,
        generation: Long,
    ) {
        awaitingDuration = false
        val resolution = snapshot.resolution
        val settings = resolution.settings
        Timber.tag("TransitionDebug").d(
            "Settings resolved: Mode=%s, Duration=%dms, GlobalEnabled=%s, Source=%s",
            settings.mode, settings.durationMs, snapshot.isCrossfadeEnabled, resolution.source
        )

        // The global toggle is a master kill-switch, deliberately checked before the
        // resolution source: a playlist or per-track rule picks which settings win, not
        // whether crossfade runs at all.
        if (!snapshot.isCrossfadeEnabled || settings.mode == TransitionMode.NONE || settings.durationMs <= 0) {
            endWithoutTransition()
            return
        }

        val songDurationMs = player.duration
        if (songDurationMs == C.TIME_UNSET || songDurationMs <= 0L) {
            Timber.tag("TransitionDebug").d("Song length unknown. No transition until it is reported.")
            awaitingDuration = true
            endWithoutTransition()
            return
        }

        val speed = player.playbackParameters.speed.coerceAtLeast(MIN_SPEED)
        val nextSpeed = engine.songSpeed(target.mediaItem.mediaId)
        val nextDurationMs = target.mediaItem.mediaMetadata.extras
            ?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION, 0L)
            ?: 0L
        val maxFadeMs = maxCrossfadeMs(playTimeMs(songDurationMs, speed), playTimeMs(nextDurationMs, nextSpeed))
        val remainingMs = ((songDurationMs - player.currentPosition) / speed).toLong()
        if (maxFadeMs < MIN_FADE_MS || remainingMs < MIN_FADE_MS) {
            Timber.tag("TransitionDebug").d(
                "No time for a crossfade (song=%d ms, next=%d ms, left=%d ms).",
                songDurationMs, nextDurationMs, remainingMs
            )
            endWithoutTransition()
            return
        }

        // Smart crossfade: tag-embedded tempo for both sides of the transition
        // (cached in-memory after the first read — never decodes audio).
        // A user-authored per-pair rule (PLAYLIST_SPECIFIC) is explicit intent and
        // is never overridden by the automatic tempo logic.
        val smartPlan = if (snapshot.isSmartEnabled && resolution.source != TransitionSource.PLAYLIST_SPECIFIC) {
            SmartCrossfadePlanner.plan(
                base = settings,
                // The fade runs in wall-clock time, so the bars that count are the ones heard.
                outgoingBpm = trackBpmRepository.bpmFor(currentMediaItem)?.times(speed),
                incomingBpm = trackBpmRepository.bpmFor(target.mediaItem)?.times(nextSpeed),
                minFadeMs = MIN_FADE_MS,
                maxFadeMs = maxFadeMs,
            )
        } else {
            null
        }
        val fadeSettings = smartPlan?.settings
            ?: settings.copy(durationMs = settings.durationMs.toLong().coerceIn(MIN_FADE_MS, maxFadeMs).toInt())

        val transitionPointMs = songDurationMs - (fadeSettings.durationMs * speed).toLong()
        val preparePointMs = transitionPointMs - (PREPARE_NEXT_LEAD_TIME_MS * speed).toLong()
        Timber.tag("TransitionDebug").d(
            "Scheduled %s at %d ms (SongDur: %d). Fade duration: %d ms (smart=%s)",
            fadeSettings.mode, transitionPointMs, songDurationMs, fadeSettings.durationMs,
            smartPlan?.compatibility
        )

        engine.nextSongFadesIn = true
        // Keeps ExoPlayer from moving on to the next song ahead of the fade.
        engine.setPauseAtEndOfMediaItems(shouldPause = true)
        var fired = false
        try {
            // Wait until shortly before the transition point before spinning up the auxiliary
            // player so audio offload can stay asleep during the track body.
            awaitPosition(player, preparePointMs, speed)
            engine.prepareNext(target)
            awaitPosition(player, transitionPointMs, speed)
            // The play/pause ramp owns the volume, and a song fading into a pause must not start
            // another one: once that pause is reached this job is cancelled.
            engine.sessionFade.first { it == null }

            fired = true
            engine.performTransition(fadeSettings)
            // Settings changed from here on apply to the next song.
            transitionSchedulerJob?.cancel()
        } finally {
            // The engine owns the pause from the moment the crossfade starts.
            if (!fired && generation == scheduleGeneration) {
                engine.setPauseAtEndOfMediaItems(shouldPause = false)
            }
        }
    }

    /** Returns once [player], which plays at [speed], has reached [positionMs]. */
    private suspend fun awaitPosition(player: Player, positionMs: Long, speed: Float) {
        while (true) {
            val remainingMs = ((positionMs - player.currentPosition) / speed).toLong()
            if (remainingMs <= 0L) return
            delay(
                if (remainingMs > FINAL_WAKE_MARGIN_MS) {
                    remainingMs - FINAL_WAKE_MARGIN_MS
                } else {
                    remainingMs.coerceAtLeast(MIN_WAKE_INTERVAL_MS)
                }
            )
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
        /** Lets a burst of skips or queue edits pass before anything is looked up. */
        const val SCHEDULE_DELAY_MS = 1_500L
        const val MIN_FADE_MS = 500L
        const val PREPARE_NEXT_LEAD_TIME_MS = 12_000L
        const val FINAL_WAKE_MARGIN_MS = 150L
        const val MIN_WAKE_INTERVAL_MS = 16L
    }
}
