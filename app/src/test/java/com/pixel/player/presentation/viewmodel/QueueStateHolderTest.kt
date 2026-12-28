package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueStateHolderTest {

    private fun song(id: String) = Song(
        id = id,
        title = id,
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = "/music/$id.mp3",
        contentUriString = "content://media/$id",
        albumArtUriString = null,
        duration = 180_000L,
        mimeType = "audio/mpeg",
        bitrate = null,
        sampleRate = null
    )

    @Test
    fun `original order keeps the playlist of each entry by position`() {
        val holder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))

        holder.setOriginalQueueOrder(listOf(song("x"), song("a"), song("x")), listOf(null, "p", "p"))

        assertEquals(listOf(null, "p", "p"), holder.originalQueuePlaylistIds)
    }

    @Test
    fun `removing the copy added by hand leaves the playlist's copy at its own place`() {
        val positions = originalPositions(
            original = listOf(song("x"), song("a"), song("x")),
            originalPlaylistIds = listOf(null, "p", "p"),
            queued = listOf("x" to "p", "new" to null, "a" to "p")
        )

        assertEquals(listOf(2, null, 1), positions)
    }

    @Test
    fun `a saved position from another order does not take the place of a different entry`() {
        val positions = originalPositions(
            original = listOf(song("a"), song("b"), song("a")),
            originalPlaylistIds = listOf("p", "p", null),
            queued = listOf("a" to null, "b" to "p", "a" to "p"),
            savedPositions = listOf(0, 9, 1)
        )

        assertEquals(listOf(2, 1, 0), positions)
    }

    @Test
    fun `the queue's own copy of a song keeps its place when one was queued by hand before it`() {
        val positions = originalPositions(
            original = listOf(song("a"), song("b"), song("x")),
            originalPlaylistIds = listOf(null, null, null),
            queued = listOf("a" to null, "x" to null, "x" to null, "b" to null),
            queuedByHand = listOf(false, true, false, false)
        )

        assertEquals(listOf(0, null, 2, 1), positions)
    }

    @Test
    fun `waiting for the whole queue includes one started meanwhile`() = runTest {
        val holder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
        val restore = Job()
        holder.trackQueueRestore(restore)
        val waiting = launch { holder.awaitRestoredQueue() }
        runCurrent()

        val attachment = Job()
        holder.trackQueueAttach(attachment)
        restore.complete()
        runCurrent()
        assertTrue(holder.isQueueIncomplete)
        assertFalse(waiting.isCompleted)

        attachment.complete()
        runCurrent()
        assertFalse(holder.isQueueIncomplete)
        assertTrue(waiting.isCompleted)
    }

    @Test
    fun `playlist ids that do not line up with the original order are dropped`() {
        val holder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
        holder.setOriginalQueueOrder(listOf(song("a")), listOf("p"))

        holder.setOriginalQueueOrder(listOf(song("a"), song("b")), listOf("p"))

        assertNull(holder.originalQueuePlaylistIds)
    }

    @Test
    fun `shuffled playback keeps the playlist of every original entry`() = runTest {
        val holder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
        val songs = listOf(song("a"), song("b"), song("c"))

        holder.prepareShuffledQueueSuspending(songs, playlistId = "p")

        assertEquals(songs, holder.originalQueueOrder)
        assertEquals(listOf("p", "p", "p"), holder.originalQueuePlaylistIds)
    }

    @Test
    fun `libraryShuffleSource loads sampled song ids without materializing getAllSongsOnce`() = runTest {
        val repository = mockk<MusicRepository>()
        val playing = song("2")
        coEvery { repository.getSongIdsSorted(SortOption.SongDefaultOrder, StorageFilter.ALL) } returns listOf(1L, 2L, 3L)
        coEvery { repository.getSongsByIdsOnce(listOf("1", "3")) } returns listOf(song("3"), song("1"))
        val holder = QueueStateHolder(repository, mockk(relaxed = true))

        val result = holder.libraryShuffleSource(playing)

        assertEquals(listOf("1", "2", "3"), result.map { it.id })
        assertSame(playing, result[1])
        coVerify(exactly = 0) { repository.getAllSongsOnce() }
    }

    @Test
    fun `setOriginalQueueOrder reuses ImmutableList without copying and isolates mutable lists`() {
        val holder = QueueStateHolder(mockk(relaxed = true), mockk(relaxed = true))
        val immutableQueue = persistentListOf(song("a"), song("b"))

        holder.setOriginalQueueOrder(immutableQueue, listOf("p", "p"))

        assertSame(immutableQueue, holder.originalQueueOrder)
        assertEquals(listOf("p", "p"), holder.originalQueuePlaylistIds)

        val mutableQueue = mutableListOf(song("x"), song("y"))
        holder.setOriginalQueueOrder(mutableQueue, null)
        mutableQueue.add(song("z"))

        assertEquals(listOf("x", "y"), holder.originalQueueOrder.map { it.id })
    }
}
