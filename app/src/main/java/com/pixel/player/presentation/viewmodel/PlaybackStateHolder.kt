package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.media3.session.MediaController
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Util
import com.pixel.player.data.chapters.ChapterController
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.R
import com.pixel.player.data.preferences.PreviousButtonBehavior
import com.pixel.player.data.preferences.ShuffleMode
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.preferences.restartsAtPosition
import com.pixel.player.data.preferences.shouldRestartCurrentTrack
import com.pixel.player.data.radio.RadioStationMedia
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.StorageFilter
import timber.log.Timber
import com.pixel.player.utils.QueueUtils
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.QueueEntries
import com.pixel.player.utils.ShuffleQueuePlayerOps
import com.pixel.player.utils.queuedByHandNext
import com.pixel.player.utils.withNextBehind
import com.pixel.player.utils.readQueue
import kotlin.math.abs

@Singleton
class PlaybackStateHolder @Inject constructor(
    private val dualPlayerEngine: DualPlayerEngine,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val queueStateHolder: QueueStateHolder,
    private val chapterController: ChapterController,
    @param:ApplicationContext private val appContext: Context
) {
    companion object {
        private const val TAG = "PlaybackStateHolder"
        private const val DURATION_MISMATCH_TOLERANCE_MS = 1500L
        private const val PAUSED_OVERRIDE_MAX_AGE_MS = 4_000L
        private const val SLIDER_TICK_MS = 250L
        private const val MINIPLAYER_TICK_MS = 1000L
        private const val BACKGROUND_TICK_MS = 1000L
        private const val SHUFFLE_TOGGLE_COOLDOWN_MS = 400L
        private const val CONTROLLER_SYNC_TIMEOUT_MS = 2_000L
    }

    @Volatile
    private var scope: CoroutineScope? = null
    private val owners = OwnerStack<CoroutineScope> { it }

    /** Mirrors the "Auto-play on skip" preference; the default matches the repository's. */
    @Volatile
    private var autoplayOnSkip: Boolean = true

    /** Mirrors the "Circular queue playback" preference. */
    @Volatile
    private var circularQueuePlayback: Boolean = false

    /** Mirrors the "Previous button" preference. */
    @Volatile
    private var previousButtonBehavior: PreviousButtonBehavior = PreviousButtonBehavior.DEFAULT

    var mediaController: MediaController? = null
        private set
    private val mediaControllerStack = mutableListOf<MediaController>()

    private val _stablePlayerState = MutableStateFlow(StablePlayerState())
    val stablePlayerState: StateFlow<StablePlayerState> = _stablePlayerState.asStateFlow()
    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val isPlayerSliderVisible = MutableStateFlow(false)
    fun setPlayerSliderVisible(visible: Boolean) {
        isPlayerSliderVisible.value = visible
    }

    private var isSeeking = false
    private var activePositionOccurrenceMediaId: String? = null
    private var activePositionOccurrenceToken: Long = 0L
    private var nextPositionOccurrenceToken: Long = 1L
    private var pausedPositionOverrideMediaId: String? = null
    private var pausedPositionOverrideToken: Long? = null
    private var pausedPositionOverrideMs: Long? = null
    private var pausedPositionOverrideSetAtMs: Long = 0L
    private var coldStartSnapshotMediaId: String? = null
    private var coldStartSnapshotToken: Long? = null
    private var coldStartSnapshotPositionMs: Long? = null
    private var pendingIdleSeekMediaId: String? = null
    private var pendingIdleSeekPositionMs: Long? = null
    private var shuffleToggleJob: Job? = null
    private var lastShuffleToggleFinishedAtMs: Long = 0L
    private val powerManager: PowerManager by lazy(LazyThreadSafetyMode.NONE) {
        appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    }

    private fun clearColdStartSnapshot() {
        coldStartSnapshotMediaId = null
        coldStartSnapshotToken = null
        coldStartSnapshotPositionMs = null
    }

    private fun clearPendingIdleSeek() {
        pendingIdleSeekMediaId = null
        pendingIdleSeekPositionMs = null
    }

    /**
     * Binds a restored snapshot to the active playback occurrence when possible.
     *
     * If the first occurrence was already activated before the snapshot finished loading, we
     * attach the snapshot to that token so resume still works. If playback has already advanced
     * past the first occurrence, the snapshot is stale and must be discarded.
     */
    private fun rememberColdStartSnapshot(mediaId: String, positionMs: Long): Boolean {
        coldStartSnapshotMediaId = mediaId
        coldStartSnapshotToken = null
        coldStartSnapshotPositionMs = positionMs

        if (nextPositionOccurrenceToken == 1L) {
            return true
        }

        if (
            activePositionOccurrenceToken == 1L &&
            nextPositionOccurrenceToken == 2L &&
            activePositionOccurrenceMediaId == mediaId
        ) {
            coldStartSnapshotToken = activePositionOccurrenceToken
            return true
        }

        clearColdStartSnapshot()
        return false
    }

    fun initialize(
        coroutineScope: CoroutineScope
    ) {
        owners.push(coroutineScope)
        this.scope = coroutineScope
        scope?.launch {
            userPreferencesRepository.autoplayOnSkipFlow.collect { enabled ->
                autoplayOnSkip = enabled
            }
        }
        scope?.launch {
            userPreferencesRepository.circularQueuePlaybackFlow.collect { enabled ->
                circularQueuePlayback = enabled
            }
        }
        scope?.launch {
            userPreferencesRepository.previousButtonBehaviorFlow.collect { behavior ->
                previousButtonBehavior = behavior
            }
        }
        scope?.launch {
            val snapshot = runCatching {
                userPreferencesRepository.getPlaybackQueueSnapshotOnce()
            }.getOrNull() ?: return@launch

            val snapshotMediaId = snapshot.currentMediaId
                ?: snapshot.items.getOrNull(snapshot.currentIndex)?.mediaId
                ?: return@launch
            val snapshotPositionMs = snapshot.currentPositionMs.coerceAtLeast(0L)
            if (snapshotPositionMs <= 0L) return@launch
            if (!rememberColdStartSnapshot(snapshotMediaId, snapshotPositionMs)) {
                return@launch
            }

            val controller = mediaController
            if (
                controller != null &&
                !controller.isPlaying &&
                controller.currentMediaItem?.mediaId == snapshotMediaId &&
                _currentPosition.value == 0L
            ) {
                _currentPosition.value = snapshotPositionMs
            }
        }
    }

    fun setMediaController(controller: MediaController?) {
        if (controller == null) {
            mediaControllerStack.clear()
            mediaController = null
            return
        }

        mediaControllerStack.removeAll { it === controller }
        mediaControllerStack.add(controller)
        mediaController = controller
    }

    fun clearMediaController(controller: MediaController?) {
        if (controller == null) return

        mediaControllerStack.removeAll { it === controller }
        if (mediaController === controller) {
            mediaController = mediaControllerStack.lastOrNull()
        }
    }

    private fun activeLocalPlayer(): Player {
        val controller = mediaController
        return if (controller?.isConnected == true) {
            controller
        } else {
            dualPlayerEngine.masterPlayer
        }
    }
    
    fun updateStablePlayerState(update: (StablePlayerState) -> StablePlayerState) {
        _stablePlayerState.update { current ->
            val updated = update(current)
            if (updated.currentMediaItemIndex == -1) {
                mediaController?.let { controller ->
                    updated.copy(currentMediaItemIndex = controller.currentMediaItemIndex)
                } ?: updated
            } else {
                updated
            }
        }
    }

    fun setCurrentPosition(positionMs: Long) {
        _currentPosition.value = positionMs.coerceAtLeast(0L)
    }

    fun syncCurrentPositionFromPlayer(mediaId: String?, reportedPositionMs: Long) {
        _currentPosition.value = resolveUiPosition(mediaId, reportedPositionMs)
    }

    fun ensureCurrentPlaybackOccurrence(mediaId: String?) {
        activatePlaybackOccurrence(mediaId, forceNewOccurrence = false)
    }

    fun onPlaybackOccurrenceTransition(mediaId: String?) {
        activatePlaybackOccurrence(mediaId, forceNewOccurrence = true)
    }

    fun rememberPausedPositionOverride(mediaId: String?, positionMs: Long) {
        val safeMediaId = mediaId?.takeIf { it.isNotBlank() } ?: return
        val activeToken = activatePlaybackOccurrence(safeMediaId, forceNewOccurrence = false) ?: return
        val safePosition = positionMs.coerceAtLeast(0L)
        pausedPositionOverrideMediaId = safeMediaId
        pausedPositionOverrideToken = activeToken
        pausedPositionOverrideMs = safePosition
        pausedPositionOverrideSetAtMs = SystemClock.elapsedRealtime()
        _currentPosition.value = safePosition
    }

    fun clearCurrentPositionHints(mediaId: String? = null) {
        if (mediaId == null || pausedPositionOverrideMediaId == mediaId) {
            pausedPositionOverrideMediaId = null
            pausedPositionOverrideToken = null
            pausedPositionOverrideMs = null
            pausedPositionOverrideSetAtMs = 0L
        }
        if (mediaId == null || coldStartSnapshotMediaId == mediaId) {
            clearColdStartSnapshot()
        }
        if (mediaId == null || pendingIdleSeekMediaId == mediaId) {
            clearPendingIdleSeek()
        }
    }

    private fun resolveUiPosition(mediaId: String?, reportedPositionMs: Long): Long {
        val safeReportedPosition = reportedPositionMs.coerceAtLeast(0L)
        val safeMediaId = mediaId?.takeIf { it.isNotBlank() }
        if (safeMediaId == null) {
            return safeReportedPosition
        }

        val activeToken = activatePlaybackOccurrence(safeMediaId, forceNewOccurrence = false)
            ?: return safeReportedPosition

        val pausedOverride = pausedPositionOverrideMs
            ?.takeIf {
                pausedPositionOverrideMediaId == safeMediaId &&
                    pausedPositionOverrideToken == activeToken
            }
        val coldStartSeed = coldStartSnapshotPositionMs
            ?.takeIf {
                coldStartSnapshotMediaId == safeMediaId &&
                    coldStartSnapshotToken == activeToken
            }
        val preferredPosition = pausedOverride ?: coldStartSeed

        if (preferredPosition == null) {
            return safeReportedPosition
        }

        if (safeReportedPosition <= 0L) {
            return preferredPosition
        }

        val drift = abs(safeReportedPosition - preferredPosition)
        val pausedOverrideOwnsThisToken =
            pausedPositionOverrideMediaId == safeMediaId &&
                pausedPositionOverrideToken == activeToken
        val pausedOverrideActive = pausedOverride != null
        val overrideIsStale = pausedOverrideActive &&
            pausedPositionOverrideSetAtMs > 0L &&
            SystemClock.elapsedRealtime() - pausedPositionOverrideSetAtMs > PAUSED_OVERRIDE_MAX_AGE_MS
        val coldStartPassed = !pausedOverrideActive && safeReportedPosition >= preferredPosition
        if (drift <= DURATION_MISMATCH_TOLERANCE_MS || overrideIsStale || coldStartPassed) {
            if (pausedOverrideOwnsThisToken) {
                pausedPositionOverrideMediaId = null
                pausedPositionOverrideToken = null
                pausedPositionOverrideMs = null
                pausedPositionOverrideSetAtMs = 0L
            }
            if (coldStartSnapshotMediaId == safeMediaId && coldStartSnapshotToken == activeToken) {
                clearColdStartSnapshot()
            }
            return safeReportedPosition
        }

        return preferredPosition
    }

    private fun activatePlaybackOccurrence(
        mediaId: String?,
        forceNewOccurrence: Boolean
    ): Long? {
        val safeMediaId = mediaId?.takeIf { it.isNotBlank() } ?: run {
            activePositionOccurrenceMediaId = null
            activePositionOccurrenceToken = 0L
            if (forceNewOccurrence) {
                pausedPositionOverrideMediaId = null
                pausedPositionOverrideToken = null
                pausedPositionOverrideMs = null
                pausedPositionOverrideSetAtMs = 0L
            }
            return null
        }

        val shouldAdvance =
            forceNewOccurrence ||
                activePositionOccurrenceToken == 0L ||
                activePositionOccurrenceMediaId != safeMediaId

        if (!shouldAdvance) {
            return activePositionOccurrenceToken
        }

        activePositionOccurrenceMediaId = safeMediaId
        activePositionOccurrenceToken = nextPositionOccurrenceToken++

        pausedPositionOverrideMediaId = null
        pausedPositionOverrideToken = null
        pausedPositionOverrideMs = null
        pausedPositionOverrideSetAtMs = 0L
        clearPendingIdleSeek()

        if (coldStartSnapshotToken != null) {
            clearColdStartSnapshot()
        } else if (coldStartSnapshotMediaId == safeMediaId && coldStartSnapshotPositionMs != null) {
            coldStartSnapshotToken = activePositionOccurrenceToken
        } else if (coldStartSnapshotMediaId != null) {
            clearColdStartSnapshot()
        }

        return activePositionOccurrenceToken
    }
    
    fun applyPendingIdleSeekBeforePrepare(player: Player) {
        val targetPosition = pendingIdleSeekPositionMs ?: return
        val currentMediaId = player.currentMediaItem?.mediaId
        if (pendingIdleSeekMediaId != null && currentMediaId != null && pendingIdleSeekMediaId != currentMediaId) {
            clearPendingIdleSeek()
            return
        }
        if (player.mediaItemCount > 0) {
            val targetIndex = player.currentMediaItemIndex
                .takeIf { it in 0 until player.mediaItemCount }
                ?: 0
            dualPlayerEngine.notifyExternalSeekInitiated()
            player.seekTo(targetIndex, targetPosition)
        }
    }

    fun consumePendingIdleSeekIfNeeded(player: Player): Boolean {
        val targetPosition = pendingIdleSeekPositionMs ?: return false
        val currentMediaId = player.currentMediaItem?.mediaId
        if (pendingIdleSeekMediaId != null && currentMediaId != null && pendingIdleSeekMediaId != currentMediaId) {
            clearPendingIdleSeek()
            return false
        }
        clearPendingIdleSeek()
        val reportedPosition = player.currentPosition.coerceAtLeast(0L)
        if (abs(reportedPosition - targetPosition) > DURATION_MISMATCH_TOLERANCE_MS) {
            dualPlayerEngine.notifyExternalSeekInitiated()
            player.seekTo(targetPosition)
            rememberPausedPositionOverride(currentMediaId, targetPosition)
            return true
        }
        return false
    }

    fun playPause() {
        val controller = activeLocalPlayer()
        if (!Util.shouldShowPlayButton(controller)) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_IDLE && controller.mediaItemCount > 0) {
                applyPendingIdleSeekBeforePrepare(controller)
                controller.prepare()
            }
            controller.play()
        }
    }

    fun seekTo(position: Long) {
        val targetPosition = position.coerceAtLeast(0L)
        val player = activeLocalPlayer()
        val currentMediaId = player.currentMediaItem?.mediaId
        // Explicit user seek supersedes any restored cold-start position hint.
        clearColdStartSnapshot()
        rememberPausedPositionOverride(currentMediaId, targetPosition)
        dualPlayerEngine.notifyExternalSeekInitiated()
        if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
            pendingIdleSeekMediaId = currentMediaId
            pendingIdleSeekPositionMs = targetPosition
            val targetIndex = player.currentMediaItemIndex
                .takeIf { it in 0 until player.mediaItemCount }
                ?: 0
            player.seekTo(targetIndex, targetPosition)
        } else {
            clearPendingIdleSeek()
            player.seekTo(targetPosition)
        }
    }

    /** The "Previous button" preference as last read, for event-time decisions in the UI. */
    fun currentPreviousButtonBehavior(): PreviousButtonBehavior = previousButtonBehavior

    /** Where [nextSong] goes inside the song [songId], or null when it leaves the song. */
    fun nextChapterStartMs(songId: String?, positionMs: Long): Long? =
        chapterController.chaptersOf(songId)?.nextStartMs(positionMs)

    /** Where [previousSong] goes because of the chapters of [songId], or null when it treats the song as a whole. */
    fun previousChapterStartMs(songId: String?, positionMs: Long): Long? =
        chapterController.chaptersOf(songId)?.previousStartMs(positionMs, previousButtonBehavior::restartsAtPosition)

    /** To the previous chapter of the song, if it has one, else to the previous song. */
    fun previousSong() {
        val controller = activeLocalPlayer()
        val behavior = previousButtonBehavior
        val positionMs = controller.currentPosition
        val songId = controller.currentMediaItem?.mediaId
        val chapterStartMs = previousChapterStartMs(songId, positionMs)
        if (chapterStartMs != null) {
            val restartsChapter =
                chapterController.chaptersOf(songId)?.chapterAt(positionMs)?.startMs == chapterStartMs
            val wasPaused = !controller.playWhenReady
            seekTo(chapterStartMs)
            // As for whole songs, starting the same one over is no skip.
            if (!restartsChapter) resumeAfterSkip(controller, wasPaused)
            return
        }
        val hasPrevious = controller.hasPreviousMediaItem()
        if (behavior.shouldRestartCurrentTrack(positionMs, hasPrevious)) {
            Timber.tag(TAG).d("Previous restarts the track (behavior=%s, position=%d ms)", behavior, positionMs)
            // Route the restart through seekTo() so the position override, the engine seek hint and
            // the UI position are updated together; a bare controller.seekTo(0) left a stale
            // override behind and the displayed position could lag the restart.
            seekTo(0L)
        } else {
            // Not seekToPrevious(): Media3 restarts the track past its own 3 s
            // maxSeekToPreviousPosition, which made this 10 s rule behave like 3 s.
            val wasPaused = !controller.playWhenReady
            controller.seekToPreviousMediaItem()
            resumeAfterSkip(controller, wasPaused)
        }
    }

    /** Always moves to the previous queue item, never restarting the current track. */
    fun forcePreviousSong() {
        val player = activeLocalPlayer()
        val wasPaused = !player.playWhenReady
        val hadPrevious = player.hasPreviousMediaItem()
        player.seekToPreviousMediaItem()
        if (hadPrevious) resumeAfterSkip(player, wasPaused)
    }

    /** To the next chapter of the song, if it has any left, else to the next song. */
    fun nextSong() {
        val player = activeLocalPlayer()
        // Not seekToNext(): the controller would show the next song until the session answers.
        val chapterStartMs = nextChapterStartMs(player.currentMediaItem?.mediaId, player.currentPosition)
        if (chapterStartMs == null) {
            forceNextSong()
            return
        }
        val wasPaused = !player.playWhenReady
        seekTo(chapterStartMs)
        resumeAfterSkip(player, wasPaused)
    }

    /** Always moves to the next queue item, whatever chapters are left in the current one. */
    fun forceNextSong() {
        val player = activeLocalPlayer()
        val wasPaused = !player.playWhenReady
        // On the last item with repeat off the seek is a no-op; resuming there would only
        // unpause the song the user tried to leave.
        val hadNext = player.hasNextMediaItem()
        if (!hadNext && circularQueuePlayback && player.mediaItemCount > 0) {
            // Circular queue: Next on the last song goes back to the first, as repeat all does.
            player.seekTo(player.currentTimeline.getFirstWindowIndex(player.shuffleModeEnabled), 0L)
            resumeAfterSkip(player, wasPaused)
            return
        }
        if (chapterController.chaptersOf(player.currentMediaItem?.mediaId) == null) {
            player.seekToNext()
        } else {
            // The session takes seekToNext() for the next chapter.
            player.seekToNextMediaItem()
        }
        if (hadNext) resumeAfterSkip(player, wasPaused)
    }

    /** Starts playback after a skip from a paused player when "Auto-play on skip" is on. */
    private fun resumeAfterSkip(player: Player, wasPaused: Boolean) {
        if (!wasPaused || !autoplayOnSkip) return
        if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
            player.prepare()
        }
        player.play()
    }

    fun cycleRepeatMode() {
        val currentMode = _stablePlayerState.value.repeatMode
        val newMode = when (currentMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_OFF
        }
        mediaController?.repeatMode = newMode
        scope?.launch { userPreferencesRepository.setRepeatMode(newMode) }
        _stablePlayerState.update { it.copy(repeatMode = newMode) }
    }

    fun setRepeatMode(mode: Int) {
        mediaController?.repeatMode = mode
        scope?.launch { userPreferencesRepository.setRepeatMode(mode) }
        _stablePlayerState.update { it.copy(repeatMode = mode) }
    }

    private var progressJob: kotlinx.coroutines.Job? = null
    /** The scope [progressJob] runs in, or null while progress updates are stopped. */
    private var progressScope: CoroutineScope? = null

    /**
     * Reconciles duration reported by the player with the duration in the metadata of [song].
     *
     * Why:
     * - During some transitions (notably crossfade player swaps), the reported duration can lag
     *   behind the currently visible track for a short period.
     * - Relying only on one source can make progress run too slow/fast.
     *
     * A live station has none: for an HLS stream the player reports the length of the playlist's
     * sliding window.
     */
    fun resolveDurationForPlaybackState(
        song: Song?,
        reportedDurationMs: Long,
        currentPositionMs: Long
    ): Long {
        if (RadioStationMedia.isStation(song?.id)) return 0L
        val reported = when {
            reportedDurationMs == C.TIME_UNSET -> 0L
            reportedDurationMs < 0L -> 0L
            else -> reportedDurationMs
        }
        val hint = (song?.duration ?: 0L).coerceAtLeast(0L)
        val position = currentPositionMs.coerceAtLeast(0L)

        if (reported <= 0L) return hint
        if (hint <= 0L) return reported

        val diff = abs(reported - hint)
        if (diff <= DURATION_MISMATCH_TOLERANCE_MS) return reported

        if (position > hint + DURATION_MISMATCH_TOLERANCE_MS && reported >= position) {
            return reported
        }

        val resolved = minOf(reported, hint)
        if (diff > 10_000L) {
            Timber.tag(TAG).w(
                "Duration mismatch resolved (reported=%dms, hint=%dms, pos=%dms, resolved=%dms)",
                reported, hint, position, resolved
            )
        }
        return resolved
    }

    fun startProgressUpdates() {
        stopProgressUpdates()
        progressScope = scope
        progressJob = scope?.launch {
            combine(_currentPosition.subscriptionCount, isPlayerSliderVisible) { count, _ ->
                // Restarting when the slider appears shows it at the current position right away.
                count
            }.collectLatest { subscriberCount ->
                if (subscriberCount == 0) return@collectLatest
                coroutineScope {
                    while (isActive) {
                        val tickMs = currentProgressTickMs()
                        val controller = activeLocalPlayer()
                        if (shouldSampleLocalProgress(controller)) {
                            val visibleSong = _stablePlayerState.value.currentSong
                            val currentMediaId = controller.currentMediaItem?.mediaId
                            val hasMediaMismatch = visibleSong?.id != null &&
                                currentMediaId != null &&
                                visibleSong.id != currentMediaId

                            if (hasMediaMismatch) {
                                Timber.tag(TAG).v(
                                    "Skipping local progress tick due media mismatch (visible=%s, player=%s)",
                                    visibleSong.id,
                                    currentMediaId
                                )
                                delay(tickMs)
                                continue
                            }

                            val currentPosition = controller.currentPosition.coerceAtLeast(0L)
                            val duration = resolveDurationForPlaybackState(
                                song = visibleSong,
                                reportedDurationMs = controller.duration,
                                currentPositionMs = currentPosition
                            )

                            val resolvedPosition = resolveUiPosition(currentMediaId, currentPosition)
                            if (_currentPosition.value != resolvedPosition) {
                                _currentPosition.value = resolvedPosition
                            }

                            _stablePlayerState.update { state ->
                                if (state.totalDuration == duration) {
                                    state
                                } else {
                                    state.copy(totalDuration = duration)
                                }
                            }
                        }
                        delay(tickMs)
                    }
                }
            }
        }
    }

    fun ensureProgressUpdatesRunning() {
        if (progressJob?.isActive == true && progressScope === scope) return
        startProgressUpdates()
    }

    internal fun shouldSampleLocalProgress(controller: Player): Boolean {
        if (isSeeking) return false
        if (controller.mediaItemCount <= 0) return false
        if (controller.isPlaying) return true

        return controller.playWhenReady &&
            controller.playbackState != Player.STATE_IDLE &&
            controller.playbackState != Player.STATE_ENDED
    }

    private fun currentProgressTickMs(): Long {
        if (!powerManager.isInteractive) return BACKGROUND_TICK_MS
        return if (isPlayerSliderVisible.value) SLIDER_TICK_MS else MINIPLAYER_TICK_MS
    }

    fun stopProgressUpdates() {
        progressJob?.cancel()
        progressJob = null
        progressScope = null
    }

    /** The player's queue with the song of each of its entries. */
    private class QueueWithSongs(val entries: QueueEntries, val songs: List<Song>)

    /**
     * The queue of the player the session presents. Its songs are [shownSongs] where those line up
     * with it, and are looked up one by one otherwise. Null when it is empty or a song is unknown.
     */
    private suspend fun readQueueWithSongs(
        shownSongs: List<Song>,
        resolveSong: (MediaItem) -> Song?
    ): QueueWithSongs? {
        val entries = dualPlayerEngine.presentedPlayer.readQueue() ?: return null
        return withContext(Dispatchers.Default) {
            val items = entries.items
            if (shownSongs.size == items.size && items.indices.all { shownSongs[it].id == items[it].mediaId }) {
                return@withContext QueueWithSongs(entries, shownSongs)
            }
            val songsById = shownSongs.associateBy { it.id }
            val songs = items.mapNotNull { songsById[it.mediaId] ?: resolveSong(it) }
            if (songs.size == items.size) QueueWithSongs(entries, songs) else null
        }
    }

    /**
     * Puts [queue] in [order], given as its indices, around the playing entry, which plays on.
     * Returns false when the queue changed meanwhile; it then stays as it is.
     *
     * Edits the engine's player, which the session presents, and not the MediaController: that
     * would bundle every song of a long queue on the main thread. [awaitControllerSync] follows.
     */
    private suspend fun arrangeQueue(
        queue: QueueWithSongs,
        order: List<Int>,
        items: List<MediaItem> = queue.entries.items,
        updateQueueCallback: (List<Song>) -> Unit
    ): Boolean {
        val applied =
            ShuffleQueuePlayerOps.arrange(queue.entries, order, items) { dualPlayerEngine.presentedPlayer }
        if (applied) {
            updateQueueCallback(order.map(queue.songs::get))
        } else {
            Timber.tag(TAG).d("arrangeQueue: the queue changed meanwhile, left as it is")
        }
        return applied
    }

    /**
     * Waits until the controller knows about an edit of the engine's player. Until then it reports
     * the old order to whoever reads or edits the queue next.
     */
    private suspend fun awaitControllerSync() {
        val controller = mediaController ?: return
        withTimeoutOrNull(CONTROLLER_SYNC_TIMEOUT_MS) {
            while (!controller.seemsToHoldQueueOf(dualPlayerEngine.presentedPlayer)) delay(16)
        }
    }

    /** Compares a few places only: reading an entry of the controller's queue maps its artwork. */
    private fun Player.seemsToHoldQueueOf(other: Player): Boolean {
        val count = other.mediaItemCount
        val index = other.currentMediaItemIndex
        if (mediaItemCount != count || currentMediaItemIndex != index) return false
        return listOf(0, index - 1, index + 1, count - 1).all {
            it !in 0 until count || getMediaItemAt(it).mediaId == other.getMediaItemAt(it).mediaId
        }
    }

    /**
     * Turns shuffle on or off. Turning it on mixes the current queue or, with the whole-library
     * [ShuffleMode], the whole library after the playing song; [updateQueueNameCallback] then
     * receives the library queue's name. The playing song goes on without a break.
     *
     * [currentSongs] is the queue as shown and [resolveSong] looks up the song of an entry it lacks.
     * [libraryFilter] is the one the Library shows its songs with; the whole-library mode mixes
     * only those. [onShuffleUnchanged] is called when the toggle had no effect, for a caller that
     * already reported the new state elsewhere.
     */
    fun toggleShuffle(
        currentSongs: List<Song>,
        updateQueueNameCallback: (String) -> Unit = {},
        resolveSong: (MediaItem) -> Song? = { null },
        onShuffleUnchanged: () -> Unit = {},
        libraryFilter: StorageFilter = StorageFilter.ALL,
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        val nowMs = SystemClock.elapsedRealtime()
        // The running toggle reports its own outcome.
        if (shuffleToggleJob?.isActive == true) return
        if ((nowMs - lastShuffleToggleFinishedAtMs) < SHUFFLE_TOGGLE_COOLDOWN_MS) {
            onShuffleUnchanged()
            return
        }

        val coroutineScope = scope ?: return
        shuffleToggleJob = coroutineScope.launch {
            _stablePlayerState.update { it.copy(isShuffleTransitionInProgress = true) }
            val wasShuffled = _stablePlayerState.value.isShuffleEnabled
            try {
                val queue = if (mediaController != null) readQueueWithSongs(currentSongs, resolveSong) else null
                if (queue != null) {
                    when {
                        wasShuffled -> restoreOriginalQueue(queue, updateQueueCallback)
                        userPreferencesRepository.shuffleModeFlow.first() == ShuffleMode.WHOLE_LIBRARY ->
                            shuffleLibrary(queue, libraryFilter, updateQueueNameCallback, updateQueueCallback)
                        else -> shuffleQueue(queue, updateQueueCallback = updateQueueCallback)
                    }
                    awaitControllerSync()
                }
                if (_stablePlayerState.value.isShuffleEnabled == wasShuffled) onShuffleUnchanged()
            } finally {
                lastShuffleToggleFinishedAtMs = SystemClock.elapsedRealtime()
                _stablePlayerState.update { it.copy(isShuffleTransitionInProgress = false) }
                shuffleToggleJob = null
            }
        }
    }

    /**
     * Turns shuffle off: puts the queue back in its original order around the playing song.
     * Songs added since stay, at the end, and songs removed since stay removed.
     */
    private suspend fun restoreOriginalQueue(
        queue: QueueWithSongs,
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        if (queueStateHolder.hasOriginalQueue()) {
            val order = queueStateHolder.unshuffledOrder(queue.entries.items)
            if (!arrangeQueue(queue, order, updateQueueCallback = updateQueueCallback)) return
        }
        finishTurningShuffleOff()
    }

    private fun finishTurningShuffleOff() {
        _stablePlayerState.update { it.copy(isShuffleEnabled = false) }
        scope?.launch {
            if (userPreferencesRepository.persistentShuffleEnabledFlow.first()) {
                userPreferencesRepository.setShuffleOn(false)
            }
        }
    }

    private fun finishTurningShuffleOn() {
        _stablePlayerState.update { it.copy(isShuffleEnabled = true) }
        scope?.launch {
            if (userPreferencesRepository.persistentShuffleEnabledFlow.first()) {
                userPreferencesRepository.setShuffleOn(true)
            }
        }
    }

    /**
     * The places of the songs queued by hand that play after the current one of [queue], without
     * those queued before [sinceMs].
     */
    private fun handQueueOf(queue: QueueEntries, sinceMs: Long = Long.MIN_VALUE): List<Int> =
        queuedByHandNext(queue.currentIndex, queue.items.size) { MediaItemBuilder.isQueuedByHand(queue.items[it]) }
            .filter { (MediaItemBuilder.queuedByHandAtOf(queue.items[it]) ?: sinceMs) >= sinceMs }

    /**
     * Shuffles [queue] with the playing song first, then the songs queued by hand that come next,
     * in their order. Those queued before [queuedSinceMs] are mixed with the rest. The order from
     * before shuffle was turned on is saved so shuffle off can restore it.
     */
    private suspend fun shuffleQueue(
        queue: QueueWithSongs,
        queuedSinceMs: Long = Long.MIN_VALUE,
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        // Like other players, the playing song leads the shuffled order, so no song is left
        // behind it until the queue repeats.
        val rules = queueStateHolder.shuffleRules()
        val current = queue.entries.currentIndex
        val (next, order, items) = withContext(Dispatchers.Default) {
            val next = handQueueOf(queue.entries, queuedSinceMs)
            val isNext = BooleanArray(queue.songs.size).also { places -> next.forEach { places[it] = true } }
            val mixed = queue.songs.indices.filterNot(isNext::get)
            val order = QueueUtils.anchoredShuffleOrder(
                mixed.map(queue.songs::get),
                mixed.indexOf(current),
                startAtZero = true,
                rules = rules
            ).map(mixed::get).withNextBehind(current, next)
            // A song that is mixed again plays like any other one.
            val items = queue.entries.items.mapIndexed { index, item ->
                if (index == current || isNext[index]) item else MediaItemBuilder.withQueuedByHandAt(item, null)
            }
            Triple(next, order, items)
        }
        if (!arrangeQueue(queue, order, items, updateQueueCallback)) return

        // Shuffling again while shuffle is on keeps the order from before it was turned on.
        // Otherwise the queue may have been edited since it started, and only the player knows
        // which playlist each entry came from.
        if (!_stablePlayerState.value.isShuffleEnabled || !queueStateHolder.hasOriginalQueue()) {
            // The songs queued by hand follow the playing one wherever it goes, so they have no
            // place of their own. With one, a copy of theirs further down could not go back to its.
            val skipped = next.toSet()
            val kept = if (skipped.isEmpty()) queue.songs.indices else queue.songs.indices.filterNot(skipped::contains)
            queueStateHolder.setOriginalQueueOrder(
                if (skipped.isEmpty()) queue.songs else kept.map(queue.songs::get),
                kept.map { MediaItemBuilder.playlistIdOf(queue.entries.items[it]) }
            )
        }
        finishTurningShuffleOn()
    }

    /**
     * Replaces the queue with the whole library in random order after the playing song, which
     * keeps playing, and the songs queued by hand that come next. Library songs are not part of
     * the playlist being left, so none of them carries a playlist tag; shuffle off restores the
     * library order.
     */
    private suspend fun shuffleLibrary(
        queue: QueueWithSongs,
        libraryFilter: StorageFilter,
        updateQueueNameCallback: (String) -> Unit,
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        val anchor = queue.songs[queue.entries.currentIndex]
        val source = try {
            queueStateHolder.libraryShuffleSource(anchor, libraryFilter)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.tag(TAG).e(error, "Could not load the library to shuffle")
            return
        }
        val rules = queueStateHolder.shuffleRules()
        val next = handQueueOf(queue.entries)
        val (shuffled, following) = withContext(Dispatchers.Default) {
            val songs = QueueUtils.buildAnchoredShuffleQueueSuspending(
                source,
                source.indexOfFirst { it.id == anchor.id },
                startAtZero = true,
                rules = rules
            )
            val mixed = songs.drop(1)
            (songs.take(1) + next.map(queue.songs::get) + mixed) to
                (next.map(queue.entries.items::get) + mixed.map(MediaItemBuilder::build))
        }
        val applied = ShuffleQueuePlayerOps.replaceAroundCurrent(
            queue = queue.entries,
            before = emptyList(),
            after = following
        ) { dualPlayerEngine.presentedPlayer }
        if (!applied) {
            Timber.tag(TAG).d("shuffleLibrary: the queue changed meanwhile, left as it is")
            return
        }

        queueStateHolder.setOriginalQueueOrder(source, List(source.size) { null })
        updateQueueNameCallback(appContext.getString(R.string.shuffle_mode_library_queue_name))
        updateQueueCallback(shuffled)
        finishTurningShuffleOn()
    }

    /**
     * Draws a new shuffled order once a repeat-all queue starts over, so every pass plays in a
     * fresh order instead of looping the same one. Songs queued by hand before the pass started,
     * at [passStartedAtMs], have had their turn and are mixed too.
     */
    fun reshuffleForRepeat(
        currentSongs: List<Song>,
        resolveSong: (MediaItem) -> Song? = { null },
        passStartedAtMs: Long = System.currentTimeMillis(),
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        if (shuffleToggleJob?.isActive == true || currentSongs.size < 2) return
        if (!_stablePlayerState.value.isShuffleEnabled || mediaController == null) return
        val coroutineScope = scope ?: return
        shuffleToggleJob = coroutineScope.launch {
            _stablePlayerState.update { it.copy(isShuffleTransitionInProgress = true) }
            try {
                val queue = readQueueWithSongs(currentSongs, resolveSong) ?: return@launch
                shuffleQueue(queue, passStartedAtMs, updateQueueCallback)
                awaitControllerSync()
            } finally {
                _stablePlayerState.update { it.copy(isShuffleTransitionInProgress = false) }
                shuffleToggleJob = null
            }
        }
    }

    fun onCleared(owner: CoroutineScope) {
        // A stale PlayerViewModel clearing leaves the newer binding alone; the current one
        // (e.g. ExternalPlayerActivity's) clearing hands the holder back to the previous live
        // PlayerViewModel instead of leaving it scope-less.
        owners.remove(owner) { next ->
            if (next == null) {
                shuffleToggleJob?.cancel()
                shuffleToggleJob = null
            }
            scope = next
        }
        // Progress updates die with the scope they were launched in, whichever binding that
        // was. The surviving PlayerViewModel only restarts them on its next play/pause change,
        // so restart them in the current scope now or the seek bar freezes meanwhile.
        if (progressScope === owner) {
            if (scope != null) startProgressUpdates() else stopProgressUpdates()
        }
    }

}
