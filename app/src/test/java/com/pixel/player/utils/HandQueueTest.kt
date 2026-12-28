package com.pixel.player.utils

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.pixel.player.presentation.viewmodel.moveUpcomingItem
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HandQueueTest {
    private val marks = HandQueueMarks()
    private val queue = mutableListOf<MediaItem>()
    private var playing = 0

    private val player = mockk<Player> {
        every { mediaItemCount } answers { queue.size }
        every { currentMediaItemIndex } answers { playing }
        every { getMediaItemAt(any()) } answers { queue[firstArg<Int>()] }
        every { moveMediaItem(any(), any()) } answers { queue.add(secondArg<Int>(), queue.removeAt(firstArg<Int>())) }
        every { replaceMediaItem(any(), any()) } answers { queue[firstArg()] = secondArg() }
    }

    /** Fills the queue with one song per word; those with a `+` were queued by hand. */
    private fun queueOf(songs: String, playing: Int = 0) {
        queue.clear()
        this.playing = playing
        songs.split(' ').filter { it.isNotEmpty() }.forEach { song ->
            val item = MediaItem.Builder().setMediaId(song.removePrefix("+")).build()
            queue += if (song.startsWith("+")) marks.mark(item) else item
        }
    }

    private fun shown(): String =
        queue.joinToString(" ") { (if (marks.isMarked(it)) "+" else "") + it.mediaId }

    private fun placesFor(songs: String, playing: Int = 0): List<Int> {
        queueOf(songs, playing)
        return QueuePlacement.entries.map(player::insertionIndexFor)
    }

    private fun move(from: Int, to: Int) {
        player.moveUpcomingItem(from, queue[from].mediaId, to, queue[to].mediaId)
    }

    @Test
    fun `next, after the songs added by hand, and last are three places`() = marks.use {
        assertEquals(listOf(1, 3, 5), placesFor("a +x +y b c"))
    }

    @Test
    fun `without songs added by hand the first one goes right behind the playing song`() = marks.use {
        assertEquals(listOf(2, 2, 4), placesFor("a b c d", playing = 1))
    }

    @Test
    fun `songs added by hand that have played do not count`() = marks.use {
        assertEquals(listOf(3, 4, 6), placesFor("a +x +y +z b c", playing = 2))
        assertEquals(listOf(5, 5, 6), placesFor("a +x +y b c d", playing = 4))
    }

    @Test
    fun `after a repeated queue started over, songs added by hand further down do not count`() = marks.use {
        assertEquals(listOf(1, 1, 5), placesFor("a b +x +y c"))
    }

    @Test
    fun `at the end of the queue and in an empty one all places are the end`() = marks.use {
        assertEquals(listOf(2, 2, 2), placesFor("a b", playing = 1))
        assertEquals(listOf(2, 3, 3), placesFor("a b +x", playing = 1))
        assertEquals(listOf(0, 0, 0), placesFor(""))
        assertEquals(listOf(2, 2, 2), placesFor("a b", playing = C.INDEX_UNSET))
    }

    @Test
    fun `a removed song added by hand leaves the place behind the others`() = marks.use {
        queueOf("a +x +y b")
        queue.removeAt(1)

        assertEquals(2, player.insertionIndexFor(QueuePlacement.AFTER_ADDED))
    }

    @Test
    fun `a song dragged between songs added by hand becomes one of them`() = marks.use {
        queueOf("a +x +y b c")
        move(from = 4, to = 2)
        assertEquals("a +x +c +y b", shown())

        queueOf("a +x b")
        move(from = 2, to = 1)
        assertEquals("a +b +x", shown())
    }

    @Test
    fun `a song dragged right behind them stays one of the rest`() = marks.use {
        queueOf("a +x +y b c")
        move(from = 4, to = 3)

        assertEquals("a +x +y c b", shown())
        verify(exactly = 0) { player.replaceMediaItem(any(), any()) }
    }

    @Test
    fun `a song added by hand is one of the rest once it is dragged behind other songs`() = marks.use {
        queueOf("a +x +y b c")
        move(from = 1, to = 3)
        assertEquals("a +y b x c", shown())
        assertEquals(2, player.insertionIndexFor(QueuePlacement.AFTER_ADDED))

        queueOf("a +x b")
        move(from = 1, to = 2)
        assertEquals("a b x", shown())
    }

    @Test
    fun `songs added by hand keep their mark while they are sorted`() = marks.use {
        queueOf("a +x +y +z b")
        move(from = 1, to = 3)
        assertEquals("a +y +z +x b", shown())
        move(from = 3, to = 1)
        assertEquals("a +x +y +z b", shown())
        verify(exactly = 0) { player.replaceMediaItem(any(), any()) }
    }

    @Test
    fun `a shuffled order takes them right behind the playing song, wherever that is`() {
        assertEquals(listOf(4, 0, 1, 2, 3), listOf(4, 2, 0, 3, 1).withNextBehind(current = 0, next = listOf(1, 2)))
        assertEquals(listOf(0, 1, 2), listOf(1, 2, 0).withNextBehind(current = 0, next = listOf(1, 2)))
        assertEquals(listOf(2, 1, 0), listOf(2, 1, 0).withNextBehind(current = 1, next = emptyList()))
    }

    @Test
    fun `the order from before shuffle keeps songs added by hand behind the song they follow`() {
        // Entry 1 and 2 were queued by hand behind entry 0, whose own place is the third.
        assertEquals(
            listOf(4, 3, 0, 1, 2, 5),
            orderBeforeShuffle(
                positions = listOf(2, null, null, 1, 0, null),
                queuedByHand = listOf(false, true, true, false, false, false)
            )
        )
        // Their own place from before does not matter while they are queued.
        assertEquals(
            listOf(3, 0, 1, 2),
            orderBeforeShuffle(positions = listOf(1, 3, 2, 0), queuedByHand = listOf(false, true, false, false))
        )
    }

    @Test
    fun `songs added by hand that lead a shuffled queue go by the place of the first`() {
        val queuedByHand = listOf(true, true, false, false)

        assertEquals(listOf(3, 0, 1, 2), orderBeforeShuffle(listOf(1, null, 2, 0), queuedByHand))
        // Without a place they come first, so the rest still plays after them.
        assertEquals(listOf(0, 1, 3, 2), orderBeforeShuffle(listOf(null, null, 2, 0), queuedByHand))
        assertEquals(emptyList<Int>(), orderBeforeShuffle(emptyList(), emptyList()))
    }
}
