package com.lostf1sh.pixelplayeross.utils

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ShuffleQueuePlayerOpsTest {
    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun player(queue: MutableList<MediaItem>, playingItem: MediaItem): Player = mockk<Player>(relaxed = true) {
        every { currentMediaItemIndex } answers { queue.indexOfFirst { it === playingItem } }
        every { currentMediaItem } returns playingItem
        every { mediaItemCount } answers { queue.size }
        every { currentPosition } returns 47_000L
        every { playWhenReady } returns false
        every { moveMediaItem(any(), any()) } answers {
            queue.add(secondArg(), queue.removeAt(firstArg()))
        }
        every { replaceMediaItems(any(), any(), any()) } answers {
            val from = firstArg<Int>()
            val to = secondArg<Int>()
            assertTrue(queue.subList(from, to).none { it === playingItem }, "Never replace the playing occurrence")
            queue.subList(from, to).clear()
            queue.addAll(from, thirdArg<List<MediaItem>>())
        }
        every { addMediaItems(any<Int>(), any<List<MediaItem>>()) } answers {
            queue.addAll(firstArg(), secondArg<List<MediaItem>>())
        }
    }

    @Test
    fun `expands a nearly finished queue with constant commands and retains paused position`() {
        val current = item("current")
        val queue = mutableListOf(item("old"), current)
        val player = player(queue, current)
        val library = List(10_001) { item("library-$it") }
        assertTrue(ShuffleQueuePlayerOps.replaceAroundCurrent(player, current, 0, emptyList(), library))
        assertEquals(10_002, queue.size)
        assertSame(current, queue.first())
        assertEquals(47_000L, player.currentPosition)
        assertFalse(player.playWhenReady)
        verify(exactly = 1) { player.moveMediaItem(1, 0) }
        verify(exactly = 1) { player.replaceMediaItems(1, 2, library) }
        verify(exactly = 0) { player.setMediaItems(any<List<MediaItem>>(), any(), any()); player.seekTo(any<Long>()); player.play() }
    }

    @Test
    fun `restores original order around the same duplicate occurrence`() {
        val current = item("duplicate")
        val duplicate = item("duplicate")
        val queue = mutableListOf(current, item("later"), duplicate)
        val player = player(queue, current)
        val before = listOf(duplicate, item("earlier"))
        val after = listOf(item("last"))
        assertTrue(ShuffleQueuePlayerOps.replaceAroundCurrent(player, current, 2, before, after))
        assertSame(current, queue[2])
        assertSame(duplicate, queue[0])
        assertEquals(4, queue.size)
    }

    @Test
    fun `anchored shuffle replaces neighbours without moving or restarting current item`() {
        val current = item("current")
        val queue = mutableListOf(item("a"), item("b"), current, item("c"))
        val player = player(queue, current)
        val before = listOf(item("b"), item("a"))
        val after = List(10_000) { item("next-$it") }

        assertTrue(ShuffleQueuePlayerOps.replaceAroundCurrent(player, current, 2, before, after))
        assertSame(current, queue[2])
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
    fun `does not mutate a queue after the playing item changes`() {
        val current = item("current")
        val queue = mutableListOf(current)
        val player = player(queue, current)
        assertFalse(ShuffleQueuePlayerOps.replaceAroundCurrent(player, item("different"), 0, emptyList(), listOf(item("next"))))
        verify(exactly = 0) { player.moveMediaItem(any(), any()); player.replaceMediaItems(any(), any(), any()) }
    }
}
