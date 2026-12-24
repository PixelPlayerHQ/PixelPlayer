package com.pixel.player.data.service

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StagedQueueRestoreTest {

    private val saved = PlaybackQueueSnapshot(
        items = List(5_000) { PlaybackQueueItemSnapshot(mediaId = "$it", uri = "content://media/$it") },
        currentMediaId = "3000",
        currentIndex = 3_000,
        currentPositionMs = 42_000L,
        shuffleEnabled = true
    )
    private val library = saved.items.map { item(it.mediaId) }
    private val stage = firstRestoreStage(library.size, startIndex = 3_000)

    private val queue = library.subList(stage.first, stage.last + 1).toMutableList()
    private val batchSizes = mutableListOf<Int>()

    /** Fails on anything but reading and adding, such as a seek or a new queue. */
    private val player = mockk<Player> {
        every { mediaItemCount } answers { queue.size }
        every { getMediaItemAt(any()) } answers { queue[firstArg()] }
        every { addMediaItems(any<Int>(), any<List<MediaItem>>()) } answers {
            val batch = secondArg<List<MediaItem>>().toList()
            batchSizes += batch.size
            queue.addAll(firstArg(), batch)
        }
    }
    private val restore = StagedQueueRestore(saved, indexed(stage)) {
        RestOfQueue(
            before = indexed(0 until stage.first),
            after = indexed(stage.last + 1..library.lastIndex)
        )
    }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun indexed(range: IntRange) = range.map { IndexedValue(it, library[it]) }

    /** Runs [action] once the first batch is in, while the rest is still missing. */
    private fun restoreWhile(action: () -> Unit): Boolean {
        var completed = false
        runTest {
            val rest = async { restore.addRest { player } }
            while (batchSizes.isEmpty()) yield()
            assertTrue(queue.size < library.size)
            action()
            completed = rest.await()
        }
        return completed
    }

    @Test
    fun `a short queue is restored at once and a long one starts around the current song`() {
        assertEquals(0 until 500, firstRestoreStage(size = 500, startIndex = 499))
        assertEquals(0..60, firstRestoreStage(size = 5_000, startIndex = 10))
        assertEquals(2_950..3_050, firstRestoreStage(size = 5_000, startIndex = 3_000))
        assertEquals(4_949..4_999, firstRestoreStage(size = 5_000, startIndex = 4_999))
    }

    @Test
    fun `5000 songs come back in their order around the first ones`() {
        assertTrue(restoreWhile { })

        assertEquals(library.size, queue.size)
        assertTrue(library.indices.all { queue[it] === library[it] })
        assertTrue(batchSizes.size > 2 && batchSizes.max() <= 500, "batches: $batchSizes")
    }

    @Test
    fun `songs added, removed or queued next meanwhile stay as the user left them`() {
        val next = item("next")
        val last = item("last")

        assertTrue(
            restoreWhile {
                queue.add(queue.indexOf(library[3_000]) + 1, next)
                queue.remove(library[2_999])
                queue.add(last)
            }
        )

        val expected = library.toMutableList().apply {
            add(3_001, next)
            removeAt(2_999)
            add(last)
        }
        assertEquals(expected.map { it.mediaId }, queue.map { it.mediaId })
    }

    @Test
    fun `a queue started meanwhile is left alone`() {
        // The new queue even has a song of the restored one, as another item.
        val newQueue = listOf(item("3000"), item("x"))

        val completed = restoreWhile {
            queue.clear()
            queue.addAll(newQueue)
        }

        assertFalse(completed)
        assertEquals(newQueue, queue)
        assertFalse(restore.isStillIn(player))
    }

    @Test
    fun `a cleared queue does not come back`() {
        assertFalse(restoreWhile { queue.clear() })

        assertTrue(queue.isEmpty())
    }

    @Test
    fun `a save before the rest is in keeps the whole queue at the song that plays`() {
        fun saveAt(playing: MediaItem) = restore.wholeQueueAt(
            playing,
            PlaybackQueueSnapshot(
                items = emptyList(), currentMediaId = playing.mediaId, currentIndex = 52, currentPositionMs = 7_000L
            )
        ).also { assertEquals(saved.items, it.items) }

        val snapshot = saveAt(library[3_002])
        assertEquals("3002", snapshot.currentMediaId)
        assertEquals(3_002, snapshot.currentIndex)
        assertEquals(7_000L, snapshot.currentPositionMs)

        // A song added meanwhile is not in the saved queue, so that goes back to its own song.
        val atAddedSong = saveAt(item("added"))
        assertEquals("3000", atAddedSong.currentMediaId)
        assertEquals(3_000, atAddedSong.currentIndex)
        assertEquals(42_000L, atAddedSong.currentPositionMs)
    }

    @Test
    fun `a save keeps the copy of a song that plays`() {
        val copies = listOf(item("a"), item("a"))
        val restore = StagedQueueRestore(
            saved = PlaybackQueueSnapshot(
                items = List(2) { PlaybackQueueItemSnapshot(mediaId = "a", uri = "content://media/a") },
                currentMediaId = "a",
                currentIndex = 0
            ),
            firstStage = copies.withIndex().toList(),
            loadRest = { RestOfQueue(emptyList(), emptyList()) }
        )

        val snapshot = restore.wholeQueueAt(
            copies[1],
            PlaybackQueueSnapshot(items = emptyList(), currentMediaId = "a", currentIndex = 1)
        )

        assertEquals(1, snapshot.currentIndex)
    }

    @Test
    fun `a dismissed queue can be completed with the songs that were still missing`() = runTest {
        val next = item("next")
        queue.add(queue.indexOf(library[3_000]) + 1, next)
        queue.remove(library[2_999])
        val held = queue.toList()
        val completion = restore.completion()
        queue.clear()

        val whole = completion(held)

        val expected = library.toMutableList().apply {
            add(3_001, next)
            removeAt(2_999)
        }
        assertEquals(expected.map { it.mediaId }, whole.map { it.mediaId })
    }

    @Test
    fun `completing a queue does not bring back songs removed while it was restored`() {
        lateinit var held: List<MediaItem>
        lateinit var completion: suspend (List<MediaItem>) -> List<MediaItem>
        restoreWhile {
            // The first batch, which is in by now, starts right after the first stage.
            queue.remove(library[stage.last + 1])
            held = queue.toList()
            completion = restore.completion()
        }

        runTest {
            val expected = library.toMutableList().apply { removeAt(stage.last + 1) }
            assertEquals(expected.map { it.mediaId }, completion(held).map { it.mediaId })
        }
    }
}
