package com.pixel.player.presentation.viewmodel

import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import com.pixel.player.data.model.Song
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueUndoStateHolderTest {
    private val items = ('a'..'f').map { MediaItem.Builder().setMediaId("$it").build() }.toMutableList()
    private var currentIndex = 0
    private var uiState = PlayerUiState(
        currentPlaybackQueue = items
            .map { Song.emptySong().copy(id = it.mediaId) }
            .toImmutableList()
    )
    private val holder = QueueUndoStateHolder()

    private val controller = mockk<MediaController> {
        every { mediaItemCount } answers { items.size }
        every { currentMediaItemIndex } answers { currentIndex }
        every { getMediaItemAt(any()) } answers { items[firstArg<Int>()] }
        every { removeMediaItem(any()) } answers {
            items.removeAt(firstArg<Int>())
            if (firstArg<Int>() < currentIndex) currentIndex--
        }
        every { addMediaItem(any<Int>(), any()) } answers {
            items.add(firstArg(), secondArg())
        }
    }

    private fun TestScope.remove(songId: String) = holder.removeSongFromQueue(
        scope = backgroundScope,
        mediaController = controller,
        songId = songId,
        getUiState = { uiState },
        updateUiState = { uiState = it(uiState) }
    )

    private fun undo() = holder.undoRemoveSongFromQueue(
        mediaController = controller,
        getUiState = { uiState },
        updateUiState = { uiState = it(uiState) }
    )

    @Test
    fun `undo puts the same entry back where it was`() = runTest {
        val entry = items[3]

        remove("d")
        assertEquals(listOf("a", "b", "c", "e", "f"), items.map { it.mediaId })
        undo()

        assertEquals(listOf("a", "b", "c", "d", "e", "f"), items.map { it.mediaId })
        assertSame(entry, items[3])
    }

    @Test
    fun `a song that was still to come plays after the undo even when the queue was shuffled`() = runTest {
        remove("c")
        items.reverse()
        currentIndex = 4

        undo()

        assertEquals(listOf("f", "e", "d", "b", "a", "c"), items.map { it.mediaId })
    }

    @Test
    fun `nothing comes back once the offer to undo is gone`() = runTest {
        remove("c")
        holder.hideQueueItemUndoBar { uiState = it(uiState) }

        undo()

        assertEquals(listOf("a", "b", "d", "e", "f"), items.map { it.mediaId })
    }
}
