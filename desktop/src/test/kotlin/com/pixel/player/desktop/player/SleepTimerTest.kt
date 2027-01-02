package com.pixel.player.desktop.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.PriorityQueue

class SleepTimerTest {
    @TempDir
    lateinit var folder: Path

    private val engine = FakeEngine()
    private val clock = FakeClock()
    private val player by lazy { PlayerImpl(engine, folder, sleepClock = clock).also { engine.settle() } }

    @AfterEach
    fun close() = player.close()

    private class FakeClock : SleepClock {
        private class Task(val at: Long, val action: () -> Unit)
        private val tasks = PriorityQueue<Task>(compareBy { it.at })
        private var time = 1_000_000L
        /** What the time of day is ahead of the delays, which stand still while the Mac sleeps. */
        private var slept = 0L
        var looks = 0

        override fun now() = time + slept
        override fun schedule(delayMs: Long, action: () -> Unit) {
            tasks += Task(time + delayMs, action)
        }

        fun advance(ms: Long) {
            val end = time + ms
            while (tasks.isNotEmpty() && tasks.peek().at <= end) {
                val task = tasks.poll()
                time = task.at
                looks++
                task.action()
            }
            time = end
        }

        fun sleep(ms: Long) {
            slept += ms
        }
    }

    private fun tracks(vararg ids: Long) = ids.map(::fakeTrack)
    private fun sleepIn(minutes: Long) = player.setSleepTimer(SleepTimer.At(clock.now() + minutes * MINUTE))
    private val timer get() = player.state.value.sleepTimer
    private val isPlaying get() = player.state.value.isPlaying

    @Test
    fun `at its time the music fades and pauses, with queue and position kept`() {
        player.setVolume(0.8f)
        player.play(tracks(1, 2, 3), startIndex = 1)
        engine.position = 400
        sleepIn(30)
        clock.advance(30 * MINUTE - 5_000)
        assertThat(engine.settings.volume).isEqualTo(0.8f)
        assertThat(clock.looks).isAtMost(30)

        clock.advance(3_000)
        assertThat(engine.settings.volume).isWithin(0.02f).of(0.4f)
        assertThat(isPlaying).isTrue()
        clock.advance(2_000)
        assertThat(isPlaying).isFalse()
        assertThat(engine.isPaused).isTrue()
        assertThat(timer).isNull()
        assertThat(player.state.value.index).isEqualTo(1)
        assertThat(player.positionMs()).isEqualTo(400)
        assertThat(player.settings.value.volume).isEqualTo(0.8f)

        player.togglePlay()
        assertThat(engine.settings.volume).isEqualTo(0.8f)
        assertThat(engine.isPaused).isFalse()
    }

    @Test
    fun `its time goes on while the Mac sleeps`() {
        player.play(tracks(1))
        sleepIn(60)
        clock.advance(10 * MINUTE)
        clock.sleep(120 * MINUTE)
        clock.advance(MINUTE)
        assertThat(isPlaying).isFalse()
        assertThat(timer).isNull()
    }

    @Test
    fun `a pause does not move it, and a paused song stays paused`() {
        player.play(tracks(1))
        sleepIn(15)
        player.togglePlay()
        clock.advance(20 * MINUTE)
        assertThat(timer).isNull()
        assertThat(engine.isPaused).isTrue()
        player.togglePlay()
        clock.advance(60 * MINUTE)
        assertThat(isPlaying).isTrue()
        assertThat(engine.settings.volume).isEqualTo(1f)
    }

    @Test
    fun `another timer takes the place of the first, also in the middle of its fade`() {
        player.play(tracks(1))
        sleepIn(15)
        clock.advance(15 * MINUTE - 1_000)
        assertThat(engine.settings.volume).isLessThan(0.5f)
        sleepIn(45)
        assertThat(engine.settings.volume).isEqualTo(1f)
        clock.advance(44 * MINUTE)
        assertThat(isPlaying).isTrue()
        player.setSleepTimer(null)
        clock.advance(60 * MINUTE)
        assertThat(isPlaying).isTrue()
        assertThat(engine.settings.volume).isEqualTo(1f)
    }

    @Test
    fun `a song skipped to in the fade plays at what is left of the volume`() {
        player.play(tracks(1, 2))
        sleepIn(15)
        clock.advance(15 * MINUTE - 2_000)
        player.next()
        assertThat(engine.settings.volume).isWithin(0.02f).of(0.5f)
        clock.advance(2_000)
        assertThat(isPlaying).isFalse()
        assertThat(player.state.value.index).isEqualTo(1)
    }

    @Test
    fun `at the end of the song nothing follows, whatever repeats`() {
        player.play(tracks(1, 2))
        player.cycleRepeat()
        player.cycleRepeat()
        player.setSleepTimer(SleepTimer.EndOfSong)
        assertThat(engine.following).isNull()
        engine.finishSong()
        assertThat(isPlaying).isFalse()
        assertThat(timer).isNull()
        assertThat(player.state.value.index).isEqualTo(0)
        assertThat(engine.following).isNull()
        player.togglePlay()
        assertThat(engine.following).isNotNull()
    }

    @Test
    fun `a skip carries the end of the song on to the next one`() {
        player.play(tracks(1, 2, 3))
        player.setSleepTimer(SleepTimer.EndOfSong)
        player.next()
        assertThat(isPlaying).isTrue()
        assertThat(timer).isEqualTo(SleepTimer.EndOfSong)
        engine.settle()
        engine.finishSong()
        assertThat(isPlaying).isFalse()
        assertThat(player.state.value.index).isEqualTo(1)
        player.setSleepTimer(SleepTimer.EndOfSong)
        player.setSleepTimer(null)
        player.togglePlay()
        assertThat(engine.following!!.path).isEqualTo("/3.flac")
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
