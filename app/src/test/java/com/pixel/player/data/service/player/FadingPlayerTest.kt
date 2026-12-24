package com.pixel.player.data.service.player

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * The play/pause fades ramp the engine player's own volume, so a fade cut short by another
 * play or pause must not leave that volume at a mid-ramp level: playback would go on silent.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FadingPlayerTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class InnerState(
        var volume: Float,
        var isPlaying: Boolean,
        var playWhenReady: Boolean = isPlaying,
        var stopped: Boolean = false,
    )

    private fun innerPlayer(state: InnerState): Player =
        mockk<Player>(relaxed = true).also { player ->
            every { player.volume } answers { state.volume }
            every { player.setVolume(any()) } answers { state.volume = firstArg() }
            every { player.isPlaying } answers { state.isPlaying }
            every { player.playWhenReady } answers { state.playWhenReady }
            every { player.setPlayWhenReady(any()) } answers {
                state.playWhenReady = firstArg()
                if (!state.playWhenReady) state.isPlaying = false
            }
            every { player.pause() } answers {
                state.isPlaying = false
                state.playWhenReady = false
            }
            every { player.stop() } answers {
                state.isPlaying = false
                state.playWhenReady = false
                state.stopped = true
            }
        }

    @Test
    fun `pause once the play fade is audible ramps down from there and keeps the full volume`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 0.8f, isPlaying = false)
            val player = FadingPlayer(innerPlayer(state), TestScope(dispatcher))

            player.play()
            advanceTimeBy(200)
            state.isPlaying = true
            val partialVolume = state.volume
            assertTrue(partialVolume > 0f && partialVolume < 0.8f)

            player.pause()
            runCurrent()
            // The ramp down starts below the partial level instead of jumping up first.
            assertTrue(state.volume <= partialVolume)

            advanceUntilIdle()
            assertFalse(state.isPlaying)
            assertEquals(0.8f, state.volume)

            player.play()
            advanceUntilIdle()
            assertEquals(0.8f, state.volume)
        }

    @Test
    fun `second play while the player is still buffering keeps the full volume`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 1f, isPlaying = false)
            val player = FadingPlayer(innerPlayer(state), TestScope(dispatcher))

            player.play()
            player.play()
            advanceUntilIdle()

            assertEquals(1f, state.volume)
        }

    @Test
    fun `pause while the play fade is still buffering puts the volume back`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 0.7f, isPlaying = false)
            val player = FadingPlayer(innerPlayer(state), TestScope(dispatcher))

            player.play()
            player.pause()
            advanceUntilIdle()
            assertEquals(0.7f, state.volume)

            player.play()
            advanceUntilIdle()
            assertEquals(0.7f, state.volume)
        }

    @Test
    fun `volume set during the play fade is where the fade ends`() = runTest(dispatcher) {
        val state = InnerState(volume = 1f, isPlaying = false)
        val player = FadingPlayer(innerPlayer(state), TestScope(dispatcher))

        player.play()
        advanceTimeBy(100)
        player.volume = 0.4f
        advanceUntilIdle()

        assertEquals(0.4f, state.volume)
    }

    @Test
    fun `play during the pause fade puts the volume back`() = runTest(dispatcher) {
        val state = InnerState(volume = 1f, isPlaying = true)
        val player = FadingPlayer(innerPlayer(state), TestScope(dispatcher))

        player.pause()
        advanceTimeBy(250)
        player.play()
        advanceUntilIdle()

        assertEquals(1f, state.volume)
    }

    @Test
    fun `pause is reported when its fade starts, before the engine player stops`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 1f, isPlaying = true)
            val inner = innerPlayer(state)
            val player = FadingPlayer(inner, TestScope(dispatcher))
            val listener = mockk<Player.Listener>(relaxed = true)
            player.addListener(listener)

            player.pause()
            runCurrent()

            assertFalse(player.isPlaying)
            assertFalse(player.playWhenReady)
            assertTrue(state.isPlaying)
            verify(exactly = 1) {
                listener.onPlayWhenReadyChanged(
                    false,
                    Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
                )
            }
            verify(exactly = 1) { listener.onIsPlayingChanged(false) }
            verify(exactly = 0) { inner.pause() }

            advanceUntilIdle()

            verify(exactly = 1) { inner.pause() }
            assertFalse(player.isPlaying)
            // The end of the fade changes nothing a listener has not already been told.
            verify(exactly = 1) { listener.onIsPlayingChanged(any()) }
            verify(exactly = 1) { listener.onPlayWhenReadyChanged(any(), any()) }
        }

    @Test
    fun `play during the pause fade reports playing again and never pauses the engine player`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 1f, isPlaying = true)
            val inner = innerPlayer(state)
            val player = FadingPlayer(inner, TestScope(dispatcher))
            val listener = mockk<Player.Listener>(relaxed = true)
            player.addListener(listener)

            player.pause()
            advanceTimeBy(250)
            player.play()

            assertTrue(player.isPlaying)
            assertTrue(player.playWhenReady)
            verify(exactly = 1) {
                listener.onPlayWhenReadyChanged(
                    true,
                    Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
                )
            }
            verify(exactly = 1) { listener.onIsPlayingChanged(true) }

            advanceUntilIdle()

            verify(exactly = 0) { inner.pause() }
            assertEquals(1f, state.volume)
        }

    @Test
    fun `setting play when ready during the pause fade resumes instead of letting it pause`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 1f, isPlaying = true)
            val inner = innerPlayer(state)
            val player = FadingPlayer(inner, TestScope(dispatcher))

            player.pause()
            advanceTimeBy(250)
            player.playWhenReady = true
            advanceUntilIdle()

            assertTrue(player.isPlaying)
            verify(exactly = 0) { inner.pause() }
            assertEquals(1f, state.volume)
        }

    @Test
    fun `second pause during the pause fade keeps ramping down and is reported once`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 1f, isPlaying = true)
            val inner = innerPlayer(state)
            val player = FadingPlayer(inner, TestScope(dispatcher))
            val listener = mockk<Player.Listener>(relaxed = true)
            player.addListener(listener)

            player.pause()
            advanceTimeBy(250)
            val midFadeVolume = state.volume
            player.pause()
            runCurrent()

            // Still fading rather than cut off, and not back up to full volume.
            assertTrue(state.isPlaying)
            assertTrue(state.volume > 0f && state.volume <= midFadeVolume)
            verify(exactly = 0) { inner.pause() }

            advanceUntilIdle()

            verify(exactly = 1) { inner.pause() }
            verify(exactly = 1) { listener.onIsPlayingChanged(false) }
            assertEquals(1f, state.volume)
        }

    @Test
    fun `pause stop and clearing play when ready warn the engine first`() = runTest(dispatcher) {
        // During a crossfade the session presents only one engine player; the warning is
        // what lets the engine cancel the transition and silence the other one. It must
        // run before the fade captures the volume, so a volume the cancellation restores
        // is the one the fade ramps down from and returns to.
        val state = InnerState(volume = 0.3f, isPlaying = true)
        var warnings = 0
        val player = FadingPlayer(
            innerPlayer(state),
            TestScope(dispatcher),
            onPauseOrStopRequested = {
                warnings++
                state.volume = 0.8f
            }
        )

        player.play()
        player.playWhenReady = true
        assertEquals(0, warnings)

        player.pause()
        assertEquals(1, warnings)
        advanceUntilIdle()
        assertFalse(state.isPlaying)
        assertEquals(0.8f, state.volume)

        player.playWhenReady = false
        assertEquals(2, warnings)
        assertFalse(state.playWhenReady)

        player.stop()
        assertEquals(3, warnings)
        assertTrue(state.stopped)
    }

    @Test
    fun `stop during the pause fade restores the volume and never pauses after`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 1f, isPlaying = true)
            val inner = innerPlayer(state)
            val player = FadingPlayer(inner, TestScope(dispatcher))

            player.pause()
            advanceTimeBy(250)
            assertTrue(state.volume < 1f)

            player.stop()
            assertTrue(state.stopped)
            assertEquals(1f, state.volume)

            advanceUntilIdle()
            verify(exactly = 0) { inner.pause() }
            assertEquals(1f, state.volume)
        }

    @Test
    fun `play with the fade disabled starts at full volume at once`() = runTest(dispatcher) {
        val state = InnerState(volume = 0.8f, isPlaying = false)
        val inner = innerPlayer(state)
        val player = FadingPlayer(inner, TestScope(dispatcher), fadeDurationMsProvider = { 0 })

        player.play()

        // No dip to silence and no ramp: the engine player keeps its settled volume.
        assertEquals(0.8f, state.volume)
        verify(exactly = 1) { inner.play() }
        advanceUntilIdle()
        assertEquals(0.8f, state.volume)
    }

    @Test
    fun `pause with the fade disabled stops the engine player at once`() = runTest(dispatcher) {
        val state = InnerState(volume = 0.8f, isPlaying = true)
        val inner = innerPlayer(state)
        val player = FadingPlayer(inner, TestScope(dispatcher), fadeDurationMsProvider = { 0 })
        val listener = mockk<Player.Listener>(relaxed = true)
        player.addListener(listener)

        player.pause()

        assertFalse(state.isPlaying)
        assertFalse(player.isPlaying)
        assertFalse(player.playWhenReady)
        assertEquals(0.8f, state.volume)
        verify(exactly = 1) { inner.pause() }
        // Nothing is reported synthetically: the engine player emits the pause itself.
        verify(exactly = 0) { listener.onIsPlayingChanged(any()) }
        verify(exactly = 0) { listener.onPlayWhenReadyChanged(any(), any()) }

        advanceUntilIdle()
        assertEquals(0.8f, state.volume)
    }

    @Test
    fun `play fade runs for the configured duration`() = runTest(dispatcher) {
        val state = InnerState(volume = 1f, isPlaying = false)
        val player = FadingPlayer(
            innerPlayer(state),
            TestScope(dispatcher),
            fadeDurationMsProvider = { 1000 }
        )

        player.play()
        advanceTimeBy(500)
        // Halfway through a one-second fade the volume is still on its way up; the old
        // fixed half-second fade would already have finished.
        assertTrue(state.volume > 0f && state.volume < 1f)

        advanceUntilIdle()
        assertEquals(1f, state.volume)
    }

    @Test
    fun `disabling the fade mid pause fade makes the next pause cut at once`() =
        runTest(dispatcher) {
            var fadeDurationMs = 500
            val state = InnerState(volume = 1f, isPlaying = true)
            val player = FadingPlayer(
                innerPlayer(state),
                TestScope(dispatcher),
                fadeDurationMsProvider = { fadeDurationMs }
            )

            player.pause()
            advanceTimeBy(250)
            assertTrue(state.isPlaying)
            assertTrue(state.volume < 1f)

            fadeDurationMs = 0
            player.pause()

            assertFalse(state.isPlaying)
            assertEquals(1f, state.volume)
            advanceUntilIdle()
            assertEquals(1f, state.volume)
        }

    @Test
    fun `removed listener is not told about a pause fade`() = runTest(dispatcher) {
        val state = InnerState(volume = 1f, isPlaying = true)
        val player = FadingPlayer(innerPlayer(state), TestScope(dispatcher))
        val listener = mockk<Player.Listener>(relaxed = true)
        player.addListener(listener)
        player.removeListener(listener)

        player.pause()
        advanceUntilIdle()

        verify(exactly = 0) { listener.onIsPlayingChanged(any()) }
    }

    @Test
    fun `a ramp is announced before its first volume step and until after its last one`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 0.8f, isPlaying = true)
            val inner = innerPlayer(state)
            var fade: PlayPauseFade? = null
            // Volumes that would be taken for the user's choice.
            val chosenVolumes = mutableListOf<Float>()
            every { inner.setVolume(any()) } answers {
                state.volume = firstArg()
                if (fade == null) chosenVolumes += state.volume
            }
            val player = FadingPlayer(inner, TestScope(dispatcher), onFadeChanged = { fade = it })

            player.pause()
            assertEquals(PlayPauseFade(toPause = true, settledVolume = 0.8f), fade)
            advanceUntilIdle()
            assertEquals(null, fade)

            player.play()
            assertEquals(PlayPauseFade(toPause = false, settledVolume = 0.8f), fade)
            assertEquals(0.8f, player.volume)
            advanceUntilIdle()

            assertEquals(null, fade)
            assertEquals(0.8f, state.volume)
            assertTrue(chosenVolumes.isEmpty())
        }

    @Test
    fun `play while playback is already requested leaves the volume alone`() = runTest(dispatcher) {
        // Buffering after a skip during a crossfade, whose fade owns the volume right now.
        val state = InnerState(volume = 0.3f, isPlaying = false, playWhenReady = true)
        val player = FadingPlayer(innerPlayer(state), TestScope(dispatcher))

        player.play()
        assertEquals(0.3f, state.volume)
        state.volume = 1f
        advanceUntilIdle()

        assertEquals(1f, state.volume)
    }

    @Test
    fun `an abandoned fade no longer touches the player`() = runTest(dispatcher) {
        val state = InnerState(volume = 1f, isPlaying = true)
        val inner = innerPlayer(state)
        val player = FadingPlayer(inner, TestScope(dispatcher))

        player.pause()
        advanceTimeBy(250)
        val volume = state.volume
        player.abandonFade()
        advanceUntilIdle()

        assertEquals(volume, state.volume)
        verify(exactly = 0) { inner.pause() }
    }

    @Test
    fun `a speed is announced before the inner player gets it`() = runTest(dispatcher) {
        val events = mutableListOf<String>()
        val inner = innerPlayer(InnerState(volume = 1f, isPlaying = true))
        every { inner.playbackParameters } returns PlaybackParameters.DEFAULT
        every { inner.setPlaybackParameters(any()) } answers { events += "set ${firstArg<PlaybackParameters>().speed}" }
        val player = FadingPlayer(
            inner,
            TestScope(dispatcher),
            onPlaybackParametersRequested = { events += "announce ${it.speed}" }
        )

        player.setPlaybackSpeed(1.5f)
        player.playbackParameters = PlaybackParameters(2f)

        assertEquals(listOf("announce 1.5", "set 1.5", "announce 2.0", "set 2.0"), events)
    }

    @Test
    fun `stop without a fade keeps the volume the engine set on the inner player`() =
        runTest(dispatcher) {
            val state = InnerState(volume = 1f, isPlaying = true)
            val player = FadingPlayer(innerPlayer(state), TestScope(dispatcher))

            // A crossfade writes directly to the inner player, bypassing the wrapper.
            state.volume = 0.4f
            player.stop()
            advanceUntilIdle()

            assertTrue(state.stopped)
            assertEquals(0.4f, state.volume)
        }
}
