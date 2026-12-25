package com.pixel.player.utils

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class ShuffleQueuePlayerOpsTest {
    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    /** How often the entry after the playing one became another. */
    private fun MutableList<MediaItem>.countingNextChanges(playingItem: MediaItem, edit: () -> Unit): Int {
        val nextItem = { getOrNull(indexOfFirst { it === playingItem } + 1) }
        val before = nextItem()
        edit()
        return if (nextItem() === before) 0 else 1
    }

    private fun player(queue: MutableList<MediaItem>, playingItem: MediaItem): Player = mockk<Player>(relaxed = true) {
        every { currentMediaItemIndex } answers { queue.indexOfFirst { it === playingItem } }
        every { currentMediaItem } answers { playingItem.takeIf { playing -> queue.any { it === playing } } }
        every { mediaItemCount } answers { queue.size }
        every { getMediaItemAt(any()) } answers { queue[firstArg()] }
        every { currentPosition } returns 47_000L
        every { playWhenReady } returns false
        every { removeMediaItems(any(), any()) } answers {
            val removed = queue.subList(firstArg(), secondArg())
            assertTrue(removed.none { it === playingItem }, "Never remove the playing occurrence")
            nextChanges += queue.countingNextChanges(playingItem) { removed.clear() }
        }
        every { replaceMediaItems(any(), any(), any()) } answers {
            val from = firstArg<Int>()
            val to = secondArg<Int>()
            assertTrue(queue.subList(from, to).none { it === playingItem }, "Never replace the playing occurrence")
            nextChanges += queue.countingNextChanges(playingItem) {
                queue.subList(from, to).clear()
                queue.addAll(from, thirdArg<List<MediaItem>>())
            }
        }
        every { addMediaItems(any<Int>(), any<List<MediaItem>>()) } answers {
            nextChanges += queue.countingNextChanges(playingItem) {
                queue.addAll(firstArg(), secondArg<List<MediaItem>>())
            }
        }
    }

    private var nextChanges = 0

    private fun entriesOf(queue: List<MediaItem>, current: MediaItem) =
        QueueEntries(queue.toList(), queue.indexOfFirst { it === current })

    @Test
    fun `expands a nearly finished queue in batches and retains paused position`() = runTest {
        val current = item("current")
        val queue = mutableListOf(item("old"), current)
        val player = player(queue, current)
        val library = List(10_001) { item("library-$it") }
        assertTrue(ShuffleQueuePlayerOps.replaceAroundCurrent(entriesOf(queue, current), emptyList(), library) { player })
        assertEquals(listOf(current) + library, queue)
        assertSame(current, queue.first())
        assertEquals(47_000L, player.currentPosition)
        assertFalse(player.playWhenReady)
        assertEquals(1, nextChanges)
        verify(exactly = 0) { player.addMediaItems(any<Int>(), match<List<MediaItem>> { it.size > QUEUE_BATCH_SIZE }) }
        verify(exactly = 1) { player.removeMediaItems(0, 1) }
        verify(exactly = 0) { player.setMediaItems(any<List<MediaItem>>(), any(), any()); player.seekTo(any<Long>()); player.play() }
    }

    @Test
    fun `restores original order around the same duplicate occurrence`() = runTest {
        val current = item("duplicate")
        val duplicate = item("duplicate")
        val queue = mutableListOf(current, item("later"), duplicate)
        val player = player(queue, current)
        val before = listOf(duplicate, item("earlier"))
        val after = listOf(item("last"))
        assertTrue(ShuffleQueuePlayerOps.replaceAroundCurrent(entriesOf(queue, current), before, after) { player })
        assertSame(current, queue[2])
        assertSame(duplicate, queue[0])
        assertEquals(4, queue.size)
    }

    @Test
    fun `anchored shuffle replaces neighbours without moving or restarting current item`() = runTest {
        val current = item("current")
        val queue = mutableListOf(item("a"), item("b"), current, item("c"))
        val player = player(queue, current)
        val before = List(1_200) { item("before-$it") }
        val after = List(10_000) { item("next-$it") }

        assertTrue(ShuffleQueuePlayerOps.replaceAroundCurrent(entriesOf(queue, current), before, after) { player })
        assertSame(current, queue[1_200])
        assertEquals(before + current + after, queue)
        assertEquals(47_000L, player.currentPosition)
        assertFalse(player.playWhenReady)
        verify(exactly = 2) { player.replaceMediaItems(any(), any(), any()) }
        verify(exactly = 0) {
            player.moveMediaItem(any(), any())
            player.setMediaItems(any<List<MediaItem>>(), any(), any())
            player.seekTo(any<Long>())
            player.play()
        }
    }

    @Test
    fun `changes the next song at most once from and to any position`() = runTest {
        for (currentIndex in 0..3) for (targetIndex in 0..3) {
            val current = item("current")
            val queue = MutableList(4) { if (it == currentIndex) current else item("old-$it") }
            nextChanges = 0
            val before = List(targetIndex) { item("before-$it") }
            val after = List(3 - targetIndex) { item("after-$it") }

            val player = player(queue, current)
            assertTrue(ShuffleQueuePlayerOps.replaceAroundCurrent(entriesOf(queue, current), before, after) { player })

            assertEquals(before + current + after, queue)
            assertTrue(nextChanges <= 1, "$currentIndex -> $targetIndex changed the next song $nextChanges times")
        }
    }

    @Test
    fun `reorders a queue with the entries it holds around the playing item`() = runTest {
        val random = Random(7)
        repeat(300) { round ->
            // Few distinct ids, so copies of the playing song and of others are common.
            val size = random.nextInt(1, 12)
            val queue = MutableList(size) { item("${random.nextInt(8)}") }
            val current = queue.random(random)
            val before = queue.toList()
            val order = before.indices.shuffled(random)
            nextChanges = 0
            val player = player(queue, current)

            assertTrue(ShuffleQueuePlayerOps.arrange(entriesOf(before, current), order) { player })

            assertTrue(order.indices.all { queue[it] === before[order[it]] }, "round $round")
            assertTrue(nextChanges <= 1, "round $round: $nextChanges changes")
        }
    }

    @Test
    fun `songs added or skipped to while a long queue is mixed stay, and a new queue ends it`() = runTest {
        val current = item("current")
        val library = List(2_000) { item("$it") }
        val added = item("added")
        val queue = mutableListOf(current)
        val player = player(queue, current)
        val edited = async { ShuffleQueuePlayerOps.replaceAroundCurrent(entriesOf(queue, current), emptyList(), library) { player } }
        while (queue.size == 1) yield()
        assertTrue(queue.size < library.size)
        queue.add(added)

        assertTrue(edited.await())
        assertEquals(library.map { it.mediaId }, (queue - added - current).ids())
        assertSame(added, queue.last())

        val next = listOf(item("other"))
        val replaced = async {
            ShuffleQueuePlayerOps.replaceAroundCurrent(entriesOf(queue, current), emptyList(), library.reversed()) { player }
        }
        while (queue.size > library.size) yield()
        queue.clear()
        queue.addAll(next)

        assertFalse(replaced.await())
        assertEquals(next, queue)
    }

    @Test
    fun `removing songs from a long mixed queue takes one edit on each side of the playing song`() {
        val current = item("local-current")
        val queue = MutableList(10_000) { item(if (it % 2 == 0) "server-$it" else "local-$it") }
        queue.add(5_000, current)
        val expected = queue.filterNot { it.mediaId.startsWith("server-") }
        val player = player(queue, current)

        ShuffleQueuePlayerOps.removeItems(player) { it.mediaId.startsWith("server-") }

        assertEquals(expected, queue)
        verify(exactly = 2) { player.replaceMediaItems(any(), any(), any()) }
        verify(exactly = 0) {
            player.removeMediaItems(any(), any())
            player.setMediaItems(any<List<MediaItem>>(), any(), any())
            player.pause()
        }
    }

    @Test
    fun `the next song kept plays when the playing one is removed`() {
        val current = item("server-current")
        val queue = mutableListOf(item("a"), item("server-1"), current, item("server-2"), item("b"), item("c"))
        val player = player(queue, current)

        ShuffleQueuePlayerOps.removeItems(player) { it.mediaId.startsWith("server-") }

        verify(exactly = 1) { player.setMediaItems(match<List<MediaItem>> { it.ids() == listOf("a", "b", "c") }, 1, 0L) }
        verify(exactly = 0) { player.pause() }
    }

    @Test
    fun `playback pauses on the first song when nothing follows the removed one`() {
        val current = item("server-current")
        val player = player(mutableListOf(item("a"), item("b"), current), current)

        ShuffleQueuePlayerOps.removeItems(player) { it.mediaId.startsWith("server-") }

        verifyOrder {
            player.pause()
            player.setMediaItems(match<List<MediaItem>> { it.ids() == listOf("a", "b") }, 0, 0L)
        }
    }

    @Test
    fun `a queue that held only removed songs is stopped and cleared`() {
        val current = item("server-current")
        val player = player(mutableListOf(current, item("server-1")), current)

        ShuffleQueuePlayerOps.removeItems(player) { it.mediaId.startsWith("server-") }

        verifyOrder {
            player.stop()
            player.clearMediaItems()
        }
    }

    @Test
    fun `a queue ExoPlayer shuffles is put in the order it plays in around the playing song`() = runTest {
        val queue = MutableList(5) { item("$it") }
        val current = queue[1]
        val player = player(queue, current)
        val order = listOf(3, 1, 4, 0, 2)
        val timeline = object : Timeline() {
            override fun getWindowCount() = queue.size
            override fun getFirstWindowIndex(shuffleModeEnabled: Boolean) = order.first()
            override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean) =
                order.getOrElse(order.indexOf(windowIndex) + 1) { C.INDEX_UNSET }
            override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long) = window
            override fun getPeriodCount() = 0
            override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean) = period
            override fun getIndexOfPeriod(uid: Any) = C.INDEX_UNSET
            override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex
        }

        ShuffleQueuePlayerOps.arrange(entriesOf(queue, current), timeline.shuffledPlayOrder()) { player }

        assertEquals(listOf("3", "1", "4", "0", "2"), queue.ids())
        assertSame(current, queue[1])
    }

    private fun List<MediaItem>.ids(): List<String> = map { it.mediaId }

    @Test
    fun `native shuffle stands in only when no app controller can reorder the queue`() {
        // The app reports what it already applied to the queue.
        assertFalse(shouldUseNativeShuffle(shuffleEnabled = true, appliedByApp = true, appControllerConnected = true))
        // A notification or widget toggle, with and without the app behind it.
        assertFalse(shouldUseNativeShuffle(shuffleEnabled = true, appliedByApp = false, appControllerConnected = true))
        assertTrue(shouldUseNativeShuffle(shuffleEnabled = true, appliedByApp = false, appControllerConnected = false))
        assertFalse(shouldUseNativeShuffle(shuffleEnabled = false, appliedByApp = false, appControllerConnected = false))
    }

    @Test
    fun `does not mutate a queue after the playing item changes`() = runTest {
        val current = item("current")
        val queue = mutableListOf(current)
        val player = player(queue, current)
        val readBefore = QueueEntries(listOf(item("different")), currentIndex = 0)
        assertFalse(ShuffleQueuePlayerOps.replaceAroundCurrent(readBefore, emptyList(), listOf(item("next"))) { player })
        verify(exactly = 0) {
            player.replaceMediaItems(any(), any(), any())
            player.addMediaItems(any<Int>(), any<List<MediaItem>>())
            player.removeMediaItems(any(), any())
        }
    }
}
