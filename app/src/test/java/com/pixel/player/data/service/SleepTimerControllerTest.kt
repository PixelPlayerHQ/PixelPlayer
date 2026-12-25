package com.pixel.player.data.service

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.pixel.player.data.service.SleepTimerSession.Event
import com.pixel.player.data.service.SleepTimerSession.Timer
import com.pixel.player.data.service.player.DualPlayerEngine
import com.pixel.player.data.service.player.DualPlayerEngine.SleepTimerHold
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerControllerTest {

    private class FakeAlarmScheduler : SleepTimerAlarmScheduler {
        val scheduledAt = mutableListOf<Long>()
        var cancelCount = 0

        override fun schedule(triggerAtMillis: Long) {
            scheduledAt += triggerAtMillis
        }

        override fun cancel() {
            cancelCount++
        }
    }

    private lateinit var player: Player
    private lateinit var engine: DualPlayerEngine
    private lateinit var session: SleepTimerSession
    private lateinit var alarmScheduler: FakeAlarmScheduler
    private val holds = mutableListOf<SleepTimerHold>()
    private val chosenDurations = mutableListOf<Int>()
    private val requests = mutableListOf<SleepTimerRequest>()
    private val pausedAtEndListener = slot<() -> Unit>()

    /** Extra elapsed time the CPU spent asleep, on top of the scheduler's virtual clock. */
    private var sleptMillis = 0L

    private fun mediaItem(id: String): MediaItem = MediaItem.Builder().setMediaId(id).build()

    @BeforeEach
    fun setUp() {
        player = mockk(relaxed = true)
        engine = mockk(relaxed = true)
        session = SleepTimerSession()
        alarmScheduler = FakeAlarmScheduler()
        holds.clear()
        chosenDurations.clear()
        requests.clear()
        sleptMillis = 0L
        every { engine.setSleepTimerHold(capture(holds)) } just runs
        every { engine.addPausedAtEndOfItemListener(capture(pausedAtEndListener)) } just runs
    }

    private fun TestScope.controller(scope: CoroutineScope = backgroundScope): SleepTimerController =
        SleepTimerController(
            engine = engine,
            session = session,
            scope = scope,
            alarmScheduler = alarmScheduler,
            sessionPlayer = { player },
            onDurationChosen = { chosenDurations += it },
            onTimerRequested = { requests += it },
            elapsedRealtime = { testScheduler.currentTime + sleptMillis },
            wallClock = { WALL_NOW },
        ).also { it.attach() }

    private fun TestScope.collectEvents(): List<Event> {
        val events = mutableListOf<Event>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { session.events.toList(events) }
        return events
    }

    @Nested
    inner class DurationTimer {

        @Test
        fun `pauses when the countdown ends and schedules a backstop alarm`() = runTest {
            val controller = controller()

            controller.setDurationTimer(1)

            assertEquals(listOf(WALL_NOW + 60_000L), alarmScheduler.scheduledAt)
            assertEquals(Timer.Duration(WALL_NOW + 60_000L, totalMillis = 60_000L), session.timer.value)
            assertEquals(listOf(1), chosenDurations)
            assertTrue(holds.last().keepCpuAwake)

            advanceTimeBy(59_999L)
            runCurrent()
            verify(exactly = 0) { player.pause() }

            advanceTimeBy(2L)
            runCurrent()
            verify(exactly = 1) { player.pause() }
            assertNull(session.timer.value)
            assertEquals(SleepTimerHold(), holds.last())
        }

        @Test
        fun `the CPU is kept awake until the pause at the end has begun`() = runTest {
            val controller = controller()
            controller.setDurationTimer(1)
            var heldWhenPaused = false
            every { player.pause() } answers { heldWhenPaused = holds.last().keepCpuAwake }

            controller.onDurationExpired()

            assertTrue(heldWhenPaused)
            assertEquals(SleepTimerHold(), holds.last())
        }

        @Test
        fun `a start from the tile waits for the music when nothing plays and else counts at once`() = runTest {
            every { player.mediaItemCount } returns 3
            every { player.playbackState } returns Player.STATE_READY
            every { player.playWhenReady } returns false
            val controller = controller()

            controller.handleCommand(SleepTimerCommands.ACTION_START, minutes = 30)

            // A countdown would be lost with the service.
            assertNull(session.timer.value)
            assertEquals(listOf(SleepTimerRequest.of(30, WALL_NOW)), requests)

            every { player.playWhenReady } returns true
            every { player.playbackState } returns Player.STATE_ENDED
            controller.handleCommand(SleepTimerCommands.ACTION_START, minutes = 30)
            assertNull(session.timer.value)

            requests.clear()
            every { player.playbackState } returns Player.STATE_BUFFERING
            controller.handleCommand(SleepTimerCommands.ACTION_START, minutes = 30)
            assertEquals(Timer.Duration(WALL_NOW + 1_800_000L, totalMillis = 1_800_000L), session.timer.value)
            assertTrue(requests.isEmpty())
        }

        @Test
        fun `counts time the CPU spent asleep`() = runTest {
            val controller = controller()
            controller.setDurationTimer(30)
            runCurrent()

            // The device slept through most of the timer: uptime barely moved.
            sleptMillis = 30 * 60_000L
            advanceTimeBy(15_001L)
            runCurrent()

            verify(exactly = 1) { player.pause() }
            assertNull(session.timer.value)
        }

        @Test
        fun `backstop alarm pauses only while a duration timer is pending`() = runTest {
            val controller = controller()
            val events = collectEvents()

            controller.onDurationExpired()
            verify(exactly = 0) { player.pause() }

            controller.setDurationTimer(10)
            controller.onDurationExpired()
            advanceTimeBy(10 * 60_000L + 1)
            runCurrent()

            verify(exactly = 1) { player.pause() }
            assertEquals(listOf(Event.DurationExpired), events)
        }

        @Test
        fun `a paused countdown holds its remaining time and never fires`() = runTest {
            val controller = controller()
            controller.setDurationTimer(10)
            advanceTimeBy(4 * 60_000L)
            runCurrent()

            controller.pauseDurationTimer()

            val paused = session.timer.value as Timer.Duration
            assertEquals(6 * 60_000L, paused.pausedRemainingMillis)
            assertEquals(6 * 60_000L, paused.remainingMillis(nowMillis = Long.MAX_VALUE))
            assertEquals(false, holds.last().keepCpuAwake)

            advanceTimeBy(60 * 60_000L)
            runCurrent()
            controller.onDurationExpired() // a late backstop alarm
            verify(exactly = 0) { player.pause() }
        }

        @Test
        fun `resuming counts down only the time that was left`() = runTest {
            val controller = controller()
            controller.setDurationTimer(10)
            advanceTimeBy(4 * 60_000L)
            runCurrent()
            controller.pauseDurationTimer()
            advanceTimeBy(30 * 60_000L)
            runCurrent()

            controller.resumeDurationTimer()

            assertEquals(
                Timer.Duration(WALL_NOW + 6 * 60_000L, totalMillis = 10 * 60_000L),
                session.timer.value
            )
            assertEquals(WALL_NOW + 6 * 60_000L, alarmScheduler.scheduledAt.last())
            advanceTimeBy(6 * 60_000L - 1)
            runCurrent()
            verify(exactly = 0) { player.pause() }
            advanceTimeBy(2L)
            runCurrent()
            verify(exactly = 1) { player.pause() }
        }

        @Test
        fun `extending pushes the end and grows the total, running or paused`() = runTest {
            val controller = controller()
            controller.setDurationTimer(10)
            advanceTimeBy(60_000L)
            runCurrent()

            controller.extendDurationTimer(5)

            assertEquals(
                Timer.Duration(WALL_NOW + 14 * 60_000L, totalMillis = 15 * 60_000L),
                session.timer.value
            )
            assertEquals(listOf(10), chosenDurations)

            controller.pauseDurationTimer()
            controller.extendDurationTimer(5)
            val paused = session.timer.value as Timer.Duration
            assertEquals(20 * 60_000L, paused.totalMillis)
            assertEquals(19 * 60_000L, paused.pausedRemainingMillis)
        }

        @Test
        fun `pause, resume and extend leave an end-of-track timer alone`() = runTest {
            every { player.currentMediaItem } returns mediaItem("song-1")
            val controller = controller()
            controller.setEndOfTrackTimer(true)

            controller.pauseDurationTimer()
            controller.resumeDurationTimer()
            controller.extendDurationTimer(5)

            assertEquals(Timer.EndOfTrack("song-1"), session.timer.value)
            assertTrue(alarmScheduler.scheduledAt.isEmpty())
        }

        @Test
        fun `non-positive minutes cancels instead of scheduling`() = runTest {
            val controller = controller()
            controller.setDurationTimer(5)

            controller.setDurationTimer(0)

            assertEquals(1, alarmScheduler.scheduledAt.size)
            assertNull(session.timer.value)
        }

        @Test
        fun `excessive duration and extension minutes are clamped to prevent Int overflow`() = runTest {
            val controller = controller()

            controller.setDurationTimer(Int.MAX_VALUE)

            val maxMillis = SleepTimerCommands.MAX_MINUTES * 60_000L
            assertEquals(listOf(SleepTimerCommands.MAX_MINUTES), chosenDurations)
            assertEquals(Timer.Duration(WALL_NOW + maxMillis, totalMillis = maxMillis), session.timer.value)

            controller.extendDurationTimer(Int.MAX_VALUE)
            assertEquals(Timer.Duration(WALL_NOW + maxMillis, totalMillis = maxMillis), session.timer.value)
        }

        @Test
        fun `session dispatches sleep timer commands in-process only while attached`() {
            val received = mutableListOf<Pair<String, Int>>()
            var dismissed = 0
            assertEquals(false, session.dispatchCommand(SleepTimerCommands.ACTION_PAUSE))
            assertEquals(false, session.dispatchDismissed())

            session.attachCommandHandlers(
                onCommand = { cmd, mins -> received += cmd to mins },
                onDismissed = { dismissed++ },
            )
            assertEquals(true, session.dispatchCommand(SleepTimerCommands.ACTION_EXTEND, 5))
            assertEquals(true, session.dispatchDismissed())
            assertEquals(listOf(SleepTimerCommands.ACTION_EXTEND to 5), received)
            assertEquals(1, dismissed)

            session.detachCommandHandlers()
            assertEquals(false, session.dispatchCommand(SleepTimerCommands.ACTION_CANCEL))
        }
    }

    @Nested
    inner class EndOfTrackTimer {

        @Test
        fun `arming holds playback at the end of the current item without crossfade`() = runTest {
            every { player.currentMediaItem } returns mediaItem("song-1")
            val controller = controller()
            controller.setDurationTimer(10)

            controller.setEndOfTrackTimer(true)

            assertEquals(Timer.EndOfTrack("song-1"), session.timer.value)
            assertEquals(
                SleepTimerHold(suppressCrossfade = true, pauseAtEndOfCurrentItem = true),
                holds.last()
            )
        }

        @Test
        fun `pausing at the end parks on the next song`() = runTest {
            every { player.currentMediaItem } returns mediaItem("song-1")
            every { player.repeatMode } returns Player.REPEAT_MODE_OFF
            every { player.hasNextMediaItem() } returns true
            val controller = controller()
            val events = collectEvents()
            controller.setEndOfTrackTimer(true)

            pausedAtEndListener.captured()

            verify { player.seekToNextMediaItem() }
            assertNull(session.timer.value)
            assertEquals(SleepTimerHold(), holds.last())
            assertEquals(listOf(Event.EndOfTrackReached("song-1")), events)
        }

        @Test
        fun `pausing at the end of the last song rewinds it`() = runTest {
            every { player.currentMediaItem } returns mediaItem("song-1")
            every { player.hasNextMediaItem() } returns false
            val controller = controller()
            controller.setEndOfTrackTimer(true)

            pausedAtEndListener.captured()

            verify { player.seekTo(0L) }
            verify(exactly = 0) { player.seekToNextMediaItem() }
        }

        @Test
        fun `a missed boundary pauses at the start of the next song`() = runTest {
            every { player.currentMediaItem } returns mediaItem("song-1")
            val controller = controller()
            controller.setEndOfTrackTimer(true)

            controller.onMediaItemTransition(mediaItem("song-2"), Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)

            verify { player.pause() }
            verify { player.seekTo(0L) }
            assertNull(session.timer.value)
        }

        @Test
        fun `a manual song change cancels the timer and reports it`() = runTest {
            every { player.currentMediaItem } returns mediaItem("song-1")
            val controller = controller()
            val events = collectEvents()
            controller.setEndOfTrackTimer(true)

            controller.onMediaItemTransition(mediaItem("song-2"), Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)

            verify(exactly = 0) { player.pause() }
            assertNull(session.timer.value)
            assertEquals(listOf(Event.EndOfTrackCancelledBySongChange("song-1", "song-2")), events)
        }

        @Test
        fun `arming without an active song is ignored`() = runTest {
            every { player.currentMediaItem } returns null
            val controller = controller()

            controller.setEndOfTrackTimer(true)

            assertNull(session.timer.value)
        }
    }

    @Nested
    inner class CountedPlay {

        @BeforeEach
        fun currentSong() {
            every { player.currentMediaItem } returns mediaItem("song-1")
            every { player.repeatMode } returns Player.REPEAT_MODE_ALL
        }

        private fun repeat(controller: SleepTimerController) =
            controller.onMediaItemTransition(mediaItem("song-1"), Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)

        @Test
        fun `start loops the song with crossfade off`() = runTest {
            val controller = controller()

            controller.startCountedPlay(3)

            verify { player.repeatMode = Player.REPEAT_MODE_ONE }
            assertEquals(SleepTimerSession.CountedPlay("song-1", 3), session.countedPlay.value)
            assertEquals(SleepTimerHold(suppressCrossfade = true), holds.last())
        }

        @Test
        fun `the repeat mode to save stays the user's while the song is looped`() = runTest {
            val controller = controller()

            controller.startCountedPlay(3)
            every { player.repeatMode } returns Player.REPEAT_MODE_ONE

            assertEquals(Player.REPEAT_MODE_ALL, controller.userRepeatMode)
        }

        @Test
        fun `arms the pause-at-end hold for the final play`() = runTest {
            val controller = controller()
            controller.startCountedPlay(2)

            repeat(controller)

            assertEquals(
                SleepTimerHold(suppressCrossfade = true, pauseAtEndOfCurrentItem = true),
                holds.last()
            )
        }

        @Test
        fun `finishing restores the previous repeat mode`() = runTest {
            val controller = controller()
            val events = collectEvents()
            controller.startCountedPlay(2)
            repeat(controller)

            pausedAtEndListener.captured()

            verify { player.repeatMode = Player.REPEAT_MODE_ALL }
            verify(exactly = 0) { player.repeatMode = Player.REPEAT_MODE_OFF }
            verify { player.seekTo(0L) }
            assertNull(session.countedPlay.value)
            assertEquals(SleepTimerHold(), holds.last())
            assertEquals(listOf(Event.CountedPlayFinished("song-1")), events)
        }

        @Test
        fun `a missed final boundary pauses at the start of the extra loop`() = runTest {
            val controller = controller()
            controller.startCountedPlay(1)

            repeat(controller)

            verify { player.pause() }
            verify { player.repeatMode = Player.REPEAT_MODE_ALL }
            assertNull(session.countedPlay.value)
        }

        @Test
        fun `a manual song change stops counting and restores repeat mode`() = runTest {
            val controller = controller()
            controller.startCountedPlay(5)

            controller.onMediaItemTransition(mediaItem("song-2"), Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)

            verify { player.repeatMode = Player.REPEAT_MODE_ALL }
            assertNull(session.countedPlay.value)
        }

        @Test
        fun `a user repeat mode change stops counting without fighting back`() = runTest {
            val controller = controller()
            controller.startCountedPlay(5)

            controller.onRepeatModeChanged(Player.REPEAT_MODE_OFF)

            verify(exactly = 0) { player.repeatMode = Player.REPEAT_MODE_ALL }
            assertNull(session.countedPlay.value)
        }

        @Test
        fun `an end-of-track timer replaces counted play`() = runTest {
            val controller = controller()
            controller.startCountedPlay(5)

            controller.setEndOfTrackTimer(true)

            assertNull(session.countedPlay.value)
            assertEquals(Timer.EndOfTrack("song-1"), session.timer.value)
        }

        @Test
        fun `start without a current item is a no-op`() = runTest {
            every { player.currentMediaItem } returns null
            val controller = controller()

            controller.startCountedPlay(3)

            assertNull(session.countedPlay.value)
            verify(exactly = 0) { player.repeatMode = any() }
        }
    }

    @Test
    fun `a live station takes no timer that waits for the end of a song`() = runTest {
        every { player.currentMediaItem } returns mediaItem("radio:station-1")
        val controller = controller()

        controller.setEndOfTrackTimer(true)
        controller.startCountedPlay(3)

        assertNull(session.timer.value)
        assertNull(session.countedPlay.value)
        verify(exactly = 0) { player.repeatMode = any() }
    }

    @Test
    fun `release clears every timer and detaches from the engine`() = runTest {
        every { player.currentMediaItem } returns mediaItem("song-1")
        val controller = controller()
        controller.setDurationTimer(10)
        controller.startCountedPlay(3)

        controller.release()

        assertNull(session.timer.value)
        assertNull(session.countedPlay.value)
        assertEquals(SleepTimerHold(), holds.last())
        verify { engine.removePausedAtEndOfItemListener(pausedAtEndListener.captured) }
    }

    private companion object {
        const val WALL_NOW = 1_000_000L
    }
}
