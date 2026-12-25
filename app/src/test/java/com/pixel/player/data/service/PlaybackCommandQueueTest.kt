package com.pixel.player.data.service

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.automation.AutomationCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackCommandQueueTest {

    private val finished = mutableListOf<String>()
    private var idleCount = 0

    private fun TestScope.queue(scope: CoroutineScope = backgroundScope) =
        PlaybackCommandQueue(scope) { idleCount++ }

    private fun PlaybackCommandQueue.submit(command: AutomationCommand, name: String, takesMs: Long = 0L) =
        submit(command.queueKind) {
            delay(takesMs)
            finished += name
        }

    @Test
    fun `next and a sleep timer sent right after a playlist wait for it`() = runTest {
        val queue = queue()

        queue.submit(PLAYLIST, "playlist", takesMs = 500L)
        queue.submit(AutomationCommand.Next, "next")
        queue.submit(AutomationCommand.SleepTimer(30), "sleep timer")
        advanceTimeBy(499L)
        runCurrent()
        assertThat(finished).isEmpty()
        assertThat(idleCount).isEqualTo(0)

        advanceTimeBy(1L)
        runCurrent()

        assertThat(finished).containsExactly("playlist", "next", "sleep timer").inOrder()
        assertThat(idleCount).isEqualTo(1)
        assertThat(queue.isEmpty).isTrue()
    }

    @Test
    fun `a command that decides what plays drops the ones before it but not a sleep timer`() = runTest {
        val queue = queue()

        queue.submit(PLAYLIST, "playlist", takesMs = 500L)
        queue.submit(AutomationCommand.Next, "next")
        queue.submit(AutomationCommand.SleepTimer(30), "sleep timer")
        advanceTimeBy(100L)
        queue.submit(AutomationCommand.ShuffleAll, "shuffle all")
        advanceTimeBy(1_000L)

        assertThat(finished).containsExactly("sleep timer", "shuffle all").inOrder()
        assertThat(idleCount).isEqualTo(1)
    }

    @Test
    fun `replacing a command that has not begun does not count as finished`() = runTest {
        val queue = queue()

        queue.submit(PLAYLIST, "playlist")
        queue.submit(AutomationCommand.ShuffleAll, "shuffle all", takesMs = 100L)
        runCurrent()
        assertThat(idleCount).isEqualTo(0)

        advanceTimeBy(101L)
        assertThat(finished).containsExactly("shuffle all")
        assertThat(idleCount).isEqualTo(1)
    }

    @Test
    fun `Bluetooth waiting for its audio route holds up nothing`() = runTest {
        val queue = queue()

        queue.submit(PlaybackCommandQueue.Kind.BLUETOOTH) {
            delay(5_000L)
            queue.startFromBluetooth { finished += "bluetooth" }
        }
        queue.submit(AutomationCommand.Play, "play", takesMs = 100L)
        advanceTimeBy(101L)
        assertThat(finished).containsExactly("play")

        advanceTimeBy(5_000L)
        assertThat(finished).containsExactly("play", "bluetooth").inOrder()
    }

    @Test
    fun `earbuds that connect one after the other start one queue`() = runTest {
        val queue = queue()
        var isPlaying = false
        repeat(2) { earbud ->
            queue.submit(PlaybackCommandQueue.Kind.BLUETOOTH) {
                delay(earbud * 200L)
                queue.startFromBluetooth {
                    if (!isPlaying) {
                        delay(1_000L)
                        isPlaying = true
                        finished += "queue of earbud $earbud"
                    }
                }
            }
        }

        advanceTimeBy(3_000L)

        assertThat(finished).containsExactly("queue of earbud 0")
        assertThat(idleCount).isEqualTo(1)
    }

    @Test
    fun `a failing command lets the next one run`() = runTest {
        val queue = queue()

        queue.submit(PlaybackCommandQueue.Kind.CONTINUES) { error("broken") }
        queue.submit(AutomationCommand.Next, "next")
        runCurrent()

        assertThat(finished).containsExactly("next")
    }

    /** Modes of a service that has just started, which the restored queue then sets to its own. */
    private inner class ColdPlayer(scope: TestScope) {
        val restore = QueueRestore(scope.backgroundScope)
        var isShuffleOn = false
        var isRepeatOn = false
        var likedSong: String? = null
        var currentSong: String? = null
        val saved = mutableListOf<String>()

        init {
            restore.start(
                restoreFirstSongs = {
                    delay(400L)
                    restore.addFirstSongs {
                        currentSong = "song"
                        isShuffleOn = false
                        isRepeatOn = false
                    }
                    null
                },
                onFinished = {}
            )
        }

        fun tap(queue: PlaybackCommandQueue, toggle: () -> Unit) = queue.submitToggle(
            awaitQueue = { restore.firstStage?.join() },
            toggle = { toggle() },
            save = {
                delay(50L)
                saved += "shuffle=$isShuffleOn repeat=$isRepeatOn liked=$likedSong"
            }
        )
    }

    @Test
    fun `like, shuffle and repeat tapped while the service was stopped are kept and saved, whatever follows`() = runTest {
        val player = ColdPlayer(this)
        var savesWhenIdle = -1
        val queue = PlaybackCommandQueue(backgroundScope) { savesWhenIdle = player.saved.size }

        player.tap(queue) { player.likedSong = player.currentSong }
        player.tap(queue) { player.isShuffleOn = !player.isShuffleOn }
        player.tap(queue) { player.isRepeatOn = !player.isRepeatOn }
        queue.submit(AutomationCommand.ShuffleAll, "shuffle all")
        advanceTimeBy(1_000L)

        assertThat(player.saved.last()).isEqualTo("shuffle=true repeat=true liked=song")
        // The service may end once the queue is done.
        assertThat(savesWhenIdle).isEqualTo(3)
        assertThat(finished).containsExactly("shuffle all")
    }

    @Test
    fun `play and next tapped before the queue is back all count, in order`() = runTest {
        val player = ColdPlayer(this)
        val queue = queue()
        var index = 0
        var isPlaying = false
        fun tap(command: () -> Unit) = queue.submit(PlaybackCommandQueue.Kind.CONTINUES) {
            player.restore.firstStage?.join()
            command()
        }

        tap { isPlaying = true }
        advanceTimeBy(100L)
        tap { index++ }
        tap { index++ }
        advanceTimeBy(250L)
        assertThat(isPlaying).isFalse()
        advanceTimeBy(100L)

        assertThat(isPlaying).isTrue()
        assertThat(index).isEqualTo(2)
        assertThat(idleCount).isEqualTo(1)
    }

    private companion object {
        val PLAYLIST = AutomationCommand.PlayPlaylist(id = null, name = "Sleep", shuffle = false)
    }
}
