package com.pixel.player.data.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SongIdMoveBatchTest {

    private val swap = SongIdMoveBatch(
        "swap",
        listOf(SongIdMove("1", "2", "First", 100L), SongIdMove("2", "1", "Second", 200L))
    )

    private fun item(id: String, title: String, durationMs: Long) =
        PlaybackQueueItemSnapshot(mediaId = id, uri = "media/$id", title = title, durationMs = durationMs)

    private fun PlaybackQueueSnapshot.moved(vararg batches: SongIdMoveBatch) =
        withNewSongIds(batches.toList()) { item, newId -> item.copy(mediaId = newId, uri = "media/$newId") }

    @Test
    fun `a saved queue keeps its songs when their ids swap, however often it is applied`() {
        val saved = PlaybackQueueSnapshot(
            items = listOf(item("1", "First", 100L), item("2", "Second", 200L), item("9", "Other", 300L)),
            currentMediaId = "2",
            currentIndex = 1,
            currentPositionMs = 50L,
            radioSeedId = "1"
        )
        val expected = saved.copy(
            items = listOf(item("2", "First", 100L), item("1", "Second", 200L), item("9", "Other", 300L)),
            currentMediaId = "1",
            radioSeedId = "2"
        )

        assertEquals(expected, saved.moved(swap))
        assertEquals(expected, saved.moved(swap).moved(swap))
    }

    @Test
    fun `a song retagged since it was queued still moves`() {
        assertEquals("2", swap.newIdOf("1", "Old title", 100L))
    }

    @Test
    fun `later moves build on earlier ones`() {
        val later = SongIdMoveBatch("later", listOf(SongIdMove("2", "7", "First", 100L)))

        assertEquals("7", listOf(swap, later).newIdOf("1", "First", 100L))
        assertEquals("1", listOf(swap, later).newIdOf("2", "Second", 200L))
    }
}
