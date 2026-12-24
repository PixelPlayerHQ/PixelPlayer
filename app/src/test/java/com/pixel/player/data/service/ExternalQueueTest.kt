package com.pixel.player.data.service

import androidx.media3.common.MediaItem
import com.pixel.player.data.model.Song
import com.pixel.player.data.shuffle.ShuffleRules
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExternalQueueTest {

    private val items = List(50) { MediaItem.Builder().setMediaId("$it").build() }
    private val ids = items.map { it.mediaId }

    private suspend fun order(chosenIndex: Int?, keepsOn: Boolean) =
        orderExternalQueue(items, chosenIndex, keepsOn, ShuffleRules.NONE) { Song.emptySong().copy(id = it.mediaId) }

    @Test
    fun `an album from the car plays in order from the chosen song when shuffle does not stay on`() = runTest {
        val queue = order(chosenIndex = 7, keepsOn = false)

        assertFalse(queue.isShuffled)
        assertEquals(ids, queue.items.map { it.mediaId })
        assertEquals(7, queue.startIndex)
    }

    @Test
    fun `an album from the car is mixed behind the chosen song when shuffle stays on`() = runTest {
        val queue = order(chosenIndex = 7, keepsOn = true)

        assertTrue(queue.isShuffled)
        assertEquals("7", queue.items[queue.startIndex].mediaId)
        assertEquals(ids.toSet(), queue.items.mapTo(HashSet()) { it.mediaId })
        assertEquals(ids.size, queue.items.size)
        assertNotEquals(ids - "7", queue.items.map { it.mediaId } - "7")
    }

    @Test
    fun `a shuffle asked for by an automation is mixed even while shuffle is off`() = runTest {
        val queue = order(chosenIndex = null, keepsOn = false)

        assertTrue(queue.isShuffled)
        assertEquals(0, queue.startIndex)
        assertEquals(ids.toSet(), queue.items.mapTo(HashSet()) { it.mediaId })
        assertNotEquals(ids, queue.items.map { it.mediaId })
    }
}
