package com.pixel.player.presentation.viewmodel

import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import com.pixel.player.data.model.Song
import com.pixel.player.utils.HandQueueMarks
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

    private fun queueOf(vararg ids: String) {
        items.clear()
        items += ids.map { MediaItem.Builder().setMediaId(it).build() }
        uiState = PlayerUiState(
            currentPlaybackQueue = ids.map { Song.emptySong().copy(id = it) }.toImmutableList()
        )
    }

    private fun TestScope.remove(songId: String, queueIndex: Int? = null) = holder.removeSongFromQueue(
        scope = backgroundScope,
        mediaController = controller,
        songId = songId,
        queueIndex = queueIndex,
        getUiState = { uiState },
        updateUiState = { uiState = it(uiState) }
    )

    private fun undo() = holder.undoRemoveSongFromQueue(
        mediaController = controller,
        getUiState = { uiState },
        updateUiState = { uiState = it(uiState) }
    )

    @Test
    fun `a song that was still to come plays after the undo even when the queue was shuffled`() = runTest {
        remove("c")
        items.reverse()
        currentIndex = 4

        undo()

        assertEquals(listOf("f", "e", "d", "b", "a", "c"), items.map { it.mediaId })
    }

    @Test
    fun `the swiped copy of a repeated song goes and comes back in its place`() = runTest {
        queueOf("x", "a", "x", "b", "x")
        val swiped = items[2]

        remove("x", queueIndex = 2)
        assertEquals(listOf("x", "a", "b", "x"), items.map { it.mediaId })
        undo()

        assertEquals(listOf("x", "a", "x", "b", "x"), items.map { it.mediaId })
        assertSame(swiped, items[2])
    }

    @Test
    fun `an outdated position removes the nearest copy that is not playing`() = runTest {
        queueOf("x", "a", "b", "c", "x")

        remove("x", queueIndex = 1)
        assertEquals(listOf("x", "a", "b", "c"), items.map { it.mediaId })

        remove("x", queueIndex = 1)
        assertEquals(listOf("x", "a", "b", "c"), items.map { it.mediaId })
    }

    @Test
    fun `a song that comes back does not split the songs queued by hand meanwhile`() = runTest {
        val marks = HandQueueMarks()
        marks.use {
            remove("b")
            items.addAll(1, listOf("x", "y").map { marks.mark(MediaItem.Builder().setMediaId(it).build()) })

            undo()

            assertEquals(listOf("a", "x", "y", "b", "c", "d", "e", "f"), items.map { it.mediaId })
        }
    }

    @Test
    fun `a song queued by hand comes back next to the others although fewer are left`() = runTest {
        val marks = HandQueueMarks()
        marks.use {
            queueOf("a", "x", "y", "z", "b", "c")
            (1..3).forEach { marks.mark(items[it]) }
            remove("z")
            // Another one was removed since, for example with its file.
            items.removeAt(2)

            undo()

            assertEquals(listOf("a", "x", "z", "b", "c"), items.map { it.mediaId })
        }
    }

    @Test
    fun `a song queued by hand comes back to its old place after a jump to an earlier song`() = runTest {
        for (jumpsBeforeRemoval in listOf(true, false)) {
            val marks = HandQueueMarks()
            marks.use {
                queueOf("a", "b", "h", "c")
                marks.mark(items[2])
                currentIndex = if (jumpsBeforeRemoval) 0 else 1
                remove("h")
                currentIndex = 0

                undo()

                assertEquals(listOf("a", "b", "h", "c"), items.map { it.mediaId })
            }
        }
    }

    @Test
    fun `nothing comes back once the offer to undo is gone`() = runTest {
        remove("c")
        holder.hideQueueItemUndoBar { uiState = it(uiState) }

        undo()

        assertEquals(listOf("a", "b", "d", "e", "f"), items.map { it.mediaId })
    }
}
