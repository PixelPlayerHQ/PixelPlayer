package com.pixel.player.data.service.player

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.service.player.DualPlayerEngine.SleepTimerHold
import io.mockk.every
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** What has to hold while the playback thread and the CPU may sleep through a song. */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class DualPlayerEngineOffloadTest {

    @AfterEach
    fun tearDown() = CrossfadeTestRig.tearDown()

    private fun TestScope.offloadedRig(sleeping: Boolean = true): CrossfadeTestRig {
        val rig = CrossfadeTestRig(this, songs(2), currentIndex = 0, durationOf = { 60_000L }, effectOn = false)
        var parameters = TrackSelectionParameters.DEFAULT.buildUpon()
            .setAudioOffloadPreferences(audioOffloadPreferences(enabled = true, timeStretched = false))
            .build()
        every { rig.outgoing.player.trackSelectionParameters } answers { parameters }
        every { rig.outgoing.player.trackSelectionParameters = any() } answers { parameters = firstArg() }
        every { rig.outgoing.player.isSleepingForOffload } returns sleeping
        rig.advance(20_000)
        return rig
    }

    @Test
    fun `a crossfade and an A-B loop end offload, and a sleeping player goes on from where the song is`() = runTest {
        // Both wait on a clock that stops while the CPU sleeps through an offloaded song.
        val changes = listOf<(DualPlayerEngine) -> Unit>(
            { it.setCrossfadeEnabled(true) },
            { it.setAbLoopActive(true) }
        )
        for (change in changes) {
            val rig = offloadedRig()

            change(rig.engine)

            verifyOrder {
                rig.outgoing.player.trackSelectionParameters = any()
                rig.outgoing.player.seekTo(20_000L)
            }
        }
    }

    @Test
    fun `a speed the hardware may refuse goes on from where the song is`() = runTest {
        val rig = offloadedRig()

        rig.engine.onPlaybackParametersRequested(PlaybackParameters(1.5f))
        rig.advance(100)

        verify(exactly = 1) { rig.outgoing.player.seekTo(20_000L) }
    }

    @Test
    fun `an awake player and unchanged preferences are not sought`() = runTest {
        val awake = offloadedRig(sleeping = false)
        awake.engine.setCrossfadeEnabled(true)
        verify(exactly = 0) { awake.outgoing.player.seekTo(any<Long>()) }

        val unchanged = offloadedRig()
        unchanged.engine.setCrossfadeEnabled(true)
        unchanged.engine.setAbLoopActive(true)
        verify(exactly = 1) { unchanged.outgoing.player.seekTo(any<Long>()) }
    }

    @Test
    fun `the CPU stays awake until the pause of the sleep timer has faded out`() = runTest {
        val rig = offloadedRig()
        rig.engine.setSleepTimerHold(SleepTimerHold(keepCpuAwake = true))
        verify(exactly = 1) { rig.wakeLock.acquire(any()) }

        rig.engine.onSessionFadeChanged(PlayPauseFade(toPause = true, settledVolume = 1f))
        rig.engine.setSleepTimerHold(SleepTimerHold())
        verify(exactly = 0) { rig.wakeLock.release() }

        rig.outgoing.setPlaying(false)
        rig.engine.onSessionFadeChanged(null)
        verify(exactly = 1) { rig.wakeLock.release() }
    }

    @Test
    fun `a queue that ended before the sleep timer lets the CPU sleep`() = runTest {
        val rig = offloadedRig()
        rig.outgoing.seek(1, 0L)
        rig.advance(CrossfadeTestRig.TICK_MS)
        rig.engine.setSleepTimerHold(SleepTimerHold(keepCpuAwake = true))
        verify(exactly = 0) { rig.wakeLock.release() }

        rig.advance(61_000)

        assert(rig.outgoing.state == Player.STATE_ENDED && rig.outgoing.playing)
        verify(exactly = 1) { rig.wakeLock.release() }
    }
}
