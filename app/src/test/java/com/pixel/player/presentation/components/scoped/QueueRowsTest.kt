package com.pixel.player.presentation.components.scoped

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Queues are written as one letter per song, so "aba" has the song "a" twice. */
class QueueRowsTest {

    private val state = QueueRowsState()

    /** Shows [queue] from the song at [playing] on, as with the queue history hidden. */
    private fun show(queue: String, playing: Int = 0): QueueRows =
        state.rowsFor(songs(queue).drop(playing), playing)

    private fun songs(queue: String): List<Song> = queue.map { Song.emptySong().copy(id = it.toString()) }

    private fun QueueRows.keys(): List<Long> = List(size) { keyAt(it) }

    private fun QueueRows.ids(): String = (0 until size).joinToString("") { songAt(it).id }

    @Test
    fun `the next song only takes the first row away`() {
        val before = show("abcd").keys()

        assertThat(show("abcd", playing = 1).keys()).isEqualTo(before.drop(1))
    }

    @Test
    fun `the previous song adds a row of its own above the others`() {
        val before = show("abcd", playing = 2).keys()

        val after = show("abcd", playing = 1).keys()

        assertThat(after.drop(1)).isEqualTo(before)
        assertThat(after).containsNoDuplicates()
    }

    @Test
    fun `starting over after the last song keeps the row of the last song`() {
        val last = show("abcd", playing = 3).keyAt(0)

        val rows = show("abcd", playing = 0)

        assertThat(rows.keyAt(3)).isEqualTo(last)
        assertThat(rows.keys()).containsNoDuplicates()
    }

    @Test
    fun `shuffling moves the rows with their songs`() {
        val rows = show("abcd")
        val keyOf = List(rows.size) { rows.songAt(it).id to rows.keyAt(it) }.toMap()

        val shuffled = show("acdb")

        assertThat(shuffled.keys()).isEqualTo("acdb".map { keyOf.getValue(it.toString()) })
    }

    @Test
    fun `undoing a removal leaves the other rows as they are`() {
        val before = show("abcd").keys()

        assertThat(show("acd").keys()).containsExactly(before[0], before[2], before[3]).inOrder()
        val restored = show("abcd").keys()

        assertThat(listOf(restored[0], restored[2], restored[3])).containsExactly(before[0], before[2], before[3]).inOrder()
        assertThat(restored).containsNoDuplicates()
        // The removed row is gone for good, with whatever swipe it was left in.
        assertThat(restored[1]).isNotIn(before)
    }

    @Test
    fun `a song queued twice has two rows`() {
        val before = show("abac").keys()
        assertThat(before).containsNoDuplicates()

        assertThat(show("abac", playing = 1).keys()).isEqualTo(before.drop(1))
        assertThat(show("abaca").keys()).containsNoDuplicates()
    }

    @Test
    fun `of two rows with the same song the removed one goes`() {
        val before = show("aab").keys()

        state.expectRemoval(before[1])

        assertThat(show("ab").keys()).containsExactly(before[0], before[2]).inOrder()
    }

    @Test
    fun `an announced removal that never happens has no effect on a later one`() {
        val before = show("abcd").keys()
        state.expectRemoval(before[1])

        assertThat(show("abcd", playing = 1).keys()).isEqualTo(before.drop(1))
        assertThat(show("abd", playing = 1).keys()).containsExactly(before[1], before[3]).inOrder()
    }

    @Test
    fun `a dragged row takes its new place before the queue does`() {
        val before = show("abcde", playing = 1)
        val keys = before.keys()

        state.move(fromKey = keys[3], toKey = keys[2])
        state.move(fromKey = keys[3], toKey = keys[1])
        val dragged = show("abcde", playing = 1)

        assertThat(dragged.ids()).isEqualTo("becd")
        assertThat(dragged.keys()).containsExactly(keys[0], keys[3], keys[1], keys[2]).inOrder()
        assertThat(dragged.queueIndexAt(1)).isEqualTo(4)
        assertThat(state.drop()).isEqualTo(QueueMove(from = 4, to = 2))
    }

    @Test
    fun `a dropped row stays in place when the queue takes over the order`() {
        val keys = show("abcd").keys()
        state.move(fromKey = keys[1], toKey = keys[3])
        val dragged = show("abcd").keys()
        state.drop()

        val rows = show("acdb")

        assertThat(rows.keys()).isEqualTo(dragged)
        assertThat(rows.isReordered).isFalse()
        assertThat(rows.queueIndexAt(3)).isEqualTo(3)
    }

    @Test
    fun `a second drag works like the first`() {
        val keys = show("abcde").keys()
        state.move(fromKey = keys[1], toKey = keys[2])
        assertThat(state.drop()).isEqualTo(QueueMove(from = 1, to = 2))
        show("acbde")

        state.move(fromKey = keys[4], toKey = keys[3])
        state.move(fromKey = keys[4], toKey = keys[1])
        state.move(fromKey = keys[4], toKey = keys[2])

        assertThat(show("acbde").ids()).isEqualTo("aecbd")
        assertThat(state.drop()).isEqualTo(QueueMove(from = 4, to = 1))
    }

    @Test
    fun `a drag works after the song changed`() {
        show("abcde")
        val keys = show("abcde", playing = 1).keys()

        state.move(fromKey = keys[3], toKey = keys[1])

        assertThat(show("abcde", playing = 1).ids()).isEqualTo("becd")
        assertThat(state.drop()).isEqualTo(QueueMove(from = 4, to = 2))
    }

    @Test
    fun `a song change during a drag never moves another song`() {
        val keys = show("abcde").keys()
        state.move(fromKey = keys[4], toKey = keys[2])

        val rows = show("abcde", playing = 1)
        assertThat(rows.ids()).isEqualTo("bcde")
        assertThat(rows.keys()).isEqualTo(keys.drop(1))

        // The finger is still down and drags on from where the row now is.
        state.move(fromKey = keys[4], toKey = keys[3])
        assertThat(show("abcde", playing = 1).ids()).isEqualTo("bced")
        assertThat(state.drop()).isEqualTo(QueueMove(from = 4, to = 3))
    }

    @Test
    fun `letting go right after a song change moves nothing`() {
        val keys = show("abcde").keys()
        state.move(fromKey = keys[4], toKey = keys[2])
        show("abcde", playing = 1)

        assertThat(state.drop()).isNull()
    }

    @Test
    fun `new details of a song do not interrupt a drag`() {
        val keys = show("abcd").keys()
        state.move(fromKey = keys[3], toKey = keys[1])

        val detailed = songs("abcd").map { it.copy(lyrics = "la") }
        val rows = state.rowsFor(detailed, 0)

        assertThat(rows.ids()).isEqualTo("adbc")
        assertThat(rows.songAt(0).lyrics).isEqualTo("la")
        assertThat(state.drop()).isEqualTo(QueueMove(from = 3, to = 1))
    }

    @Test
    fun `a row dragged back to where it was moves nothing`() {
        val keys = show("abcd").keys()
        state.move(fromKey = keys[1], toKey = keys[2])
        state.move(fromKey = keys[1], toKey = keys[2])

        assertThat(state.drop()).isNull()
        assertThat(show("abcd").isReordered).isFalse()
    }

    @Test
    fun `a move the queue refuses is taken back`() {
        val keys = show("abcd").keys()
        state.move(fromKey = keys[1], toKey = keys[2])
        state.drop()
        assertThat(show("abcd").ids()).isEqualTo("acbd")

        state.discardDrag()

        val rows = show("abcd")
        assertThat(rows.ids()).isEqualTo("abcd")
        assertThat(rows.keys()).isEqualTo(keys)
    }

    @Test
    fun `no sequence of changes gives two rows the same key or a row another song's key`() {
        val random = Random(20_240_607)
        var queue = "aabbcdefga"
        var playing = 0
        val songOfKey = HashMap<Long, String>()

        fun check(rows: QueueRows, change: String) {
            assertWithMessage("rows after $change").that(rows.size).isEqualTo(queue.length - playing)
            assertWithMessage("keys after $change").that(rows.keys()).containsNoDuplicates()
            for (row in 0 until rows.size) {
                val id = rows.songAt(row).id
                assertWithMessage("song of a key after $change")
                    .that(songOfKey.getOrPut(rows.keyAt(row)) { id }).isEqualTo(id)
            }
        }

        check(show(queue, playing), "the start")
        repeat(3_000) {
            val change = random.nextInt(8)
            when (change) {
                0 -> playing = (playing + 1) % queue.length
                1 -> playing = (playing - 1).coerceAtLeast(0)
                2 -> queue = queue.take(playing + 1) + queue.drop(playing + 1).toList().shuffled(random).joinToString("")
                3 -> if (queue.length > playing + 2) {
                    val removed = random.nextInt(playing + 1, queue.length)
                    if (random.nextBoolean()) state.expectRemoval(show(queue, playing).keyAt(removed - playing))
                    queue = queue.removeRange(removed, removed + 1)
                }
                4 -> {
                    val place = random.nextInt(playing + 1, queue.length + 1)
                    queue = queue.take(place) + ('a' + random.nextInt(8)) + queue.drop(place)
                }
                5, 6 -> if (queue.length > playing + 2) {
                    val rows = show(queue, playing)
                    repeat(random.nextInt(1, 4)) {
                        val to = random.nextInt(1, rows.size)
                        state.move(rows.keyAt(rows.size - 1), show(queue, playing).keyAt(to))
                        check(show(queue, playing), "a drag")
                    }
                    // Either the queue takes the move over, or something else changes it first.
                    val move = state.drop()
                    if (change == 5 && move != null) {
                        val song = queue[move.from]
                        queue = queue.removeRange(move.from, move.from + 1)
                        queue = queue.take(move.to) + song + queue.drop(move.to)
                    }
                }
                7 -> {
                    queue = List(random.nextInt(1, 14)) { 'a' + random.nextInt(8) }.joinToString("")
                    playing = random.nextInt(queue.length)
                }
            }
            check(show(queue, playing), "change $change")
        }
    }

    @Test
    fun `without the history the list starts at the playing song`() {
        val window = queueWindow(songs("abcdef"), "c", playingIndex = 2, showHistory = false)

        assertThat(window.songs.map { it.id }).containsExactly("c", "d", "e", "f").inOrder()
        assertThat(window.queueOffset).isEqualTo(2)
        assertThat(window.playingRow).isEqualTo(0)
    }

    @Test
    fun `the playing index tells two copies of a song apart until it is out of date`() {
        val queue = songs("abab")

        assertThat(queueWindow(queue, "b", playingIndex = 3, showHistory = true).playingRow).isEqualTo(3)
        assertThat(queueWindow(queue, "b", playingIndex = 2, showHistory = true).playingRow).isEqualTo(1)
        assertThat(queueWindow(queue, "b", playingIndex = 9, showHistory = true).playingRow).isEqualTo(1)
    }

    @Test
    fun `a queue without the playing song is shown whole`() {
        val window = queueWindow(songs("abc"), "x", playingIndex = 1, showHistory = false)

        assertThat(window.songs).hasSize(3)
        assertThat(window.playingRow).isEqualTo(-1)
        assertThat(window.upcomingCount).isEqualTo(3)
    }

    @Test
    fun `only the songs after the playing one are still to come`() {
        val album = songs("abcdef")

        for (showHistory in listOf(false, true)) {
            assertThat(queueWindow(album, "b", playingIndex = 1, showHistory = showHistory).upcomingCount).isEqualTo(4)
            assertThat(queueWindow(album, "f", playingIndex = 5, showHistory = showHistory).upcomingCount).isEqualTo(0)
        }
        assertThat(queueWindow(emptyList(), null, playingIndex = -1, showHistory = false).upcomingCount).isEqualTo(0)
    }
}
