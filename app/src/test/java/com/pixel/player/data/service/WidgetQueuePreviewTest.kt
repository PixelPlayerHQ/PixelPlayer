package com.pixel.player.data.service

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class WidgetQueuePreviewTest {

    @Test
    fun `preview starts at the player next index and follows playback order`() {
        val order = mapOf(
            3 to 1,
            1 to 4,
            4 to C.INDEX_UNSET,
        )

        val indices = widgetQueuePreviewIndices(
            firstIndex = 3,
            limit = 4,
            nextIndex = { order[it] ?: C.INDEX_UNSET },
        )

        assertThat(indices).containsExactly(3, 1, 4).inOrder()
    }

    @Test
    fun `preview stops before a repeat cycle duplicates a track`() {
        val indices = widgetQueuePreviewIndices(
            firstIndex = 2,
            limit = 4,
            nextIndex = { current -> if (current == 2) 5 else 2 },
        )

        assertThat(indices).containsExactly(2, 5).inOrder()
    }

    @Test
    fun `preview is empty when player has no next item`() {
        assertThat(
            widgetQueuePreviewIndices(
                firstIndex = C.INDEX_UNSET,
                limit = 4,
                nextIndex = { C.INDEX_UNSET },
            )
        ).isEmpty()
    }

    @Test
    fun `queue item uses media metadata and resolved artwork`() {
        val mediaItem = MediaItem.Builder()
            .setMediaId("42")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Without You")
                    .setArtist("Avicii")
                    .build()
            )
            .build()

        val queueItem = mediaItem.toWidgetQueueItem(
            fallbackArtworkUri = "content://artwork/42",
        )

        assertThat(queueItem?.mediaId).isEqualTo("42")
        assertThat(queueItem?.title).isEqualTo("Without You")
        assertThat(queueItem?.artist).isEqualTo("Avicii")
        assertThat(queueItem?.albumArtUri).isEqualTo("content://artwork/42")
    }

    @Test
    fun `queue item fills blank media metadata from repository fallback`() {
        val mediaItem = MediaItem.Builder()
            .setMediaId("7")
            .build()

        val queueItem = mediaItem.toWidgetQueueItem(
            fallbackTitle = "Fallback title",
            fallbackArtist = "Fallback artist",
        )

        assertThat(queueItem?.title).isEqualTo("Fallback title")
        assertThat(queueItem?.artist).isEqualTo("Fallback artist")
    }

    @Test
    fun `a file opened from another app is listed and can be tapped`() {
        val opened = MediaItem.Builder().setMediaId("external:content://media/external/audio/media/42").build()

        val mediaId = opened.toWidgetQueueItem(fallbackTitle = "Opened")!!.mediaId

        assertThat(playerWith(listOf("7", opened.mediaId), currentIndex = 0).indexOfNextCopy(mediaId, copy = 0))
            .isEqualTo(1)
    }

    @Test
    fun `copies are counted from the song after the current one`() {
        val player = playerWith(listOf("a", "b", "a", "a"), currentIndex = 1)

        assertThat((0..3).map { player.indexOfNextCopy("a", it) }).containsExactly(2, 3, 0, 2).inOrder()
        assertThat(player.indexOfNextCopy("gone", 0)).isNull()
    }

    private fun playerWith(ids: List<String>, currentIndex: Int) = mockk<Player> {
        every { currentMediaItemIndex } returns currentIndex
        every { mediaItemCount } returns ids.size
        every { getMediaItemAt(any()) } answers { MediaItem.Builder().setMediaId(ids[firstArg()]).build() }
    }

    @Test
    fun `queue item uses display title when canonical title is absent`() {
        val mediaItem = MediaItem.Builder()
            .setMediaId("9")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setDisplayTitle("Display title")
                    .build()
            )
            .build()

        assertThat(mediaItem.toWidgetQueueItem()?.title).isEqualTo("Display title")
    }
}
