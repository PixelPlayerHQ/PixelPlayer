package com.pixel.player.data.service.player

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.pixel.player.data.equalizer.EqualizerManager
import com.pixel.player.data.model.TransitionSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import sun.misc.Unsafe

private typealias PlayerEvent = (Player.Listener) -> Unit

internal fun songs(count: Int): List<MediaItem> =
    List(count) { MediaItem.Builder().setMediaId("song-$it").build() }

/** Timeline of a queue; [order] is the shuffled play order and [durationOf] a song's length in ms. */
internal class QueueTimeline(
    private val items: List<MediaItem>,
    private val order: ShuffleOrder,
    private val durationOf: (String) -> Long = { C.TIME_UNSET },
) : Timeline() {
    override fun getWindowCount(): Int = items.size

    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
        window.also {
            it.mediaItem = items[windowIndex]
            it.durationUs = durationOf(it.mediaItem.mediaId)
                .let { ms -> if (ms == C.TIME_UNSET) C.TIME_UNSET else ms * 1_000 }
        }

    override fun getPeriodCount(): Int = items.size

    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
        period.also { it.windowIndex = periodIndex }

    override fun getIndexOfPeriod(uid: Any): Int = uid as Int

    override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex

    override fun getFirstWindowIndex(shuffleModeEnabled: Boolean): Int =
        if (shuffleModeEnabled) order.firstIndex else super.getFirstWindowIndex(false)

    override fun getLastWindowIndex(shuffleModeEnabled: Boolean): Int =
        if (shuffleModeEnabled) order.lastIndex else super.getLastWindowIndex(false)

    override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int = when {
        !shuffleModeEnabled || repeatMode == Player.REPEAT_MODE_ONE ->
            super.getNextWindowIndex(windowIndex, repeatMode, false)
        windowIndex != order.lastIndex -> order.getNextIndex(windowIndex)
        repeatMode == Player.REPEAT_MODE_ALL -> order.firstIndex
        else -> C.INDEX_UNSET
    }

    override fun getPreviousWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int = when {
        !shuffleModeEnabled || repeatMode == Player.REPEAT_MODE_ONE ->
            super.getPreviousWindowIndex(windowIndex, repeatMode, false)
        windowIndex != order.firstIndex -> order.getPreviousIndex(windowIndex)
        repeatMode == Player.REPEAT_MODE_ALL -> order.lastIndex
        else -> C.INDEX_UNSET
    }
}

/**
 * An ExoPlayer that keeps a queue and a position on the test clock and reports changes the way
 * ExoPlayer does: in its order, after the state changed, one event to all listeners at a time.
 * [tick] moves it on, so loading ends and songs end only there.
 */
internal class ScriptedPlayer(
    items: List<MediaItem>,
    var index: Int,
    var playing: Boolean,
    private val now: () -> Long,
) {
    val items = items.toMutableList()
    var state = if (items.isEmpty()) Player.STATE_IDLE else Player.STATE_READY

    /** Whether a song that is prepared or sought gets loaded. */
    var loads = true

    /** Length of a song in ms; unknown for every song by default. */
    var durationOf: (String) -> Long = { C.TIME_UNSET }
    var speed = 1f
    var volume = 1f
    var repeatMode = Player.REPEAT_MODE_OFF
    var shuffle = false
    var order: ShuffleOrder = ShuffleOrder.DefaultShuffleOrder(items.size, 0L)
    var pauseAtEnd = false

    private var positionMs = 0L
    private var positionAt = now()
    private val listeners = LinkedHashSet<Player.Listener>()
    private val events = ArrayDeque<PlayerEvent>()
    private var isSending = false

    val ids get() = items.map { it.mediaId }
    val currentItem get() = items.getOrNull(index)
    val currentId get() = currentItem?.mediaId
    val isPlaying get() = playing && state == Player.STATE_READY
    val durationMs get() = currentId?.let(durationOf) ?: C.TIME_UNSET
    val timeline get() = QueueTimeline(items.toList(), order, durationOf)

    fun position(): Long {
        val moved = if (isPlaying) ((now() - positionAt) * speed).toLong() else 0L
        return if (durationMs > 0L) (positionMs + moved).coerceAtMost(durationMs) else positionMs + moved
    }

    val player: ExoPlayer = mockk(relaxed = true) {
        every { applicationLooper } returns mockk<Looper> { every { thread } returns Thread.currentThread() }
        every { addListener(any()) } answers { listeners.add(firstArg()) }
        every { removeListener(any()) } answers { listeners.remove(firstArg()) }
        every { mediaItemCount } answers { this@ScriptedPlayer.items.size }
        every { getMediaItemAt(any()) } answers { this@ScriptedPlayer.items[firstArg()] }
        every { currentMediaItemIndex } answers { index }
        every { currentMediaItem } answers { currentItem }
        every { currentTimeline } answers { timeline }
        every { nextMediaItemIndex } answers { neighbour(Timeline::getNextWindowIndex) }
        every { previousMediaItemIndex } answers { neighbour(Timeline::getPreviousWindowIndex) }
        every { duration } answers { durationMs }
        every { currentPosition } answers { position() }
        every { playbackState } answers { state }
        every { currentTracks } returns Tracks.EMPTY
        every { playbackParameters } answers { PlaybackParameters(speed) }
        every { playWhenReady } answers { playing }
        every { playWhenReady = any() } answers { setPlaying(firstArg()) }
        every { this@mockk.isPlaying } answers { this@ScriptedPlayer.isPlaying }
        every { play() } answers { setPlaying(true) }
        every { pause() } answers { setPlaying(false) }
        every { prepare() } answers { change { if (state == Player.STATE_IDLE) state = Player.STATE_BUFFERING } }
        every { stop() } answers { change { state = Player.STATE_IDLE } }
        every { getVolume() } answers { this@ScriptedPlayer.volume }
        every { setVolume(any()) } answers {
            val next = firstArg<Float>()
            if (next != this@ScriptedPlayer.volume) {
                this@ScriptedPlayer.volume = next
                send { it.onVolumeChanged(next) }
            }
        }
        every { getRepeatMode() } answers { this@ScriptedPlayer.repeatMode }
        every { setRepeatMode(any()) } answers {
            val next = firstArg<Int>()
            if (next != this@ScriptedPlayer.repeatMode) {
                this@ScriptedPlayer.repeatMode = next
                send { it.onRepeatModeChanged(next) }
            }
        }
        every { getShuffleModeEnabled() } answers { shuffle }
        every { setShuffleModeEnabled(any()) } answers {
            val next = firstArg<Boolean>()
            if (next != shuffle) {
                shuffle = next
                send { it.onShuffleModeEnabledChanged(next) }
            }
        }
        every { shuffleOrder } answers { order }
        every { setShuffleOrder(any()) } answers {
            order = firstArg()
            sendTimelineChanged()
        }
        every { pauseAtEndOfMediaItems } answers { pauseAtEnd }
        every { pauseAtEndOfMediaItems = any() } answers { pauseAtEnd = firstArg() }
        every { setMediaItems(any(), any(), any()) } answers { replaceQueue(firstArg(), secondArg(), thirdArg()) }
        every { clearMediaItems() } answers { edit { clear() } }
        every { addMediaItems(any<Int>(), any()) } answers {
            val at = firstArg<Int>()
            val added = secondArg<List<MediaItem>>().toList()
            edit { addAll(at, added) }
        }
        every { seekTo(any<Long>()) } answers { seek(index, firstArg()) }
        every { seekTo(any<Int>(), any<Long>()) } answers { seek(firstArg(), secondArg()) }
        every { seekToNextMediaItem() } answers {
            neighbour(Timeline::getNextWindowIndex).takeIf { it != C.INDEX_UNSET }?.let { seek(it, 0L) }
        }
        every { seekToPreviousMediaItem() } answers {
            neighbour(Timeline::getPreviousWindowIndex).takeIf { it != C.INDEX_UNSET }?.let { seek(it, 0L) }
        }
    }

    private fun neighbour(find: Timeline.(Int, Int, Boolean) -> Int): Int {
        if (items.isEmpty()) return C.INDEX_UNSET
        // As in Media3, skipping leaves a song that repeats.
        val mode = if (repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else repeatMode
        return timeline.find(index, mode, shuffle)
    }

    fun setPlaying(value: Boolean, reason: Int = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) =
        change(reason) { playing = value }

    /** The current song ends with pauseAtEndOfMediaItems set. */
    fun pauseAtEndOfItem() = setPlaying(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)

    fun seek(toIndex: Int, toMs: Long) = move(toIndex, toMs, Player.DISCONTINUITY_REASON_SEEK) {
        if (toIndex != index) Player.MEDIA_ITEM_TRANSITION_REASON_SEEK else null
    }

    fun edit(block: MutableList<MediaItem>.() -> Unit) {
        val before = currentItem
        items.block()
        order = ShuffleOrder.DefaultShuffleOrder(items.size, 0L)
        val kept = before?.let(items::indexOf) ?: -1
        if (kept >= 0) index = kept else index = index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        sendTimelineChanged()
        if (kept < 0 && before != currentItem) sendPlaylistTransition()
    }

    private fun replaceQueue(queue: List<MediaItem>, startIndex: Int, startMs: Long) {
        items.clear()
        items.addAll(queue)
        order = ShuffleOrder.DefaultShuffleOrder(items.size, 0L)
        change {
            index = startIndex
            positionMs = startMs
            if (state == Player.STATE_READY) state = Player.STATE_BUFFERING
            add { it.onTimelineChanged(timeline, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) }
            val item = currentItem
            add { it.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) }
        }
    }

    /** Lets the time that passed since the last call take effect. */
    fun tick() {
        if (state == Player.STATE_BUFFERING && loads && items.isNotEmpty()) change { state = Player.STATE_READY }
        if (!isPlaying || durationMs <= 0L || position() < durationMs) return
        val next = timeline.getNextWindowIndex(index, repeatMode, shuffle)
        when {
            pauseAtEnd -> change(Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                playing = false
                if (next == C.INDEX_UNSET) state = Player.STATE_ENDED
            }
            next == C.INDEX_UNSET -> change { state = Player.STATE_ENDED }
            else -> move(next, 0L, Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                if (next == index) {
                    Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                } else {
                    Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                }
            }
        }
    }

    private fun move(toIndex: Int, toMs: Long, reason: Int, transitionReason: () -> Int?) = change {
        val from = positionInfo()
        val transition = transitionReason()
        index = toIndex
        positionMs = toMs
        if (reason == Player.DISCONTINUITY_REASON_SEEK && state != Player.STATE_IDLE) state = Player.STATE_BUFFERING
        val to = positionInfo()
        val item = currentItem
        add { it.onPositionDiscontinuity(from, to, reason) }
        if (transition != null) add { it.onMediaItemTransition(item, transition) }
    }

    private fun positionInfo() =
        Player.PositionInfo(index, index, currentItem, index, index, positionMs, positionMs, C.INDEX_UNSET, C.INDEX_UNSET)

    /** Applies [block], which adds the events that come first, and reports the play state it left. */
    private fun change(
        playWhenReadyReason: Int = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
        block: MutableList<PlayerEvent>.() -> Unit,
    ) {
        positionMs = position()
        positionAt = now()
        val stateBefore = state
        val playingBefore = playing
        val isPlayingBefore = isPlaying
        val changes = mutableListOf<PlayerEvent>().apply(block)
        val stateNow = state
        val playingNow = playing
        val isPlayingNow = isPlaying
        if (stateBefore != stateNow) changes.add { it.onPlaybackStateChanged(stateNow) }
        if (playingBefore != playingNow) changes.add { it.onPlayWhenReadyChanged(playingNow, playWhenReadyReason) }
        if (isPlayingBefore != isPlayingNow) changes.add { it.onIsPlayingChanged(isPlayingNow) }
        sendAll(changes)
    }

    private fun sendTimelineChanged() {
        val changed = timeline
        send { it.onTimelineChanged(changed, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) }
    }

    private fun sendPlaylistTransition() {
        val item = currentItem
        positionMs = 0L
        positionAt = now()
        send { it.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) }
    }

    private fun send(event: PlayerEvent) = sendAll(listOf(event))

    private fun sendAll(newEvents: List<PlayerEvent>) {
        events.addAll(newEvents)
        if (isSending) return
        isSending = true
        while (events.isNotEmpty()) {
            val event = events.removeFirst()
            for (listener in listeners.toList()) if (listener in listeners) event(listener)
        }
        isSending = false
    }
}

/** A [DualPlayerEngine] whose two players are [outgoing], playing [queue], and the empty [incoming]. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CrossfadeTestRig(
    private val scope: TestScope,
    queue: List<MediaItem>,
    currentIndex: Int,
    durationOf: (String) -> Long = { C.TIME_UNSET },
    /** An active effect keeps the players, and the offload watchdog, out of audio offload. */
    effectOn: Boolean = true,
) {
    private val now = { scope.testScheduler.currentTime }
    val outgoing = ScriptedPlayer(queue, currentIndex, playing = true, now).also { it.durationOf = durationOf }
    val incoming = ScriptedPlayer(emptyList(), index = 0, playing = false, now).also { it.durationOf = durationOf }

    /** What the session was told to present, with the queue it then held. */
    val presented = mutableListOf<Pair<Player, List<String>>>()

    val audioManager = mockk<AudioManager>(relaxed = true) {
        every { requestAudioFocus(any<AudioFocusRequest>()) } returns AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }
    val wakeLock = mockk<PowerManager.WakeLock>(relaxed = true)
    val engine: DualPlayerEngine

    init {
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { 10_000L + now() }
        setBuildFields("test")

        val equalizer = mockk<EqualizerManager>(relaxed = true) {
            every { anyEffectOn } returns MutableStateFlow(effectOn)
        }
        engine = DualPlayerEngine(
            context = mockk(relaxed = true) {
                every { getSystemService(Context.AUDIO_SERVICE) } returns audioManager
                every { getSystemService(Context.POWER_SERVICE) } returns mockk<PowerManager> {
                    every { newWakeLock(any(), any()) } returns wakeLock
                }
            },
            navidromeStreamProxyProvider = mockk(),
            jellyfinStreamProxyProvider = mockk(),
            youTubeStreamProxyProvider = mockk(),
            cloudOfflineRepositoryProvider = mockk(),
            equalizerManager = equalizer,
            okHttpClientProvider = mockk(),
            surroundDownmix = mockk(relaxed = true),
        )
        setField("playerA", outgoing.player)
        setField("playerB", incoming.player)
        setField("audioFocusRequest", mockk<AudioFocusRequest>())
        DualPlayerEngine::class.java.getDeclaredMethod("addMasterPlayerListeners", ExoPlayer::class.java)
            .apply { isAccessible = true }
            .invoke(engine, outgoing.player)

        engine.addTransitionDisplayPlayerListener { player ->
            presented += player to List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
        }
        engines += engine
    }

    private fun setField(name: String, value: Any) {
        DualPlayerEngine::class.java.getDeclaredField(name).apply { isAccessible = true }.set(engine, value)
    }

    /** Tells the engine about [focusChange] the way Android does. */
    fun changeAudioFocus(focusChange: Int) {
        val listener = DualPlayerEngine::class.java.getDeclaredField("focusChangeListener")
            .apply { isAccessible = true }
            .get(engine) as AudioManager.OnAudioFocusChangeListener
        listener.onAudioFocusChange(focusChange)
    }

    /** Runs [ms] of playback on both players. */
    fun advance(ms: Long) {
        repeat((ms / TICK_MS).toInt()) {
            scope.advanceTimeBy(TICK_MS)
            scope.runCurrent()
            outgoing.tick()
            incoming.tick()
            scope.runCurrent()
        }
    }

    /** Prepares the song after the current one, as TransitionController does. */
    suspend fun prepareNext() {
        engine.setPauseAtEndOfMediaItems(true)
        engine.prepareNext(engine.getNextTransitionTarget(outgoing.currentItem!!, outgoing.repeatMode)!!)
    }

    suspend fun startCrossfade(fadeMs: Int) {
        prepareNext()
        engine.performTransition(TransitionSettings(durationMs = fadeMs))
        advance(TICK_MS)
    }

    companion object {
        const val TICK_MS = 20L

        private val engines = mutableListOf<DualPlayerEngine>()

        fun tearDown() {
            // The tests of a class share one scheduler, so nothing may stay behind on it.
            val scope = DualPlayerEngine::class.java.getDeclaredField("scope").apply { isAccessible = true }
            engines.forEach { (scope.get(it) as CoroutineScope).cancel() }
            engines.clear()
            unmockkStatic(SystemClock::class)
            setBuildFields(null)
        }

        /** The android.jar stubs leave Build's constants null, which the engine reads when created. */
        private fun setBuildFields(value: String?) {
            val unsafe = Unsafe::class.java.getDeclaredField("theUnsafe")
                .apply { isAccessible = true }
                .get(null) as Unsafe
            for (name in listOf("MANUFACTURER", "BRAND", "MODEL", "HARDWARE")) {
                val field = Build::class.java.getField(name)
                @Suppress("DEPRECATION")
                unsafe.putObject(unsafe.staticFieldBase(field), unsafe.staticFieldOffset(field), value)
            }
        }
    }
}
