package com.pixel.player.data.service

import androidx.media3.common.MediaItem
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.presentation.viewmodel.originalPositions
import com.pixel.player.utils.orderBeforeShuffle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SavedQueueTest {

    private fun entries(vararg ids: String) = ids.map { MediaItem.Builder().setMediaId(it).build() }

    private fun saved(id: String, originalPosition: Int? = null) =
        PlaybackQueueItemSnapshot(mediaId = id, uri = "content://media/$id", originalPosition = originalPosition)

    private fun build(
        entries: List<MediaItem>,
        playOrder: List<Int>? = null,
        originalPositions: List<Int?>? = null
    ) = savedQueueOf(entries, playOrder, originalPositions) { item, position ->
        saved(item.mediaId, position).takeIf { it.mediaId != "unsaveable" }
    }

    private fun List<PlaybackQueueItemSnapshot>.ids() = map { it.mediaId }

    @Test
    fun `a queue the app shuffled comes back in its order from before`() {
        val album = listOf("1", "2", "3", "4", "5").map { saved(it).toSong() }
        // "3" was removed and "added" was queued after shuffle was turned on.
        val shuffled = entries("4", "added", "1", "5", "2")
        val positions = originalPositions(album, null, shuffled.map { it.mediaId to null })

        val queue = build(shuffled, originalPositions = positions)

        assertEquals(listOf("4", "added", "1", "5", "2"), queue.items.ids())
        assertEquals(listOf("1", "2", "4", "5", "added"), queue.items.inOriginalOrder().ids())
    }

    @Test
    fun `a queue ExoPlayer shuffles is saved in the order it plays in`() {
        val queue = build(entries("a", "b", "c", "d"), playOrder = listOf(2, 0, 3, 1))

        assertEquals(listOf("c", "a", "d", "b"), queue.items.ids())
        assertEquals(0, queue.indexOf(playerIndex = 2))
        assertEquals(3, queue.indexOf(playerIndex = 1))
        assertEquals(listOf("a", "b", "c", "d"), queue.items.inOriginalOrder().ids())
    }

    @Test
    fun `each copy of a song goes back to its own place after a restart`() {
        // Shuffle put the second "a" first; "x" had been removed before it was saved.
        val snapshot = PlaybackQueueSnapshot(
            items = listOf(saved("a", 3), saved("c", 4), saved("a", 0), saved("b", 2)),
            shuffleEnabled = true
        ).withOriginalPositionsAsIndices()
        val original = snapshot.items.inOriginalOrder().toOriginalQueueOrder()

        val positions = originalPositions(
            original = original.songs,
            originalPlaylistIds = original.playlistIds,
            queued = snapshot.items.map { it.mediaId to it.playlistId },
            savedPositions = snapshot.items.map { it.originalPosition }
        )

        assertEquals(listOf("a", "b", "a", "c"), original.songs.map { it.id })
        assertEquals(listOf(2, 3, 0, 1), positions)
    }

    @Test
    fun `after a restart songs queued by hand still follow their song when shuffle goes off`() {
        // "b" plays, "x" and a second "c" were queued by hand while the album was shuffled.
        val snapshot = PlaybackQueueSnapshot(
            items = listOf(
                saved("b", 1),
                saved("x").copy(queuedByHandAtMs = 1L),
                saved("c").copy(queuedByHandAtMs = 2L),
                saved("d", 3),
                saved("c", 2),
                saved("a", 0)
            ),
            shuffleEnabled = true
        ).withOriginalPositionsAsIndices()
        val original = snapshot.items.inOriginalOrder().toOriginalQueueOrder()
        val queuedByHand = snapshot.items.map { it.queuedByHandAtMs != null }

        val positions = originalPositions(
            original = original.songs,
            originalPlaylistIds = original.playlistIds,
            queued = snapshot.items.map { it.mediaId to it.playlistId },
            savedPositions = snapshot.items.map { it.originalPosition },
            queuedByHand = queuedByHand
        )

        assertEquals(listOf(5, 0, 1, 2, 4, 3), orderBeforeShuffle(positions, queuedByHand))
    }

    @Test
    fun `an entry that cannot be saved does not shift the current one`() {
        val queue = build(entries("a", "unsaveable", "a", "b"))

        assertEquals(listOf("a", "a", "b"), queue.items.ids())
        assertNull(queue.indexOf(playerIndex = 1))
        assertEquals(1, queue.indexOf(playerIndex = 2))
    }

    @Test
    fun `an order from before shuffle is not made up for a queue saved without one`() {
        assertEquals(emptyList<PlaybackQueueItemSnapshot>(), listOf(saved("b"), saved("a")).inOriginalOrder())
    }

    @Test
    fun `playback starts at the saved copy of a song, or finds it by id`() {
        val items = listOf(saved("a"), saved("b"), saved("a"))

        assertEquals(2, PlaybackQueueSnapshot(items, currentMediaId = "a", currentIndex = 2).startIndex())
        assertEquals(1, PlaybackQueueSnapshot(items, currentMediaId = "b", currentIndex = 2).startIndex())
        assertEquals(0, PlaybackQueueSnapshot(items, currentMediaId = "gone", currentIndex = 9).startIndex())
    }

    @Test
    fun `only music that stopped a moment ago goes on when Android restarts the service`() {
        val savedAt = 1_750_000_000_000L
        val playing = PlaybackQueueSnapshot(listOf(saved("a")), playWhenReady = true, savedAtEpochMs = savedAt)

        assertTrue(playing.wasInterruptedRecently(savedAt + 30_000L))
        assertFalse(playing.wasInterruptedRecently(savedAt + 60 * 60_000L))
        // The clock was set back since: nothing tells how long ago it was.
        assertFalse(playing.wasInterruptedRecently(savedAt - 1L))
        assertFalse(playing.copy(playWhenReady = false).wasInterruptedRecently(savedAt + 30_000L))
    }
}
