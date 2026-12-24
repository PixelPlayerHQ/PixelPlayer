package com.pixel.player.data.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueRestoreTest {

    /** Stands for the player: the songs of the queue and the events it reports. */
    private class Rig(scope: TestScope) {
        val restore = QueueRestore(scope.backgroundScope)
        val firstSongsLoaded = CompletableDeferred<Unit>()
        val restLoaded = CompletableDeferred<Unit>()
        var queue = emptyList<String>()
        var finished = 0

        fun replaceQueue(songs: List<String>) {
            queue = songs
            restore.onQueueChanged(songs.isEmpty())
        }

        fun start() = restore.start(
            restoreFirstSongs = {
                firstSongsLoaded.await()
                restore.addFirstSongs { replaceQueue(listOf("b")) }
                suspend {
                    restLoaded.await()
                    replaceQueue(listOf("a", "b", "c"))
                }
            },
            onFinished = { finished++ }
        )
    }

    @Test
    fun `an empty player is not saved while the saved queue is still loading`() = runTest {
        val rig = Rig(this)
        val whole = rig.start()
        runCurrent()

        assertFalse(rig.restore.maySave(isPlayerEmpty = true, isQueueIncomplete = whole.isActive))

        rig.firstSongsLoaded.complete(Unit)
        runCurrent()
        assertEquals(listOf("b"), rig.queue)
        assertFalse(rig.restore.maySave(isPlayerEmpty = false, isQueueIncomplete = whole.isActive))

        rig.restLoaded.complete(Unit)
        runCurrent()
        assertEquals(listOf("a", "b", "c"), rig.queue)
        assertTrue(rig.restore.maySave(isPlayerEmpty = false, isQueueIncomplete = whole.isActive))
        assertEquals(1, rig.finished)
    }

    @Test
    fun `clearing the queue is saved even before all of it is back`() = runTest {
        val rig = Rig(this)
        val whole = rig.start()
        rig.firstSongsLoaded.complete(Unit)
        runCurrent()

        rig.replaceQueue(emptyList())

        assertTrue(rig.restore.maySave(isPlayerEmpty = true, isQueueIncomplete = whole.isActive))
    }

    @Test
    fun `a queue started while the saved one loads wins and nobody waits any longer`() = runTest {
        val rig = Rig(this)
        val whole = rig.start()
        runCurrent()

        rig.replaceQueue(listOf("new"))
        runCurrent()
        rig.firstSongsLoaded.complete(Unit)
        runCurrent()

        assertTrue(whole.isCompleted)
        assertEquals(listOf("new"), rig.queue)
        assertEquals(1, rig.finished)
    }

    @Test
    fun `closing while the saved queue loads leaves the player empty and the saved queue alone`() = runTest {
        val rig = Rig(this)
        rig.start()
        runCurrent()

        rig.restore.onUnload()
        rig.firstSongsLoaded.complete(Unit)
        runCurrent()

        assertTrue(rig.queue.isEmpty())
        assertFalse(rig.restore.maySave(isPlayerEmpty = true, isQueueIncomplete = false))
    }

    @Test
    fun `after closing the player only the next queue is saved again`() = runTest {
        val rig = Rig(this)
        rig.replaceQueue(listOf("a"))

        rig.restore.onUnload()
        rig.replaceQueue(emptyList())
        assertFalse(rig.restore.maySave(isPlayerEmpty = true, isQueueIncomplete = false))

        rig.replaceQueue(listOf("b"))
        assertTrue(rig.restore.maySave(isPlayerEmpty = false, isQueueIncomplete = false))
    }

    @Test
    fun `a cancelled restore adds nothing even when loading ignored the cancellation`() = runTest {
        val restore = QueueRestore(backgroundScope)
        var added = false
        restore.start(
            restoreFirstSongs = {
                restore.cancel()
                restore.addFirstSongs { added = true }
                null
            },
            onFinished = {}
        )
        runCurrent()

        assertFalse(added)
    }
}
