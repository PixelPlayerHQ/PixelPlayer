package com.pixel.player.data.resume

import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.pixel.player.data.abloop.AbLoopController
import com.pixel.player.data.preferences.LongAudioResumeMode
import com.pixel.player.data.preferences.LongAudioResumePreferences
import com.pixel.player.data.preferences.LongAudioResumeSettings
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.di.AppScope
import com.pixel.player.utils.MediaItemBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Offers to continue the song [mediaId] from [positionMs]. */
@Immutable
data class LongAudioPrompt(val mediaId: String, val positionMs: Long)

/**
 * Remembers where long songs are left, and continues them there or offers to when they start
 * again from their beginning. It follows the player the session presents, so during a crossfade
 * the incoming song. A start that brings its own position is announced through
 * [DualPlayerEngine.songWithOwnPosition] and left alone.
 *
 * Main-thread only, like the players.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Singleton
class LongAudioResumeController @Inject constructor(
    private val engine: DualPlayerEngine,
    private val abLoopController: AbLoopController,
    private val preferences: LongAudioResumePreferences,
    private val store: LongAudioPositionStore,
    @param:AppScope private val appScope: CoroutineScope,
) {
    private val _prompt = MutableStateFlow<LongAudioPrompt?>(null)
    val prompt: StateFlow<LongAudioPrompt?> = _prompt.asStateFlow()

    private var scope: CoroutineScope? = null
    /** Null until they are read. */
    private var settings: LongAudioResumeSettings? = null

    private var player: Player? = null
    private var currentId: String? = null
    /** Length of the current song as the player reports it, 0 while unknown. */
    private var playerDurationMs = 0L

    /** The current song just started, but its length is not known yet. */
    private var awaitsDuration = false
    private var startJob: Job? = null
    private var promptTimeout: Job? = null
    private var periodicSave: Job? = null
    private var isResuming = false

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            onCurrentSong(
                mediaItem,
                isStart = reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            )
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (isResuming) return
            val leftSong = oldPosition.mediaItem
            when {
                reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> leftSong?.let(::forget)
                reason == Player.DISCONTINUITY_REASON_REMOVE ||
                    oldPosition.mediaItemIndex != newPosition.mediaItemIndex ->
                    leftSong?.let { remember(it, oldPosition.positionMs) }
                // The user chose a place in the song that just started.
                reason == Player.DISCONTINUITY_REASON_SEEK -> cancelStart()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying && !abLoopController.isRestarting) rememberCurrent()
            updatePeriodicSave()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_READY) return
            val player = player ?: return
            playerDurationMs = player.knownDurationMs()
            if (!player.isCurrentMediaItemSeekable) dismissPrompt()
            if (awaitsDuration) decideStart()
        }
    }

    private val presentedPlayerListener: (Player) -> Unit = ::observe

    /** Starts following the engine's presented player, until [detach]. */
    fun attach(parentScope: CoroutineScope) {
        val scope = CoroutineScope(
            parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext.job) + Dispatchers.Main
        )
        this.scope = scope
        engine.addTransitionDisplayPlayerListener(presentedPlayerListener)
        engine.addPlayerSwapListener(presentedPlayerListener)
        observe(engine.presentedPlayer)
        scope.launch {
            preferences.settings.collect {
                settings = it
                if (!it.isOn) cancelStart()
                updatePeriodicSave()
            }
        }
        scope.launch {
            abLoopController.markers.collect { if (it?.isLooping == true) cancelStart() }
        }
    }

    fun detach() {
        rememberCurrent()
        engine.removeTransitionDisplayPlayerListener(presentedPlayerListener)
        engine.removePlayerSwapListener(presentedPlayerListener)
        player?.removeListener(listener)
        cancelStart()
        scope?.cancel()
        scope = null
        settings = null
        player = null
        currentId = null
        playerDurationMs = 0L
    }

    /** Accepts the [prompt]. */
    fun continueFromPrompt() {
        val accepted = _prompt.value ?: return
        dismissPrompt()
        if (accepted.mediaId == currentId) resumeAt(accepted.positionMs)
    }

    /** Declines the [prompt]: the song goes on as it started, and its old place is forgotten. */
    fun startOver() {
        val declined = _prompt.value ?: return
        dismissPrompt()
        write { store.remove(declined.mediaId) }
    }

    private fun observe(next: Player) {
        val previous = player
        if (previous === next) return
        val item = next.currentMediaItem
        // The same song on another player is a rebuilt player, or a repeat with a crossfade.
        val isOtherSong = item?.mediaId != currentId
        if (previous != null) {
            previous.removeListener(listener)
            if (isOtherSong) previous.currentMediaItem?.let { remember(it, previous.currentPosition) }
        }
        player = next
        next.addListener(listener)
        if (isOtherSong) onCurrentSong(item, isStart = previous != null) else updatePeriodicSave()
    }

    private fun onCurrentSong(item: MediaItem?, isStart: Boolean) {
        val player = player ?: return
        cancelStart()
        currentId = item?.mediaId
        // Known at once when the song was already loaded behind the one before it.
        playerDurationMs = player.knownDurationMs()
        updatePeriodicSave()
        if (item == null) return
        val hasOwnPosition = engine.songWithOwnPosition == item.mediaId
        engine.songWithOwnPosition = null
        if (!isStart || hasOwnPosition || settings?.isOn == false) return
        if (RadioStationMedia.isStation(item.mediaId) || player.currentPosition > START_TOLERANCE_MS) return
        decideStart()
    }

    /** Runs after the calls that started the song, one of which may still move it elsewhere. */
    private fun decideStart() {
        awaitsDuration = false
        startJob?.cancel()
        startJob = scope?.launch {
            val settings = preferences.settings.first()
            val item = player?.currentMediaItem ?: return@launch
            if (!settings.isOn) return@launch
            val durationMs = listedDurationMs(item)
            if (durationMs <= 0L) {
                awaitsDuration = true
                return@launch
            }
            if (!LongAudioResume.isLong(durationMs, settings)) return@launch
            val positionMs = LongAudioResume.resumePositionMs(store.get(item.mediaId), durationMs, settings)
                ?: return@launch
            if (!canStillResume()) return@launch
            when (settings.mode) {
                LongAudioResumeMode.OFF -> Unit
                LongAudioResumeMode.AUTOMATIC -> resumeAt(positionMs)
                LongAudioResumeMode.ASK -> show(LongAudioPrompt(item.mediaId, positionMs))
            }
        }
    }

    private fun canStillResume(): Boolean {
        val player = player ?: return false
        return player.currentPosition < LongAudioResume.MIN_POSITION_MS &&
            !player.isCurrentMediaItemLive &&
            (player.playbackState != Player.STATE_READY || player.isCurrentMediaItemSeekable) &&
            abLoopController.markers.value?.isLooping != true
    }

    private fun resumeAt(positionMs: Long) {
        val player = player ?: return
        isResuming = true
        try {
            engine.notifyExternalSeekInitiated()
            player.seekTo(positionMs)
        } finally {
            isResuming = false
        }
    }

    private fun show(prompt: LongAudioPrompt) {
        _prompt.value = prompt
        promptTimeout = scope?.launch {
            delay(PROMPT_TIMEOUT_MS)
            _prompt.value = null
        }
    }

    private fun dismissPrompt() {
        promptTimeout?.cancel()
        _prompt.value = null
    }

    private fun cancelStart() {
        startJob?.cancel()
        awaitsDuration = false
        dismissPrompt()
    }

    private fun updatePeriodicSave() {
        val player = player
        val item = player?.currentMediaItem
        if (player?.isPlaying != true || item == null || !isRemembered(item)) {
            periodicSave?.cancel()
            periodicSave = null
            return
        }
        if (periodicSave?.isActive == true) return
        periodicSave = scope?.launch {
            while (isActive) {
                delay(SAVE_INTERVAL_MS)
                rememberCurrent()
            }
        }
    }

    private fun rememberCurrent() {
        val player = player ?: return
        val item = player.currentMediaItem ?: return
        playerDurationMs = player.knownDurationMs()
        remember(item, player.currentPosition)
    }

    /** Notes that [item], the current song or the one just left, is or was at [positionMs]. */
    private fun remember(item: MediaItem, positionMs: Long) {
        if (!isRemembered(item)) return
        val listedMs = listedDurationMs(item)
        val actualMs = playerDurationMs.takeIf { it > 0L && item.mediaId == currentId } ?: listedMs
        when (LongAudioResume.updateFor(positionMs, actualMs)) {
            PositionUpdate.KEEP -> Unit
            PositionUpdate.STORE -> write { store.put(LongAudioPosition(item.mediaId, positionMs, listedMs)) }
            PositionUpdate.FORGET -> forget(item)
        }
    }

    private fun forget(item: MediaItem) {
        if (isRemembered(item)) write { store.remove(item.mediaId) }
    }

    private fun isRemembered(item: MediaItem): Boolean {
        val settings = settings ?: return false
        return settings.isOn &&
            !RadioStationMedia.isStation(item.mediaId) &&
            LongAudioResume.isLong(listedDurationMs(item), settings)
    }

    /**
     * The library's length of [item], which is known before the song loads and stays the same for
     * a file; else the player's, for the current song. 0 when neither is known.
     */
    private fun listedDurationMs(item: MediaItem): Long {
        val listedMs = item.mediaMetadata.extras?.getLong(MediaItemBuilder.EXTERNAL_EXTRA_DURATION) ?: 0L
        return if (listedMs > 0L) listedMs else playerDurationMs.takeIf { item.mediaId == currentId } ?: 0L
    }

    private fun Player.knownDurationMs(): Long = duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L

    /** Outlives the service, and queues at the store right away so that writes keep their order. */
    private fun write(action: suspend () -> Unit) {
        appScope.launch(start = CoroutineStart.UNDISPATCHED) { action() }
    }

    private companion object {
        /** A song that started by itself has already played for a moment when it is reported. */
        const val START_TOLERANCE_MS = 1_000L
        const val SAVE_INTERVAL_MS = 20_000L
        const val PROMPT_TIMEOUT_MS = 12_000L
    }
}
