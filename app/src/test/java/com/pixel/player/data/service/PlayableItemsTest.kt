package com.pixel.player.data.service

import android.net.Uri
import androidx.media3.common.MediaItem
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class PlayableItemsTest {

    @Test
    fun `items without a source are left out and the start moves to the next one`() {
        val requested = listOf(mediaItem("gone"), playable("1"), mediaItem("radio:gone"), playable("2"))

        fun startOf(index: Int) = playableItems(requested, index).let { it.items[it.startIndex].mediaId }

        assertEquals(listOf("1", "2"), playableItems(requested).items.map { it.mediaId })
        assertEquals(listOf("1", "1", "2", "2"), requested.indices.map(::startOf))
        assertEquals("1", startOf(-1))
    }

    @Test
    fun `a request with nothing to play is refused instead of reaching the player`() {
        assertThrows<IllegalArgumentException> { playableItems(listOf(mediaItem("gone"), mediaItem(""))) }
        // Clearing the queue is not such a request.
        assertEquals(0, playableItems(emptyList()).items.size)
    }

    private fun playable(mediaId: String) =
        mediaItem(mediaId).buildUpon().setUri(mockk<Uri>()).build()

    private fun mediaItem(mediaId: String): MediaItem = MediaItem.Builder().setMediaId(mediaId).build()
}
