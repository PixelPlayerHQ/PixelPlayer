package com.pixel.player.data.keepplaying

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.player.DualPlayerEngine
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KeepPlayingControllerTest {

    private var queue = emptyList<String>()
    private var currentIndex = 0

    private class QueueTimeline(private val size: Int) : Timeline() {
        override fun getWindowCount() = size
        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long) = window
        override fun getPeriodCount() = size
        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean) = period
        override fun getIndexOfPeriod(uid: Any) = uid as Int
        override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex
    }

    private val player = mockk<Player>(relaxed = true) {
        every { mediaItemCount } answers { queue.size }
        every { getMediaItemAt(any()) } answers { MediaItem.Builder().setMediaId(queue[firstArg()]).build() }
        every { currentTimeline } answers { QueueTimeline(queue.size) }
        every { currentMediaItemIndex } answers { currentIndex }
        every { repeatMode } returns Player.REPEAT_MODE_OFF
        every { shuffleModeEnabled } returns false
    }
    private val engine = mockk<DualPlayerEngine>(relaxed = true) {
        every { masterPlayer } returns player
        every { isTransitionRunning() } returns false
        every { circularQueuePlayback } returns false
    }
    private val songSource = mockk<KeepPlayingEngine> {
        coEvery { continuationFor(any(), any(), any()) } returns emptyList()
    }

    /** A radio started from "seed", with Keep playing off. */
    private fun TestScope.radio(): KeepPlayingController {
        val preferences = mockk<UserPreferencesRepository> {
            every { keepPlayingSimilarSongsFlow } returns flowOf(false)
        }
        return KeepPlayingController(songSource, preferences).also { controller ->
            controller.attach(engine, this)
            controller.beginRadio("seed")
            play(controller, listOf("seed"), 0)
            coVerify(exactly = 1) { songSource.continuationFor(listOf("seed"), any(), any()) }
        }
    }

    private fun TestScope.play(controller: KeepPlayingController, ids: List<String>, index: Int) {
        queue = ids
        currentIndex = index
        controller.onPlaybackChanged()
        advanceUntilIdle()
    }

    @Test
    fun `a radio keeps getting songs after shuffle moves its seed away from the front`() = runTest {
        val controller = radio()

        play(controller, listOf("third", "seed", "second"), index = 2)

        coVerify(exactly = 1) { songSource.continuationFor(listOf("third", "seed", "second"), any(), any()) }
    }

    @Test
    fun `a new queue ends the radio even when a later queue holds its seed again`() = runTest {
        val controller = radio()

        play(controller, listOf("album-1", "album-2"), index = 1)
        play(controller, listOf("seed", "album-3"), index = 1)

        coVerify(exactly = 1) { songSource.continuationFor(any(), any(), any()) }
    }

    @Test
    fun `the queue playing before the radio does not count as the radio`() = runTest {
        val preferences = mockk<UserPreferencesRepository> {
            every { keepPlayingSimilarSongsFlow } returns flowOf(false)
        }
        val controller = KeepPlayingController(songSource, preferences)
        controller.attach(engine, this)
        controller.beginRadio("seed")

        play(controller, listOf("album-1", "seed"), index = 1)
        coVerify(exactly = 0) { songSource.continuationFor(any(), any(), any()) }

        play(controller, listOf("seed"), index = 0)
        coVerify(exactly = 1) { songSource.continuationFor(any(), any(), any()) }
    }
}
