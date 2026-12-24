package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.media3.session.MediaController
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.R
import com.pixel.player.data.preferences.PreviousButtonBehavior
import com.pixel.player.data.preferences.ShuffleMode
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.preferences.shouldRestartCurrentTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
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
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.StorageFilter
import timber.log.Timber
import com.pixel.player.utils.QueueUtils
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.ShuffleQueuePlayerOps
import kotlin.math.abs

@Singleton
class PlaybackStateHolder @Inject constructor(
    private val dualPlayerEngine: DualPlayerEngine,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val queueStateHolder: QueueStateHolder,
    @param:ApplicationContext private val appContext: Context
) {
    companion object {
        private const val TAG = "PlaybackStateHolder"
        private const val DURATION_MISMATCH_TOLERANCE_MS = 1500L
        private const val PAUSED_OVERRIDE_MAX_AGE_MS = 4_000L
        private const val SLIDER_TICK_MS = 250L
        private const val MINIPLAYER_TICK_MS = 1000L
        private const val BACKGROUND_TICK_MS = 1000L
        /**
         * Threshold above which we skip per-item moveMediaItem calls and replace
         * both sides of the playing item instead. moveMediaItem triggers an IPC
         * round-trip for each call, which freezes the UI on large queues.
         */
        private const val BULK_REPLACE_THRESHOLD = 80
        private const val SHUFFLE_TOGGLE_COOLDOWN_MS = 400L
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

    private val _sliderUiMounted = MutableStateFlow(false)
    fun setSliderUiMounted(mounted: Boolean) {
        _sliderUiMounted.value = mounted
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
        if (controller.isPlaying) {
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

    fun previousSong() {
        val controller = activeLocalPlayer()
        val behavior = previousButtonBehavior
        val positionMs = controller.currentPosition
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

    fun nextSong() {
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
        player.seekToNext()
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
     * Reconciles duration reported by the player with the current song metadata duration.
     *
     * Why:
     * - During some transitions (notably crossfade player swaps), the reported duration can lag
     *   behind the currently visible track for a short period.
     * - Relying only on one source can make progress run too slow/fast.
     */
    private fun resolveEffectiveDuration(
        reportedDurationMs: Long,
        songDurationHintMs: Long,
        currentPositionMs: Long
    ): Long {
        val reported = when {
            reportedDurationMs == C.TIME_UNSET -> 0L
            reportedDurationMs < 0L -> 0L
            else -> reportedDurationMs
        }
        val hint = songDurationHintMs.coerceAtLeast(0L)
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

    fun resolveDurationForPlaybackState(
        reportedDurationMs: Long,
        songDurationHintMs: Long,
        currentPositionMs: Long
    ): Long = resolveEffectiveDuration(
        reportedDurationMs = reportedDurationMs,
        songDurationHintMs = songDurationHintMs,
        currentPositionMs = currentPositionMs
    )

    fun startProgressUpdates() {
        stopProgressUpdates()
        progressScope = scope
        progressJob = scope?.launch {
            _currentPosition.subscriptionCount.collectLatest { subscriberCount ->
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
                            val songDurationHint = visibleSong?.duration ?: 0L
                            val duration = resolveEffectiveDuration(
                                reportedDurationMs = controller.duration,
                                songDurationHintMs = songDurationHint,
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
        return if (_sliderUiMounted.value) SLIDER_TICK_MS else MINIPLAYER_TICK_MS
    }

    fun stopProgressUpdates() {
        progressJob?.cancel()
        progressJob = null
        progressScope = null
    }

    private data class PreparedQueueReplacement(
        val mediaItems: List<MediaItem>,
        val targetIndex: Int
    )

    private data class PreparedQueueSegments(
        val beforeCurrent: List<MediaItem>,
        val afterCurrent: List<MediaItem>
    )

    /**
     * Moves the player's entries around the playing one into the order of [desiredQueue], which
     * holds it at [targetIndex]. With [desiredTags], the playlist of each [desiredQueue] entry by
     * position, a song queued twice with different tags has each copy moved back to the place of
     * its own tag rather than the first place the song holds.
     */
    private fun reorderQueueInPlace(
        player: Player,
        desiredQueue: List<Song>,
        targetIndex: Int,
        desiredTags: List<String?>? = null,
    ): Boolean {
        if (desiredQueue.isEmpty()) return false

        val currentCount = player.mediaItemCount
        if (currentCount != desiredQueue.size) {
            Timber.tag(TAG).w(
                "Cannot reorder queue in place: size mismatch (player=%d, desired=%d)",
                currentCount,
                desiredQueue.size
            )
            return false
        }

        val currentIds = List(currentCount) { index -> player.getMediaItemAt(index).mediaId }
        val desiredIds = desiredQueue.map { it.id }

        val currentCounts = currentIds.groupingBy { it }.eachCount()
        val desiredCounts = desiredIds.groupingBy { it }.eachCount()
        if (currentCounts != desiredCounts) {
            Timber.tag(TAG).w("Cannot reorder queue in place: mediaId mismatch")
            return false
        }

        ShuffleQueuePlayerOps.reorderAroundCurrent(
            player = player,
            targetIndex = targetIndex,
            desiredIds = desiredIds,
            desiredTags = desiredTags?.takeIf { it.size == desiredIds.size },
            tagOf = MediaItemBuilder::playlistIdOf
        )
        return true
    }

    /**
     * Which playlist each queue entry came from, as (media id, playlist id) in player order.
     * Songs the user added from elsewhere have no tag and must not gain one on a rebuild, or a
     * custom transition would apply to a pair the user put together by hand. This is kept per
     * entry because the same song can be queued from the playlist and again by hand.
     */
    private fun playlistTagsOf(player: Player): List<Pair<String, String?>> =
        List(player.mediaItemCount) { index ->
            val item = player.getMediaItemAt(index)
            item.mediaId to MediaItemBuilder.playlistIdOf(item)
        }

    /**
     * The playlist ids of [playlistTags] by position, when the player holds exactly [queue] in
     * that order; otherwise null.
     */
    private fun playlistIdsLinedUpWith(
        queue: List<Song>,
        playlistTags: List<Pair<String, String?>>,
    ): List<String?>? {
        if (playlistTags.size != queue.size) return null
        if (queue.indices.any { index -> playlistTags[index].first != queue[index].id }) return null
        return playlistTags.map { (_, playlistId) -> playlistId }
    }

    /**
     * Picks the playlist tag of each rebuilt entry of [newQueue], by index. [newQueueTags], the
     * tags of [newQueue]'s own entries by position, are used as they are when they line up with
     * it, as for the original order that turning shuffle off goes back to. Otherwise the tags of
     * the player's entries in [playlistTags] are handed out from a [PlaylistTagPool], after
     * setting aside the tag of [keptItem], which stays in place with its own. The pool hands
     * tags out in call order, so the result has to be called in index order.
     */
    private fun playlistTagSource(
        newQueue: List<Song>,
        newQueueTags: List<String?>?,
        playlistTags: List<Pair<String, String?>>,
        keptItem: MediaItem?,
    ): (Int) -> String? {
        if (newQueueTags != null && newQueueTags.size == newQueue.size) return newQueueTags::get
        val tagPool = PlaylistTagPool(playlistTags)
        keptItem?.let { tagPool.consume(it.mediaId, MediaItemBuilder.playlistIdOf(it)) }
        return { index -> tagPool.take(newQueue[index].id) }
    }

    /** Rebuilds the whole player timeline as [newQueue], for when the player has nothing loaded. */
    private suspend fun buildQueueReplacement(
        newQueue: List<Song>,
        targetIndex: Int,
        playlistTags: List<Pair<String, String?>>,
        newQueueTags: List<String?>? = null,
    ): PreparedQueueReplacement = withContext(Dispatchers.Default) {
        val safeTargetIndex = targetIndex.coerceIn(0, (newQueue.size - 1).coerceAtLeast(0))
        // A reshuffle keeps the same songs, so each keeps its own playlist context too;
        // dropping it would switch off the playlist's transitions.
        val tagFor = playlistTagSource(newQueue, newQueueTags, playlistTags, keptItem = null)
        val mediaItems = List(newQueue.size) { index ->
            rebuildQueueItem(newQueue[index], tagFor(index))
        }

        PreparedQueueReplacement(
            mediaItems = mediaItems,
            targetIndex = safeTargetIndex
        )
    }

    private fun rebuildQueueItem(song: Song, playlistId: String?): MediaItem =
        MediaItemBuilder.withPlaylistId(MediaItemBuilder.build(song), playlistId)

    private suspend fun buildQueueSegments(
        newQueue: List<Song>,
        currentIndex: Int,
        currentMediaItem: MediaItem,
        playlistTags: List<Pair<String, String?>>,
        newQueueTags: List<String?>? = null,
    ): PreparedQueueSegments = withContext(Dispatchers.Default) {
        // The current entry stays in place with its own tag.
        val tagFor = playlistTagSource(newQueue, newQueueTags, playlistTags, currentMediaItem)
        val beforeCurrent = List(currentIndex) { index ->
            rebuildQueueItem(newQueue[index], tagFor(index))
        }
        val afterStartIndex = currentIndex + 1
        val afterCurrent = List(newQueue.size - afterStartIndex) { offset ->
            val index = afterStartIndex + offset
            rebuildQueueItem(newQueue[index], tagFor(index))
        }

        PreparedQueueSegments(
            beforeCurrent = beforeCurrent,
            afterCurrent = afterCurrent
        )
    }

    /**
     * Puts [newQueue] on [player] with its [targetIndex] entry being the playing [currentMediaItem],
     * which keeps playing from where it is. Short queues are reordered by moves; larger ones are
     * replaced around the playing entry. Only a player with nothing loaded has its queue set as a
     * whole. Returns false, leaving the queue as it is, when another entry plays than the one
     * [newQueue] holds at [targetIndex], for example because a new queue was started meanwhile.
     *
     * Operates on the passed player (the MediaController), never on the engine's master
     * player directly: mutating the master player behind the session's back desyncs the
     * MediaController's timeline snapshot, the notification and the widget queue preview.
     */
    private suspend fun applyQueueAroundCurrent(
        player: Player,
        newQueue: List<Song>,
        targetIndex: Int,
        currentMediaItem: MediaItem?,
        playlistTags: List<Pair<String, String?>>,
        currentPosition: Long,
        newQueueTags: List<String?>? = null,
    ): Boolean {
        if (currentMediaItem == null) {
            val preparedQueue = buildQueueReplacement(
                newQueue = newQueue,
                targetIndex = targetIndex,
                playlistTags = playlistTags,
                newQueueTags = newQueueTags
            )
            if (player.currentMediaItem != null) return false
            player.setMediaItems(preparedQueue.mediaItems, preparedQueue.targetIndex, currentPosition)
            return true
        }
        if (player.currentMediaItem != currentMediaItem ||
            newQueue.getOrNull(targetIndex)?.id != currentMediaItem.mediaId
        ) {
            return false
        }
        if (newQueue.size <= BULK_REPLACE_THRESHOLD &&
            reorderQueueInPlace(player, newQueue, targetIndex, newQueueTags)
        ) {
            return true
        }

        val preparedSegments = buildQueueSegments(
            newQueue = newQueue,
            currentIndex = targetIndex,
            currentMediaItem = currentMediaItem,
            playlistTags = playlistTags,
            newQueueTags = newQueueTags
        )
        return ShuffleQueuePlayerOps.replaceAroundCurrent(
            player = player,
            expectedCurrentItem = currentMediaItem,
            targetIndex = targetIndex,
            before = preparedSegments.beforeCurrent,
            after = preparedSegments.afterCurrent
        )
    }

    /**
     * Where the playing entry goes back to in [originalQueue]. When [originalTags] are known, a
     * song the original order holds more than once goes back to the copy with the playing
     * entry's own playlist tag, so it does not take the place of a copy queued from elsewhere.
     */
    private fun originalIndexOf(
        originalQueue: List<Song>,
        originalTags: List<String?>?,
        currentSongId: String?,
        currentMediaItem: MediaItem?,
    ): Int? {
        if (
            originalTags != null &&
            currentMediaItem != null &&
            currentMediaItem.mediaId == currentSongId
        ) {
            val currentTag = MediaItemBuilder.playlistIdOf(currentMediaItem)
            originalQueue.indices
                .firstOrNull { index ->
                    originalQueue[index].id == currentSongId && originalTags[index] == currentTag
                }
                ?.let { return it }
        }
        return originalQueue.indexOfFirst { it.id == currentSongId }.takeIf { it >= 0 }
    }

    /**
     * Turns shuffle on or off. Turning it on mixes the current queue or, with the whole-library
     * [ShuffleMode], the whole library after the playing song; [updateQueueNameCallback] then
     * receives the library queue's name.
     *
     * [libraryFilter] is the one the Library shows its songs with; the whole-library mode mixes
     * only those. [resolveSong] looks up the song of a queue entry the original order does not know.
     * [onShuffleUnchanged] is called when the toggle had no effect, for a caller that already
     * reported the new state elsewhere.
     */
    fun toggleShuffle(
        currentSongs: List<Song>,
        currentSong: Song?,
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
                val player = mediaController
                if (player != null && currentSongs.isNotEmpty()) {
                    when {
                        wasShuffled ->
                            restoreOriginalQueue(player, currentSongs, currentSong, resolveSong, updateQueueCallback)
                        userPreferencesRepository.shuffleModeFlow.first() == ShuffleMode.WHOLE_LIBRARY ->
                            shuffleLibrary(
                                player,
                                currentSongs,
                                currentSong,
                                libraryFilter,
                                updateQueueNameCallback,
                                updateQueueCallback
                            )
                        else -> shuffleQueue(player, currentSongs, currentSong, updateQueueCallback)
                    }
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
        player: Player,
        currentSongs: List<Song>,
        currentSong: Song?,
        resolveSong: (MediaItem) -> Song?,
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        if (!queueStateHolder.hasOriginalQueue()) {
            finishTurningShuffleOff()
            return
        }

        val currentPosition = player.currentPosition
        val currentMediaItem = player.currentMediaItem
        val currentSongId = currentMediaItem?.mediaId ?: currentSong?.id
        val playlistTags = playlistTagsOf(player)
        val originalQueue = queueStateHolder.originalQueueOrder
        // Each original entry's own tag, so a song queued twice with different tags gets each back
        // at its own place instead of a guess by song id.
        val originalTags = queueStateHolder.originalQueuePlaylistIds
            ?.takeIf { it.size == originalQueue.size }
        val songsById = currentSongs.associateBy { it.id }
        val order = if (currentMediaItem == null) {
            RestoredQueueOrder(originalQueue, originalTags)
        } else {
            restoredQueueOrder(originalQueue, originalTags, playlistTags) { index ->
                songsById[playlistTags[index].first] ?: resolveSong(player.getMediaItemAt(index))
            }
        }
        // The queue has the songs as they are now. The original order holds older copies, and
        // after a restart only what was saved with the queue.
        val restored = RestoredQueueOrder(order.songs.map { songsById[it.id] ?: it }, order.playlistIds)
        val originalIndex = originalIndexOf(
            restored.songs,
            restored.playlistIds,
            currentSongId,
            currentMediaItem
        )
        if (originalIndex == null) {
            finishTurningShuffleOff()
            return
        }

        val applied = applyQueueAroundCurrent(
            player = player,
            newQueue = restored.songs,
            targetIndex = originalIndex,
            currentMediaItem = currentMediaItem,
            playlistTags = playlistTags,
            currentPosition = currentPosition,
            newQueueTags = restored.playlistIds
        )
        if (!applied) {
            Timber.tag(TAG).d("toggleShuffle: playing entry changed, shuffle stays on")
            return
        }

        updateQueueCallback(restored.songs)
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

    /**
     * Shuffles [currentSongs] with the playing song first and applies it to the player without
     * interrupting playback. The order from before shuffle was turned on is saved so shuffle off
     * can restore it.
     */
    private suspend fun shuffleQueue(
        player: Player,
        currentSongs: List<Song>,
        currentSong: Song?,
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        val playlistTags = playlistTagsOf(player)
        val currentPosition = player.currentPosition
        val currentMediaItem = player.currentMediaItem
        val currentMediaId = currentMediaItem?.mediaId ?: currentSong?.id
        val playerIndex = player.currentMediaItemIndex
        val currentIndex = if (currentSongs.getOrNull(playerIndex)?.id == currentMediaId) {
            playerIndex
        } else {
            currentSongs.indexOfFirst { it.id == currentMediaId }
        }
        if (currentIndex < 0 && currentMediaItem != null) {
            // The player already moved on to a queue these songs are not from.
            Timber.tag(TAG).d("shuffleQueue: playing entry is not in the queue, left as it is")
            return
        }

        // Like other players, the playing song leads the shuffled order, so no song is left
        // behind it until the queue repeats.
        val rules = queueStateHolder.shuffleRules()
        val shuffledQueue = withContext(Dispatchers.Default) {
            QueueUtils.buildAnchoredShuffleQueueSuspending(
                currentSongs,
                currentIndex.coerceAtLeast(0),
                startAtZero = true,
                rules = rules
            )
        }

        val applied = applyQueueAroundCurrent(
            player = player,
            newQueue = shuffledQueue,
            targetIndex = 0,
            currentMediaItem = currentMediaItem,
            playlistTags = playlistTags,
            currentPosition = currentPosition
        )
        if (!applied) {
            Timber.tag(TAG).d("shuffleQueue: playing entry changed, queue left as it is")
            return
        }

        // Shuffling again while shuffle is on keeps the order from before it was turned on.
        // Otherwise the queue may have been edited since it started, and only the player knows
        // which playlist each entry came from.
        if (!_stablePlayerState.value.isShuffleEnabled || !queueStateHolder.hasOriginalQueue()) {
            queueStateHolder.setOriginalQueueOrder(
                currentSongs,
                playlistIdsLinedUpWith(currentSongs, playlistTags)
            )
        }
        updateQueueCallback(shuffledQueue)
        _stablePlayerState.update { it.copy(isShuffleEnabled = true) }

        scope?.launch {
            if (userPreferencesRepository.persistentShuffleEnabledFlow.first()) {
                userPreferencesRepository.setShuffleOn(true)
            }
        }
    }

    /**
     * Replaces the queue with the whole library in random order after the playing song, which
     * keeps playing. Library songs are not part of the playlist being left, so none of them
     * carries a playlist tag; shuffle off restores the library order.
     */
    private suspend fun shuffleLibrary(
        player: Player,
        currentSongs: List<Song>,
        currentSong: Song?,
        libraryFilter: StorageFilter,
        updateQueueNameCallback: (String) -> Unit,
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        val currentMediaItem = player.currentMediaItem ?: return
        val anchor = currentSongs.getOrNull(player.currentMediaItemIndex)
            ?.takeIf { it.id == currentMediaItem.mediaId }
            ?: currentSong?.takeIf { it.id == currentMediaItem.mediaId }
            ?: currentSongs.firstOrNull { it.id == currentMediaItem.mediaId }
            ?: return
        val source = try {
            queueStateHolder.libraryShuffleSource(anchor, libraryFilter)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.tag(TAG).e(error, "Could not load the library to shuffle")
            return
        }
        val rules = queueStateHolder.shuffleRules()
        val shuffled = withContext(Dispatchers.Default) {
            QueueUtils.buildAnchoredShuffleQueueSuspending(
                source,
                source.indexOfFirst { it.id == anchor.id },
                startAtZero = true,
                rules = rules
            )
        }
        val untagged = List<String?>(shuffled.size) { null }
        val applied = applyQueueAroundCurrent(
            player = player,
            newQueue = shuffled,
            targetIndex = 0,
            currentMediaItem = currentMediaItem,
            playlistTags = playlistTagsOf(player),
            currentPosition = player.currentPosition,
            newQueueTags = untagged
        )
        if (!applied) {
            Timber.tag(TAG).d("shuffleLibrary: playing entry changed, queue left as it is")
            return
        }

        queueStateHolder.setOriginalQueueOrder(source, List(source.size) { null })
        updateQueueNameCallback(appContext.getString(R.string.shuffle_mode_library_queue_name))
        updateQueueCallback(shuffled)
        _stablePlayerState.update { it.copy(isShuffleEnabled = true) }

        scope?.launch {
            if (userPreferencesRepository.persistentShuffleEnabledFlow.first()) {
                userPreferencesRepository.setShuffleOn(true)
            }
        }
    }

    /**
     * Draws a new shuffled order once a repeat-all queue starts over, so every pass plays in a
     * fresh order instead of looping the same one.
     */
    fun reshuffleForRepeat(
        currentSongs: List<Song>,
        currentSong: Song?,
        updateQueueCallback: (List<Song>) -> Unit
    ) {
        if (shuffleToggleJob?.isActive == true || currentSongs.size < 2) return
        if (!_stablePlayerState.value.isShuffleEnabled) return
        val coroutineScope = scope ?: return
        shuffleToggleJob = coroutineScope.launch {
            _stablePlayerState.update { it.copy(isShuffleTransitionInProgress = true) }
            try {
                val player = mediaController ?: return@launch
                shuffleQueue(player, currentSongs, currentSong, updateQueueCallback)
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
