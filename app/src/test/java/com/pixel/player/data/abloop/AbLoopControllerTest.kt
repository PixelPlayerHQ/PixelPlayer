package com.pixel.player.data.abloop

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.service.player.DualPlayerEngine
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import org.junit.jupiter.api.Test

class AbLoopControllerTest {

    /** A playing song looped from 10 to 20 s, on a player that buffers after each seek. */
    private class LoopedSong(leavesOffloadAtB: Boolean = false) {
        var positionMs = 0L
        private var playbackState = Player.STATE_READY
        private var playWhenReady = true
        private val isPlaying get() = playWhenReady && playbackState == Player.STATE_READY
        private val listener = slot<Player.Listener>()
        private val scheduled = mutableListOf<Runnable>()

        /** Whether each seek event was the loop's own, as other listeners learn it. */
        val loopSeeks = mutableListOf<Boolean>()
        var interruptions = 0

        private val player = mockk<Player>(relaxed = true).also { player ->
            every { player.addListener(capture(listener)) } just runs
            every { player.currentMediaItem } returns MediaItem.Builder().setMediaId("track-1").build()
            every { player.isCurrentMediaItemSeekable } returns true
            every { player.isCurrentMediaItemLive } returns false
            every { player.duration } returns 60_000L
            every { player.playbackParameters } returns PlaybackParameters.DEFAULT
            every { player.currentPosition } answers { positionMs }
            every { player.isPlaying } answers { isPlaying }
            every { player.playWhenReady } answers { playWhenReady }
            every { player.playbackState } answers { playbackState }
            every { player.seekTo(any<Long>()) } answers { seekTo(firstArg()) }
        }
        val controller = AbLoopController(
            engine = mockk<DualPlayerEngine>(relaxed = true).also { engine ->
                every { engine.masterPlayer } returns player
                every { engine.presentedPlayer } returns player
                // The song has moved on a little since B was marked.
                if (leavesOffloadAtB) every { engine.setAbLoopActive(true) } answers { seekTo(positionMs + 5) }
            },
            scheduleDelayed = { _, runnable -> scheduled += runnable },
            cancelScheduled = { scheduled.remove(it) },
        )

        init {
            controller.attach(onRestartInterrupted = { interruptions++ })
            positionMs = 10_000L
            controller.markA()
            positionMs = 20_000L
            controller.markB()
            finishBuffering()
            loopSeeks.clear()
        }

        fun seekTo(targetMs: Long) {
            val wasPlaying = isPlaying
            playbackState = Player.STATE_BUFFERING
            moveTo(targetMs, Player.DISCONTINUITY_REASON_SEEK)
            if (wasPlaying) listener.captured.onIsPlayingChanged(false)
        }

        fun repeatFromStart() = moveTo(0L, Player.DISCONTINUITY_REASON_AUTO_TRANSITION)

        private fun moveTo(targetMs: Long, reason: Int) {
            val from = positionInfo(positionMs)
            val to = positionInfo(targetMs)
            positionMs = targetMs
            if (reason == Player.DISCONTINUITY_REASON_SEEK) loopSeeks += controller.isLoopSeek(from, to)
            listener.captured.onPositionDiscontinuity(from, to, reason)
        }

        /** Plays on to [targetMs] and runs the check that is due there, if any. */
        fun playTo(targetMs: Long) {
            positionMs = targetMs
            scheduled.removeLastOrNull()?.run()
            finishEvents()
        }

        fun finishBuffering() {
            playbackState = Player.STATE_READY
            if (isPlaying) listener.captured.onIsPlayingChanged(true)
            finishEvents()
        }

        fun pause() {
            playWhenReady = false
            finishEvents()
        }

        fun finishEvents() = listener.captured.onEvents(player, mockk())

        private fun positionInfo(positionMs: Long) =
            Player.PositionInfo(null, 0, null, null, 0, positionMs, positionMs, -1, -1)
    }

    @Test
    fun `a repeated song loops again after a seek past B`() {
        val song = LoopedSong()
        song.seekTo(40_000L)
        song.finishBuffering()
        song.playTo(50_000L)
        assertThat(song.positionMs).isEqualTo(50_000L)

        song.repeatFromStart()
        song.playTo(20_000L)

        assertThat(song.positionMs).isEqualTo(10_000L)
    }

    @Test
    fun `marking B jumps back to A although leaving audio offload seeks just past it`() {
        val song = LoopedSong(leavesOffloadAtB = true)

        assertThat(song.positionMs).isEqualTo(10_000L)
    }

    @Test
    fun `the loop's own jump counts as one play until playback goes on`() {
        val song = LoopedSong()

        song.playTo(20_000L)
        assertThat(song.loopSeeks).containsExactly(true)
        assertThat(song.controller.isRestarting).isTrue()

        song.finishBuffering()
        assertThat(song.controller.isRestarting).isFalse()
        assertThat(song.interruptions).isEqualTo(0)
    }

    @Test
    fun `a pause while the loop buffers at A is passed on`() {
        val song = LoopedSong()
        song.playTo(20_000L)

        song.pause()

        assertThat(song.controller.isRestarting).isFalse()
        assertThat(song.interruptions).isEqualTo(1)
    }

    @Test
    fun `a seek by the user while the loop buffers at A is not the loop's`() {
        val song = LoopedSong()
        song.playTo(20_000L)

        song.seekTo(15_000L)

        assertThat(song.loopSeeks).containsExactly(true, false).inOrder()
        assertThat(song.controller.isRestarting).isFalse()

        // Pausing before the player is ready again raises no other sign that it stopped.
        song.finishEvents()
        song.pause()
        assertThat(song.interruptions).isEqualTo(1)
    }

    @Test
    fun `refuses to set markers on live, radio, or unseekable streams`() {
        val player = mockk<Player>(relaxed = true)
        val engine = mockk<DualPlayerEngine>(relaxed = true)
        every { engine.masterPlayer } returns player
        every { engine.presentedPlayer } returns player
        val controller = AbLoopController(engine, scheduleDelayed = { _, _ -> }, cancelScheduled = {})
        controller.attach()

        // Radio station
        every { player.currentMediaItem } returns MediaItem.Builder().setMediaId(RadioStationMedia.mediaId("st-1")).build()
        every { player.isCurrentMediaItemSeekable } returns true
        every { player.isCurrentMediaItemLive } returns false
        assertThat(controller.markA()).isFalse()
        assertThat(controller.markers.value).isNull()

        // Live stream
        every { player.currentMediaItem } returns MediaItem.Builder().setMediaId("track-1").build()
        every { player.isCurrentMediaItemLive } returns true
        assertThat(controller.markA()).isFalse()

        // Unseekable stream
        every { player.isCurrentMediaItemLive } returns false
        every { player.isCurrentMediaItemSeekable } returns false
        assertThat(controller.markA()).isFalse()
    }

    @Test
    fun `guards against synchronous seek recursion and clears stuck loops`() {
        val player = mockk<Player>(relaxed = true)
        val engine = mockk<DualPlayerEngine>(relaxed = true)
        val listenerSlot = slot<Player.Listener>()
        val scheduled = mutableListOf<Runnable>()

        every { engine.masterPlayer } returns player
        every { engine.presentedPlayer } returns player
        every { player.addListener(capture(listenerSlot)) } just runs
        every { player.currentMediaItem } returns MediaItem.Builder().setMediaId("track-1").build()
        every { player.isCurrentMediaItemSeekable } returns true
        every { player.isCurrentMediaItemLive } returns false
        every { player.isPlaying } returns true
        every { player.duration } returns 60_000L
        every { player.playbackParameters } returns PlaybackParameters.DEFAULT

        var positionMs = 10_000L
        every { player.currentPosition } answers { positionMs }

        // Simulate a stubborn/coarse stream where seekTo synchronously fires onPositionDiscontinuity
        // without moving position before B.
        var seekCalls = 0
        every { player.seekTo(any<Long>()) } answers {
            seekCalls++
            val pos = Player.PositionInfo(null, 0, null, null, 0, positionMs, positionMs, -1, -1)
            listenerSlot.captured.onPositionDiscontinuity(pos, pos, Player.DISCONTINUITY_REASON_SEEK)
        }

        val controller = AbLoopController(
            engine = engine,
            scheduleDelayed = { _, runnable -> scheduled += runnable },
            cancelScheduled = { scheduled.remove(it) },
        )
        controller.attach()

        assertThat(controller.markA()).isTrue()
        positionMs = 20_000L
        assertThat(controller.markB()).isTrue()

        // Run scheduled retries until the stuck loop auto-clears (must never StackOverflow).
        var guard = 0
        while (scheduled.isNotEmpty() && guard++ < 10) {
            scheduled.removeAt(0).run()
        }

        assertThat(seekCalls).isEqualTo(3)
        assertThat(controller.markers.value).isNull()
    }
}
