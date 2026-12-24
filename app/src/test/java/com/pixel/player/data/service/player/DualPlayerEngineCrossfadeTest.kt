package com.pixel.player.data.service.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.TransitionSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * Runs the engine's crossfade over two scripted players. The MediaSession, and so every queue
 * edit, acts on whichever player the engine presents.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class DualPlayerEngineCrossfadeTest {

    @AfterEach
    fun tearDown() = CrossfadeTestRig.tearDown()

    private fun TestScope.rig(
        queue: List<MediaItem> = songs(10),
        currentIndex: Int = 3,
        durationOf: (String) -> Long = { SONG_MS },
    ) = CrossfadeTestRig(this, queue, currentIndex, durationOf)

    @Test
    fun `the incoming player holds the whole queue before the session presents it`() = runTest {
        val queue = songs(1_748)
        val rig = rig(queue, currentIndex = 1_047)

        rig.prepareNext()
        // Already ahead of the fade, not in the frame that starts it.
        assertThat(rig.incoming.ids).isEqualTo(queue.map { it.mediaId })
        assertThat(rig.incoming.currentId).isEqualTo("song-1048")

        rig.startCrossfade(FADE_MS)
        assertThat(rig.presented).containsExactly(rig.incoming.player to queue.map { it.mediaId })
        rig.advance(FADE_MS + 100L)
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.incoming.ids).isEqualTo(queue.map { it.mediaId })
    }

    @Test
    fun `preparing the same song again keeps what was loaded`() = runTest {
        val rig = rig()
        rig.prepareNext()
        rig.advance(100)
        assertThat(rig.incoming.state).isEqualTo(Player.STATE_READY)

        rig.prepareNext()

        assertThat(rig.incoming.state).isEqualTo(Player.STATE_READY)
        assertThat(rig.incoming.currentId).isEqualTo("song-4")
    }

    @Test
    fun `a reordered queue during the crossfade is kept and decides the next one`() = runTest {
        val queue = songs(548)
        val rig = rig(queue, currentIndex = 347)
        rig.startCrossfade(FADE_MS)

        // Same songs in another order, so only the snapshot's content tells the edit.
        val reordered = listOf(queue[348]) + (queue - queue[348]).reversed()
        rig.incoming.edit { clear(); addAll(reordered) }
        rig.advance(FADE_MS + 100L)

        assertThat(rig.incoming.ids).isEqualTo(reordered.map { it.mediaId })
        val next = rig.engine.getNextTransitionTarget(rig.incoming.currentItem!!, Player.REPEAT_MODE_OFF)
        assertThat(next?.mediaItem?.mediaId).isEqualTo("song-547")
    }

    @Test
    fun `pausing during the fade stops both players and keeps the incoming song`() = runTest {
        val rig = rig()
        rig.startCrossfade(FADE_MS)
        rig.advance(500)

        rig.engine.cancelTransitionOnPauseOrStop()

        assertThat(rig.engine.isTransitionRunning()).isFalse()
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.incoming.playing).isFalse()
        assertThat(rig.incoming.volume).isEqualTo(1f)
        assertThat(rig.outgoing.playing).isFalse()
        assertThat(rig.finished).isEqualTo(1)
        // The fade loop is gone, so nothing swaps the players back or finishes twice.
        rig.advance(FADE_MS + 100L)
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.published).containsExactly(rig.incoming.player)
        assertThat(rig.finished).isEqualTo(1)
    }

    @Test
    fun `cancelling during the fade ends it with the incoming song playing`() = runTest {
        val rig = rig()
        rig.startCrossfade(FADE_MS)
        rig.incoming.edit { removeAt(0) }

        rig.engine.cancelNext()

        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.engine.presentedPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.incoming.playing).isTrue()
        assertThat(rig.incoming.items).hasSize(9)
        assertThat(rig.outgoing.playing).isFalse()
    }

    @Test
    fun `the session's player is the incoming one from the start of the fade`() = runTest {
        val rig = rig()
        assertThat(rig.engine.presentedPlayer).isSameInstanceAs(rig.outgoing.player)

        rig.startCrossfade(FADE_MS)
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.outgoing.player)
        assertThat(rig.engine.presentedPlayer).isSameInstanceAs(rig.incoming.player)

        rig.advance(FADE_MS + 100L)
        assertThat(rig.engine.presentedPlayer).isSameInstanceAs(rig.incoming.player)
    }

    @Test
    fun `a queue starting over crossfades into its first song`() = runTest {
        val rig = rig(songs(3), currentIndex = 2)
        rig.engine.circularQueuePlayback = true

        rig.startCrossfade(FADE_MS)

        assertThat(rig.presented.single().second).hasSize(3)
        assertThat(rig.incoming.currentId).isEqualTo("song-0")
    }

    @Test
    fun `repeat one crossfades into the same song`() = runTest {
        val rig = rig(songs(548), currentIndex = 347)
        rig.outgoing.repeatMode = Player.REPEAT_MODE_ONE

        rig.startCrossfade(FADE_MS)

        assertThat(rig.presented.single().second).hasSize(548)
        assertThat(rig.incoming.currentId).isEqualTo("song-347")
        assertThat(rig.incoming.repeatMode).isEqualTo(Player.REPEAT_MODE_ONE)
    }

    @Test
    fun `a shuffled player crossfades in its own order and hands that order on`() = runTest {
        val rig = rig(songs(4), currentIndex = 1)
        rig.outgoing.shuffle = true
        rig.outgoing.order = ShuffleOrder.DefaultShuffleOrder(intArrayOf(2, 1, 0, 3), 0L)

        rig.startCrossfade(FADE_MS)
        assertThat(rig.incoming.currentId).isEqualTo("song-0")
        assertThat(rig.incoming.shuffle).isTrue()
        rig.advance(FADE_MS + 100L)

        val next = rig.engine.getNextTransitionTarget(rig.incoming.currentItem!!, Player.REPEAT_MODE_OFF)
        assertThat(next?.mediaItem?.mediaId).isEqualTo("song-3")
    }

    @Test
    fun `an incoming player that is not a slice of the queue is never presented`() = runTest {
        val rig = rig(songs(548), currentIndex = 347)
        rig.prepareNext()
        rig.incoming.items.removeAt(0)

        rig.engine.performTransition(TransitionSettings(durationMs = FADE_MS))
        rig.advance(FADE_MS + 100L)

        assertThat(rig.presented).isEmpty()
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.outgoing.player)
        assertThat(rig.outgoing.playing).isTrue()
        assertThat(rig.outgoing.pauseAtEnd).isFalse()
    }

    @Test
    fun `a song held at its end plays on when the crossfade fails, and the other player stops loading`() = runTest {
        val rig = rig()
        rig.incoming.loads = false
        rig.startCrossfade(FADE_MS)

        rig.outgoing.pauseAtEndOfItem()
        assertThat(rig.outgoing.playing).isFalse()
        rig.advance(3_100)

        assertThat(rig.presented).isEmpty()
        assertThat(rig.outgoing.playing).isTrue()
        assertThat(rig.outgoing.pauseAtEnd).isFalse()
        assertThat(rig.incoming.items).isEmpty()
        assertThat(rig.incoming.state).isEqualTo(Player.STATE_IDLE)
    }

    @Test
    fun `a song held at its end plays on when a queue edit cancels the crossfade`() = runTest {
        val rig = rig()
        rig.incoming.loads = false
        rig.startCrossfade(FADE_MS)
        rig.outgoing.pauseAtEndOfItem()

        rig.engine.cancelNext()

        assertThat(rig.outgoing.playing).isTrue()
    }

    @Test
    fun `a pause reported only after the crossfade was called off does not stick`() = runTest {
        val rig = rig()
        rig.engine.cancelNext()

        rig.outgoing.pauseAtEndOfItem()

        assertThat(rig.outgoing.playing).isTrue()
    }

    @Test
    fun `a user pause while the song is held at its end is kept`() = runTest {
        val rig = rig()
        rig.incoming.loads = false
        rig.startCrossfade(FADE_MS)
        rig.outgoing.pauseAtEndOfItem()

        rig.engine.cancelTransitionOnPauseOrStop()
        rig.engine.setPauseAtEndOfMediaItems(false)

        assertThat(rig.outgoing.playing).isFalse()
    }

    @Test
    fun `a song reaching its end while a pause fades out stays paused`() = runTest {
        val rig = rig()
        rig.engine.setPauseAtEndOfMediaItems(true)
        rig.engine.onSessionFadeChanged(PlayPauseFade(toPause = true, settledVolume = 1f))

        rig.outgoing.pauseAtEndOfItem()
        rig.engine.setPauseAtEndOfMediaItems(false)

        assertThat(rig.outgoing.playing).isFalse()
    }

    @Test
    fun `the end-of-track sleep timer still stops playback`() = runTest {
        val rig = rig()
        rig.engine.setPauseAtEndOfMediaItems(true)
        rig.engine.setSleepTimerHold(DualPlayerEngine.SleepTimerHold(pauseAtEndOfCurrentItem = true))
        var stoppedByTimer = 0
        rig.engine.addPausedAtEndOfItemListener { stoppedByTimer++ }

        rig.outgoing.pauseAtEndOfItem()
        rig.engine.cancelNext()

        assertThat(stoppedByTimer).isEqualTo(1)
        assertThat(rig.outgoing.playing).isFalse()
    }

    @Test
    fun `an incoming song that loads only after the outgoing one ended starts at full volume`() = runTest {
        val rig = rig()
        rig.incoming.loads = false
        rig.startCrossfade(FADE_MS)
        rig.outgoing.pauseAtEndOfItem()
        rig.advance(500)

        rig.incoming.loads = true
        rig.advance(60)

        assertThat(rig.presented).hasSize(1)
        assertThat(rig.incoming.playing).isTrue()
        assertThat(rig.incoming.volume).isEqualTo(1f)
        assertThat(rig.outgoing.playing).isFalse()
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
    }

    @Test
    fun `the fade takes no longer than what is left of the outgoing song at its speed`() = runTest {
        val rig = rig()
        rig.outgoing.speed = 2f
        rig.outgoing.seek(3, SONG_MS - 6_000)
        rig.advance(CrossfadeTestRig.TICK_MS)

        rig.startCrossfade(fadeMs = 8_000)
        rig.advance(2_500)
        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.outgoing.player)
        rig.advance(600)

        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.incoming.volume).isEqualTo(1f)
    }

    @Test
    fun `a circular queue starts over when its last song ends before the fade does`() = runTest {
        val rig = rig(songs(3), currentIndex = 1) { if (it == "song-2") 1_000L else SONG_MS }
        rig.engine.circularQueuePlayback = true

        rig.startCrossfade(FADE_MS)
        rig.advance(FADE_MS + 200L)

        assertThat(rig.engine.masterPlayer).isSameInstanceAs(rig.incoming.player)
        assertThat(rig.incoming.currentId).isEqualTo("song-0")
        assertThat(rig.incoming.isPlaying).isTrue()
    }

    private companion object {
        const val FADE_MS = 2_000
        const val SONG_MS = 60_000L
    }
}
