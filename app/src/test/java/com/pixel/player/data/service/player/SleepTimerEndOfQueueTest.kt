package com.pixel.player.data.service.player

import androidx.media3.common.Player
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.service.SleepTimerController
import com.pixel.player.data.service.SleepTimerSession
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class SleepTimerEndOfQueueTest {

    @AfterEach
    fun tearDown() = CrossfadeTestRig.tearDown()

    @Test
    fun `the end of track timer stops a circular queue at its last song`() = runTest {
        val rig = CrossfadeTestRig(this, songs(2), currentIndex = 1, durationOf = { 1_000L })
        rig.engine.circularQueuePlayback = true
        val session = SleepTimerSession()
        val controller = SleepTimerController(
            engine = rig.engine,
            session = session,
            scope = backgroundScope,
            alarmScheduler = mockk(relaxed = true),
            sessionPlayer = { rig.outgoing.player },
            onDurationChosen = {},
            onTimerRequested = {},
            elapsedRealtime = { testScheduler.currentTime },
            wallClock = { testScheduler.currentTime },
        ).also { it.attach() }
        rig.outgoing.player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) controller.onPlaybackEnded()
            }
        })
        controller.setEndOfTrackTimer(true)

        rig.advance(2_000L)

        assertFalse(rig.outgoing.playing)
        assertEquals(1, rig.outgoing.index)
        assertNull(session.timer.value)
        controller.release()
    }
}
