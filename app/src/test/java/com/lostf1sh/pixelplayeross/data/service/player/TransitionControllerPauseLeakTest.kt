package com.lostf1sh.pixelplayeross.data.service.player

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.MainCoroutineExtension
import com.lostf1sh.pixelplayeross.data.media.TrackBpmRepository
import com.lostf1sh.pixelplayeross.data.model.TransitionMode
import com.lostf1sh.pixelplayeross.data.model.TransitionResolution
import com.lostf1sh.pixelplayeross.data.model.TransitionSettings
import com.lostf1sh.pixelplayeross.data.model.TransitionSource
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.TransitionRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.math.roundToInt

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class TransitionControllerPauseLeakTest {

    @Test
    fun `cancelling crossfade scheduler on pause releases pauseAtEndOfMediaItems`() = runTest {
        val listenerSlot = slot<Player.Listener>()
        val currentItem = MediaItem.Builder().setMediaId("song-1").build()
        val nextItem = MediaItem.Builder().setMediaId("song-2").build()

        val masterPlayer = mockk<Player>(relaxed = true)
        every { masterPlayer.addListener(capture(listenerSlot)) } returns Unit
        every { masterPlayer.currentMediaItem } returns currentItem
        every { masterPlayer.repeatMode } returns Player.REPEAT_MODE_OFF
        every { masterPlayer.duration } returns 180_000L
        every { masterPlayer.currentPosition } returns 2_000L
        every { masterPlayer.isPlaying } returns true
        every { masterPlayer.playbackParameters } returns PlaybackParameters.DEFAULT

        val pauseFlagHistory = mutableListOf<Boolean>()
        val engine = mockk<DualPlayerEngine>(relaxed = true)
        every { engine.masterPlayer } returns masterPlayer
        every { engine.isCrossfadeSuppressed() } returns false
        every { engine.isTransitionRunning() } returns false
        every { engine.crossfadeSuppressionChanges } returns MutableStateFlow(false)
        every { engine.setPauseAtEndOfMediaItems(any()) } answers {
            pauseFlagHistory += firstArg<Boolean>()
        }
        every { engine.getNextTransitionTarget(currentItem, Player.REPEAT_MODE_OFF) } returns
            DualPlayerEngine.TransitionTarget(nextItem, 1, 2)

        val transitionRepository = mockk<TransitionRepository>(relaxed = true)
        every { transitionRepository.getGlobalSettings() } returns flowOf(
            TransitionSettings(mode = TransitionMode.OVERLAP, durationMs = 6_000)
        )
        val userPreferencesRepository = mockk<UserPreferencesRepository>(relaxed = true)
        every { userPreferencesRepository.isCrossfadeEnabledFlow } returns flowOf(true)
        every { userPreferencesRepository.smartCrossfadeEnabledFlow } returns flowOf(false)
        val trackBpmRepository = mockk<TrackBpmRepository>(relaxed = true)

        val controller = TransitionController(
            engine = engine,
            transitionRepository = transitionRepository,
            userPreferencesRepository = userPreferencesRepository,
            trackBpmRepository = trackBpmRepository,
        )
        controller.initialize()

        listenerSlot.captured.onMediaItemTransition(currentItem, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        advanceTimeBy(2_000L)
        runCurrent()

        assertThat(pauseFlagHistory.last()).isTrue()

        // Pausing cancels the scheduler job; pauseAtEndOfMediaItems must be released so
        // ExoPlayer cannot get stuck paused at the end of the track.
        every { masterPlayer.isPlaying } returns false
        listenerSlot.captured.onIsPlayingChanged(false)
        runCurrent()

        assertThat(pauseFlagHistory.last()).isFalse()
        controller.release()
    }

    @Test
    fun `crossfade slider rounding covers every integer second from 1s to 12s without skipping 8s`() {
        val steps = 10
        val start = 1000f
        val end = 12000f
        val intervals = steps + 1

        val snappedSeconds = (0..intervals).map { tick ->
            val fraction = tick.toFloat() / intervals.toFloat()
            val sliderFloat = start + (end - start) * fraction
            val snappedMs = ((sliderFloat / 1000f).roundToInt() * 1000).coerceIn(1000, 12000)
            (snappedMs / 1000f).roundToInt()
        }

        assertThat(snappedSeconds).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12).inOrder()
    }
}
