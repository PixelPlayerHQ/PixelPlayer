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
        state.rowsFor(QueueWindow(songs(queue).drop(playing), queueOffset = playing, playingRow = 0))

    /** Shows all of [queue], as with the queue history shown. */
    private fun showWhole(queue: List<Song>, playing: Int): QueueRows =
        state.rowsFor(QueueWindow(queue, queueOffset = 0, playingRow = playing))

    /** Drags the row at [from] over the one at [to], as the list reports it. */
    private fun QueueRows.drag(from: Int, to: Int) = state.move(from, keyAt(from), to, keyAt(to))

    private fun songs(queue: String): List<Song> = queue.map { Song.emptySong().copy(id = it.toString()) }

    private fun QueueRows.keys(): List<Long> = List(size) { keyAt(it) }

    private fun QueueRows.ids(): String = (0 until size).joinToString("") { songAt(it).id }

    @Test
    fun `a dragged row takes its new place before the queue does`() {
        val before = show("abcde", playing = 1)
        val keys = before.keys()

        before.drag(from = 3, to = 2)
        show("abcde", playing = 1).drag(from = 2, to = 1)
        val dragged = show("abcde", playing = 1)

        assertThat(dragged.ids()).isEqualTo("becd")
        assertThat(dragged.keys()).containsExactly(keys[0], keys[3], keys[1], keys[2]).inOrder()
        assertThat(dragged.queueIndexAt(1)).isEqualTo(4)
        assertThat(state.drop()).isEqualTo(QueueMove(from = 4, to = 2))
    }

    @Test
    fun `a second drag works like the first`() {
        show("abcde").drag(from = 1, to = 2)
        assertThat(state.drop()).isEqualTo(QueueMove(from = 1, to = 2))
        state.onMoveAnswered(isMoved = true)

        show("acbde").drag(from = 4, to = 3)
        show("acbde").drag(from = 3, to = 1)
        show("acbde").drag(from = 1, to = 2)
        show("acbde").drag(from = 2, to = 1)

        assertThat(show("acbde").ids()).isEqualTo("aecbd")
        assertThat(state.drop()).isEqualTo(QueueMove(from = 4, to = 1))
    }

    @Test
    fun `a song change during a drag never moves another song`() {
        val before = show("abcde")
        val keys = before.keys()
        before.drag(from = 4, to = 2)

        val rows = show("abcde", playing = 1)
        assertThat(rows.ids()).isEqualTo("bcde")
        assertThat(rows.keys()).isEqualTo(keys.drop(1))

        // The finger is still down and drags on from where the row now is.
        rows.drag(from = 3, to = 2)
        assertThat(show("abcde", playing = 1).ids()).isEqualTo("bced")
        assertThat(state.drop()).isEqualTo(QueueMove(from = 4, to = 3))
    }

    @Test
    fun `a dragged song that starts playing stays where it is`() {
        val queue = songs("abcd")
        showWhole(queue, playing = 0).drag(from = 1, to = 3)
        assertThat(showWhole(queue, playing = 0).ids()).isEqualTo("acdb")

        val rows = showWhole(queue, playing = 1)
        assertThat(rows.ids()).isEqualTo("abcd")

        // The finger is still down on what is now the playing row.
        rows.drag(from = 1, to = 2)
        assertThat(showWhole(queue, playing = 1).ids()).isEqualTo("abcd")
        assertThat(state.drop()).isNull()
    }

    @Test
    fun `no row moves above the playing one`() {
        val queue = songs("abcd")

        showWhole(queue, playing = 1).drag(from = 3, to = 1)

        assertThat(showWhole(queue, playing = 1).isReordered).isFalse()
    }

    @Test
    fun `no second move starts before the first is in the queue`() {
        val rows = show("abcd")
        assertThat(rows.canMoveRows).isTrue()
        rows.drag(from = 1, to = 3)
        state.drop()

        val waiting = show("abcd")
        assertThat(waiting.canMoveRows).isFalse()
        waiting.drag(from = 2, to = 1)
        assertThat(show("abcd").ids()).isEqualTo("acdb")

        state.onMoveAnswered(isMoved = true)
        assertThat(show("abcd").canMoveRows).isFalse()
        assertThat(show("acdb").canMoveRows).isTrue()
    }

    @Test
    fun `rows can move again after two copies of a song changed places`() {
        val before = show("abb")
        val keys = before.keys()
        before.drag(from = 1, to = 2)
        state.drop()

        state.onMoveAnswered(isMoved = true)

        val rows = show("abb")
        assertThat(rows.keys()).containsExactly(keys[0], keys[2], keys[1]).inOrder()
        assertThat(rows.queueIndexAt(1)).isEqualTo(1)
        assertThat(rows.canMoveRows).isTrue()
    }

    @Test
    fun `new details of a song do not interrupt a drag`() {
        show("abcd").drag(from = 3, to = 1)

        val detailed = songs("abcd").map { it.copy(lyrics = "la") }
        val rows = showWhole(detailed, playing = 0)

        assertThat(rows.ids()).isEqualTo("adbc")
        assertThat(rows.songAt(0).lyrics).isEqualTo("la")
        assertThat(state.drop()).isEqualTo(QueueMove(from = 3, to = 1))
    }

    @Test
    fun `a move the queue refuses is taken back`() {
        val before = show("abcd")
        val keys = before.keys()
        before.drag(from = 1, to = 2)
        state.drop()
        assertThat(show("abcd").ids()).isEqualTo("acbd")

        state.onMoveAnswered(isMoved = false)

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
                    var row = random.nextInt(1, queue.length - playing)
                    repeat(random.nextInt(1, 4)) {
                        val to = random.nextInt(1, queue.length - playing)
                        show(queue, playing).drag(row, to)
                        row = to
                        check(show(queue, playing), "a drag")
                    }
                    // The player takes the move or refuses it.
                    val move = state.drop()
                    if (move != null) {
                        state.onMoveAnswered(isMoved = change == 5)
                        if (change == 5) {
                            val song = queue[move.from]
                            queue = queue.removeRange(move.from, move.from + 1)
                            queue = queue.take(move.to) + song + queue.drop(move.to)
                        }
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
}
