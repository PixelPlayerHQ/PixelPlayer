package com.pixel.player.data.service.player

import android.media.AudioFocusRequest
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.equalizer.AudioEffectsSettings
import com.pixel.player.data.equalizer.EqualizerManager
import com.pixel.player.data.model.TransitionSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import sun.misc.Unsafe

/**
 * Runs the engine's crossfade over two scripted players. The MediaSession, and so every queue
 * edit, acts on whichever player the engine presents.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class DualPlayerEngineCrossfadeTest {

    private fun items(count: Int) = List(count) { MediaItem.Builder().setMediaId("song-$it").build() }

    /** A player holding [items] that announces edits and pauses the way ExoPlayer does. */
    private class ScriptedPlayer(items: List<MediaItem>, var index: Int, var playing: Boolean) {
        val items = items.toMutableList()
        var state = if (items.isEmpty()) Player.STATE_IDLE else Player.STATE_READY
        /** State the player reaches when it is prepared. */
        var preparedState = Player.STATE_READY
        var volume = 1f
        var repeatMode = Player.REPEAT_MODE_OFF
        var pauseAtEnd = false
        private val listeners = LinkedHashSet<Player.Listener>()

        val ids get() = items.map { it.mediaId }
        val currentId get() = items[index].mediaId

        val player: ExoPlayer = mockk(relaxed = true) {
            every { applicationLooper } returns mockk<Looper> { every { thread } returns Thread.currentThread() }
            every { addListener(any()) } answers { listeners.add(firstArg()) }
            every { removeListener(any()) } answers { listeners.remove(firstArg()) }
            every { mediaItemCount } answers { this@ScriptedPlayer.items.size }
            every { getMediaItemAt(any()) } answers { this@ScriptedPlayer.items[firstArg()] }
            every { currentMediaItemIndex } answers { index }
            every { currentMediaItem } answers { this@ScriptedPlayer.items.getOrNull(index) }
            every { playbackState } answers { state }
            every { currentTracks } returns Tracks.EMPTY
            every { playbackParameters } returns PlaybackParameters.DEFAULT
            every { playWhenReady } answers { playing }
            every { playWhenReady = any() } answers { setPlaying(firstArg()) }
            every { isPlaying } answers { playing && state == Player.STATE_READY }
            every { play() } answers { setPlaying(true) }
            every { pause() } answers { setPlaying(false) }
            every { prepare() } answers { state = preparedState }
            every { stop() } answers { state = Player.STATE_IDLE }
            every { getVolume() } answers { this@ScriptedPlayer.volume }
            every { setVolume(any()) } answers { this@ScriptedPlayer.volume = firstArg() }
            every { getRepeatMode() } answers { this@ScriptedPlayer.repeatMode }
            every { setRepeatMode(any()) } answers { this@ScriptedPlayer.repeatMode = firstArg() }
            every { pauseAtEndOfMediaItems } answers { pauseAtEnd }
            every { pauseAtEndOfMediaItems = any() } answers { pauseAtEnd = firstArg() }
            every { setMediaItems(any(), any(), any()) } answers {
                edit {
                    clear()
                    addAll(firstArg<List<MediaItem>>())
                }
                index = secondArg()
            }
            every { clearMediaItems() } answers { edit { clear() } }
            every { addMediaItems(any<Int>(), any()) } answers {
                val at = firstArg<Int>()
                val added = secondArg<List<MediaItem>>().toList()
                if (at <= index) index += added.size
                edit { addAll(at, added) }
            }
        }

        fun edit(change: MutableList<MediaItem>.() -> Unit) {
            items.change()
            listeners.toList().forEach {
                it.onTimelineChanged(Timeline.EMPTY, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
            }
        }

        fun setPlaying(value: Boolean, reason: Int = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
            if (playing == value) return
            playing = value
            listeners.toList().forEach { it.onPlayWhenReadyChanged(value, reason) }
        }

        /** The current song ends with pauseAtEndOfMediaItems set. */
        fun pauseAtEndOfItem() = setPlaying(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
    }

    private lateinit var outgoing: ScriptedPlayer
    private val incoming = ScriptedPlayer(emptyList(), index = 0, playing = false)

    /** What the session was told to present, with the queue it then held. */
    private val presented = mutableListOf<Pair<Player, List<String>>>()
    private val published = mutableListOf<Player>()
    private var finished = 0

    private fun TestScope.engine(queue: List<MediaItem>, currentIndex: Int): DualPlayerEngine {
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { 10_000L + testScheduler.currentTime }
        setBuildFields("test")

        outgoing = ScriptedPlayer(queue, currentIndex, playing = true)
        val equalizer = mockk<EqualizerManager>(relaxed = true) {
            // An active effect keeps the offload watchdog out of these tests.
            every { settings } returns MutableStateFlow(
                mockk<AudioEffectsSettings>(relaxed = true) { every { anyEnabled } returns true }
            )
        }
        val engine = DualPlayerEngine(
            context = mockk(relaxed = true),
            navidromeStreamProxyProvider = mockk(),
            jellyfinStreamProxyProvider = mockk(),
            cloudOfflineRepositoryProvider = mockk(),
            equalizerManager = equalizer,
            okHttpClientProvider = mockk(),
        )
        engine.setField("playerA", outgoing.player)
        engine.setField("playerB", incoming.player)
        engine.setField("audioFocusRequest", mockk<AudioFocusRequest>())
        DualPlayerEngine::class.java.getDeclaredMethod("addMasterPlayerListeners", ExoPlayer::class.java)
            .apply { isAccessible = true }
            .invoke(engine, outgoing.player)

        engine.addTransitionDisplayPlayerListener { player ->
            presented += player to List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
        }
        engine.addPlayerSwapListener { published += it }
        engine.addTransitionFinishedListener { finished++ }
        engine.setPauseAtEndOfMediaItems(true)
        return engine
    }

    private fun DualPlayerEngine.setField(name: String, value: Any) {
        DualPlayerEngine::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)
    }

    /** Prepares the song after the current one, as TransitionController does, and starts the fade. */
    private suspend fun TestScope.startCrossfade(engine: DualPlayerEngine) {
        val target = engine.getNextTransitionTarget(outgoing.player.currentMediaItem!!, outgoing.repeatMode)!!
        engine.prepareNext(target)
        engine.performTransition(TransitionSettings(durationMs = FADE_MS))
        runCurrent()
    }

    private fun TestScope.finishFade() {
        advanceTimeBy(FADE_MS + 100L)
        runCurrent()
    }

    @AfterEach
    fun tearDown() {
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

    @Test
    fun `the incoming player holds the whole queue before the session presents it`() = runTest {
        val queue = items(548)
        val engine = engine(queue, currentIndex = 347)

        startCrossfade(engine)

        assertThat(presented).containsExactly(incoming.player to queue.map { it.mediaId })
        assertThat(incoming.currentId).isEqualTo("song-348")
        finishFade()
        assertThat(engine.masterPlayer).isSameInstanceAs(incoming.player)
        assertThat(incoming.ids).isEqualTo(queue.map { it.mediaId })
    }

    @Test
    fun `a shuffle during the crossfade keeps every song and decides the next crossfade`() = runTest {
        val queue = items(548)
        val engine = engine(queue, currentIndex = 347)
        startCrossfade(engine)

        // Same songs in another order, so only the snapshot's content tells the edit.
        val reordered = listOf(queue[348]) + (queue - queue[348]).reversed()
        incoming.index = 0
        incoming.edit { clear(); addAll(reordered) }
        finishFade()

        assertThat(incoming.ids).isEqualTo(reordered.map { it.mediaId })
        assertThat(engine.getNextTransitionTarget(incoming.items[0], Player.REPEAT_MODE_OFF)?.mediaItem?.mediaId)
            .isEqualTo("song-547")
    }

    @Test
    fun `pausing after an edit keeps the edited incoming player instead of the outgoing one`() = runTest {
        val engine = engine(items(548), currentIndex = 347)
        startCrossfade(engine)
        advanceTimeBy(500)
        incoming.edit { removeAt(400) }

        engine.cancelTransitionOnPauseOrStop()

        assertThat(engine.isTransitionRunning()).isFalse()
        assertThat(engine.masterPlayer).isSameInstanceAs(incoming.player)
        assertThat(published).containsExactly(incoming.player)
        assertThat(incoming.items).hasSize(547)
        assertThat(incoming.volume).isEqualTo(1f)
        assertThat(incoming.playing).isFalse()
        assertThat(outgoing.playing).isFalse()
        assertThat(finished).isEqualTo(1)
        // The fade loop is gone, so nothing swaps the players back or finishes twice.
        finishFade()
        assertThat(engine.masterPlayer).isSameInstanceAs(incoming.player)
        assertThat(finished).isEqualTo(1)
    }

    @Test
    fun `pausing without an edit still goes back to the outgoing song`() = runTest {
        val engine = engine(items(548), currentIndex = 347)
        startCrossfade(engine)
        advanceTimeBy(500)

        engine.cancelTransitionOnPauseOrStop()

        assertThat(engine.masterPlayer).isSameInstanceAs(outgoing.player)
        assertThat(published).containsExactly(outgoing.player)
        assertThat(outgoing.playing).isFalse()
        assertThat(outgoing.volume).isEqualTo(1f)
        assertThat(incoming.items).isEmpty()
    }

    @Test
    fun `cancelling a crossfade whose queue was edited keeps playing the incoming song`() = runTest {
        val engine = engine(items(548), currentIndex = 347)
        startCrossfade(engine)
        incoming.edit { removeAt(0) }

        engine.cancelNext()

        assertThat(engine.masterPlayer).isSameInstanceAs(incoming.player)
        assertThat(incoming.playing).isTrue()
        assertThat(incoming.items).hasSize(547)
    }

    @Test
    fun `short queues, repeat one and a queue starting over crossfade into the right entry`() = runTest {
        val short = engine(items(3), currentIndex = 2)
        short.circularQueuePlayback = true
        startCrossfade(short)
        assertThat(presented.single().second).hasSize(3)
        assertThat(incoming.currentId).isEqualTo("song-0")
        finishFade()

        presented.clear()
        incoming.edit { clear() }
        val repeating = engine(items(548), currentIndex = 347)
        outgoing.repeatMode = Player.REPEAT_MODE_ONE
        startCrossfade(repeating)
        assertThat(presented.single().second).hasSize(548)
        assertThat(incoming.currentId).isEqualTo("song-347")
        assertThat(incoming.repeatMode).isEqualTo(Player.REPEAT_MODE_ONE)
        finishFade()
    }

    @Test
    fun `an incoming player that is not a slice of the queue is never presented`() = runTest {
        val engine = engine(items(548), currentIndex = 347)
        val target = engine.getNextTransitionTarget(outgoing.items[347], Player.REPEAT_MODE_OFF)!!
        engine.prepareNext(target)
        incoming.items.removeAt(0)

        engine.performTransition(TransitionSettings(durationMs = FADE_MS))
        finishFade()

        assertThat(presented).isEmpty()
        assertThat(engine.masterPlayer).isSameInstanceAs(outgoing.player)
        assertThat(outgoing.playing).isTrue()
        assertThat(outgoing.pauseAtEnd).isFalse()
    }

    @Test
    fun `a song held at its end plays on when the crossfade fails`() = runTest {
        incoming.preparedState = Player.STATE_BUFFERING
        val engine = engine(items(10), currentIndex = 3)
        startCrossfade(engine)

        outgoing.pauseAtEndOfItem()
        assertThat(outgoing.playing).isFalse()
        advanceTimeBy(3_100)
        runCurrent()

        assertThat(presented).isEmpty()
        assertThat(outgoing.playing).isTrue()
        assertThat(outgoing.pauseAtEnd).isFalse()
    }

    @Test
    fun `a song held at its end plays on when a queue edit cancels the crossfade`() = runTest {
        incoming.preparedState = Player.STATE_BUFFERING
        val engine = engine(items(10), currentIndex = 3)
        startCrossfade(engine)
        outgoing.pauseAtEndOfItem()

        engine.cancelNext()

        assertThat(outgoing.playing).isTrue()
    }

    @Test
    fun `a pause reported only after the crossfade was called off does not stick`() = runTest {
        val engine = engine(items(10), currentIndex = 3)
        engine.cancelNext()

        outgoing.pauseAtEndOfItem()

        assertThat(outgoing.playing).isTrue()
    }

    @Test
    fun `a user pause while the song is held at its end is kept`() = runTest {
        incoming.preparedState = Player.STATE_BUFFERING
        val engine = engine(items(10), currentIndex = 3)
        startCrossfade(engine)
        outgoing.pauseAtEndOfItem()

        engine.cancelTransitionOnPauseOrStop()
        engine.setPauseAtEndOfMediaItems(false)

        assertThat(outgoing.playing).isFalse()
    }

    @Test
    fun `the end-of-track sleep timer still stops playback`() = runTest {
        val engine = engine(items(10), currentIndex = 3)
        engine.setSleepTimerHold(DualPlayerEngine.SleepTimerHold(pauseAtEndOfCurrentItem = true))
        var stoppedByTimer = 0
        engine.addPausedAtEndOfItemListener { stoppedByTimer++ }

        outgoing.pauseAtEndOfItem()
        engine.cancelNext()

        assertThat(stoppedByTimer).isEqualTo(1)
        assertThat(outgoing.playing).isFalse()
    }

    @Test
    fun `a crossfade after the song ended starts only the incoming song`() = runTest {
        incoming.preparedState = Player.STATE_BUFFERING
        val engine = engine(items(10), currentIndex = 3)
        val target = engine.getNextTransitionTarget(outgoing.items[3], Player.REPEAT_MODE_OFF)!!
        engine.prepareNext(target)
        outgoing.pauseAtEndOfItem()
        incoming.state = Player.STATE_READY

        engine.performTransition(TransitionSettings(durationMs = FADE_MS))
        runCurrent()

        assertThat(presented).hasSize(1)
        assertThat(incoming.playing).isTrue()
        assertThat(outgoing.playing).isFalse()
        finishFade()
    }

    private companion object {
        const val FADE_MS = 2_000
    }
}
