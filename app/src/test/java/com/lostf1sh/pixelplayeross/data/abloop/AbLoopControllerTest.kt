package com.lostf1sh.pixelplayeross.data.abloop

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.radio.RadioStationMedia
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import org.junit.jupiter.api.Test

class AbLoopControllerTest {

    @Test
    fun `refuses to set markers on live, radio, or unseekable streams`() {
        val player = mockk<Player>(relaxed = true)
        val engine = mockk<DualPlayerEngine>(relaxed = true)
        every { engine.masterPlayer } returns player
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
