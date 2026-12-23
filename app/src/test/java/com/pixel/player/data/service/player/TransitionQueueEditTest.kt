package com.pixel.player.data.service.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.TransitionMode
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.TransitionRepository
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/** What a queue edit during a song does to the crossfade scheduled at its end. */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class TransitionQueueEditTest {

    private val playing = MediaItem.Builder().setMediaId("song-1").build()
    private val next = MediaItem.Builder().setMediaId("song-2").build()
    private val listener = slot<Player.Listener>()
    private var positionMs = 2_000L
    private var isPlaying = true

    /** Every value the pause at the end of the song was set to, in order. */
    private val pauseFlags = mutableListOf<Boolean>()

    private val player = mockk<Player>(relaxed = true) {
        every { addListener(capture(listener)) } returns Unit
        every { currentMediaItem } returns playing
        every { duration } returns DURATION_MS
        every { currentPosition } answers { positionMs }
        every { isPlaying } answers { this@TransitionQueueEditTest.isPlaying }
        every { playbackParameters } returns PlaybackParameters.DEFAULT
    }
    private val engine = mockk<DualPlayerEngine>(relaxed = true) {
        every { masterPlayer } returns player
        every { isTransitionRunning() } returns false
        every { isCrossfadeSuppressed() } returns false
        every { crossfadeSuppressionChanges } returns MutableStateFlow(false)
        every { setPauseAtEndOfMediaItems(any()) } answers { pauseFlags += firstArg<Boolean>() }
        every { cancelNext(any()) } answers { if (!firstArg<Boolean>()) pauseFlags += false }
        every { getNextTransitionTarget(any(), any()) } returns DualPlayerEngine.TransitionTarget(next, 1, 2)
    }

    /** A controller that has armed the crossfade of the playing song. */
    private fun TestScope.armedController(): TransitionController {
        val transitions = mockk<TransitionRepository>(relaxed = true) {
            every { getGlobalSettings() } returns
                flowOf(TransitionSettings(mode = TransitionMode.OVERLAP, durationMs = 6_000))
        }
        val preferences = mockk<UserPreferencesRepository>(relaxed = true) {
            every { isCrossfadeEnabledFlow } returns flowOf(true)
            every { smartCrossfadeEnabledFlow } returns flowOf(false)
        }
        return TransitionController(engine, transitions, preferences, mockk(relaxed = true)).also {
            it.initialize()
            listener.captured.onMediaItemTransition(playing, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            advanceTimeBy(2_000)
            runCurrent()
            assertThat(pauseFlags.last()).isTrue()
            pauseFlags.clear()
        }
    }

    private fun editQueue() =
        listener.captured.onTimelineChanged(Timeline.EMPTY, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)

    @Test
    fun `a queue edit keeps the pause at the end armed while the crossfade is prepared again`() = runTest {
        val controller = armedController()
        positionMs = DURATION_MS - 9_000

        editQueue()
        advanceTimeBy(2_000)
        runCurrent()

        assertThat(pauseFlags).doesNotContain(false)
        coVerify { engine.prepareNext(any<DualPlayerEngine.TransitionTarget>(), any()) }
        controller.release()
    }

    @Test
    fun `a queue edit just before the end lets the song run into the next one`() = runTest {
        val controller = armedController()
        positionMs = DURATION_MS - 1_900

        editQueue()
        advanceTimeBy(3_000)
        runCurrent()

        assertThat(pauseFlags).isNotEmpty()
        assertThat(pauseFlags).doesNotContain(true)
        controller.release()
    }

    @Test
    fun `playback stopping right after a queue edit releases the kept pause`() = runTest {
        val controller = armedController()
        positionMs = DURATION_MS - 9_000

        editQueue()
        // Before the rescheduled job has even started.
        isPlaying = false
        listener.captured.onIsPlayingChanged(false)
        runCurrent()

        assertThat(pauseFlags.last()).isFalse()
        controller.release()
    }

    @Test
    fun `an unknown duration and fast playback are taken into account`() {
        assertThat(hasTimeToRescheduleTransition(C.TIME_UNSET, 0L, 1f)).isTrue()
        assertThat(hasTimeToRescheduleTransition(100_000L, 97_000L, 1f)).isTrue()
        assertThat(hasTimeToRescheduleTransition(100_000L, 97_000L, 2f)).isFalse()
    }

    private companion object {
        const val DURATION_MS = 180_000L
    }
}
