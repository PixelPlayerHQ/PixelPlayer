package com.pixel.player.presentation.components.scoped

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.pixel.player.data.model.Song
import kotlin.math.max
import kotlin.math.min

/** The part of the queue a queue list shows. */
@Immutable
internal class QueueWindow(
    val songs: List<Song>,
    /** Position of the first of [songs] in the whole queue. */
    val queueOffset: Int,
    /** The playing entry in [songs], or -1 when the queue doesn't have it. */
    val playingRow: Int
) {
    /** Songs after the playing one, or all of them while none of them plays. */
    val upcomingCount: Int get() = songs.size - playingRow - 1
}

/**
 * The whole [queue], or without [showHistory] only the playing entry and what follows it.
 * [playingIndex] tells which copy plays when the queue has the song more than once.
 */
internal fun queueWindow(
    queue: List<Song>,
    playingSongId: String?,
    playingIndex: Int,
    showHistory: Boolean
): QueueWindow {
    val playing = if (playingIndex in queue.indices && queue[playingIndex].id == playingSongId) {
        playingIndex
    } else {
        queue.indexOfFirst { it.id == playingSongId }
    }
    if (showHistory || playing <= 0) return QueueWindow(queue, queueOffset = 0, playingRow = playing)
    val upcoming = if (queue is RandomAccess) queue.subList(playing, queue.size) else queue.drop(playing)
    return QueueWindow(upcoming, queueOffset = playing, playingRow = 0)
}

/** One entry taken from [from] to [to], the ones in between making room. */
@Immutable
internal data class QueueMove(val from: Int, val to: Int) {
    /** Where the entry that is at [place] after the move was before it. */
    fun placeBefore(place: Int): Int = when (place) {
        to -> from
        in from until to -> place + 1
        in to + 1..from -> place - 1
        else -> place
    }
}

/**
 * The rows of a queue list at one moment: the queue entry each shows and the LazyColumn key it has.
 * Immutable, so a list never draws the songs of one queue under the keys of another.
 */
@Immutable
internal class QueueRows(
    private val window: QueueWindow,
    private val keys: LongArray,
    /** The move of a drag, which the queue doesn't have (yet). */
    private val move: QueueMove?,
    /** Whether a row can be dragged: not before the last move is in the queue or refused. */
    val canMoveRows: Boolean
) {
    val size: Int get() = window.songs.size

    val isReordered: Boolean get() = move != null

    fun songAt(row: Int): Song = window.songs[entryAt(row)]

    fun keyAt(row: Int): Long = keys[entryAt(row)]

    /** Position of [row]'s entry in the whole queue. */
    fun queueIndexAt(row: Int): Int = window.queueOffset + entryAt(row)

    private fun entryAt(row: Int): Int = move?.placeBefore(row) ?: row
}

/**
 * Gives every entry of a queue list a key of its own, and holds the order shown while a row is
 * dragged. A key belongs to one occurrence, so a song queued twice has two, and it stays with that
 * occurrence while the queue moves on, grows, shrinks or is shuffled. Keys are never handed out
 * twice.
 *
 * [rows] works them out while composing, from the same list the rows are drawn from. An effect
 * would run a frame later, and that frame could show two rows under one key, which crashes the list.
 */
@Stable
internal class QueueRowsState {
    // Not snapshot state: rowsFor() writes these during composition, which would schedule another.
    private var window = QueueWindow(emptyList(), queueOffset = 0, playingRow = -1)
    private var keys = LongArray(0)
    private var nextKey = 0L
    private var leavingKey: Long? = null

    private var drag: Drag? by mutableStateOf(null)

    /** Whether the player has yet to take or refuse the last dropped move. */
    private var isMovePending by mutableStateOf(false)

    /** [move] of the row the user is dragging, among the rows that had [keys]. */
    private class Drag(val keys: LongArray, val playingRow: Int, val move: QueueMove) {
        /** The row was let go and the queue is about to get the move. */
        var isDropped = false
    }

    /**
     * The drag, unless the rows have changed under it or another one plays: a row may only move
     * among those still to come, and the dragged one may be the one that plays now.
     */
    private val currentDrag: Drag?
        get() = drag?.takeIf { it.keys === keys && it.playingRow == window.playingRow }

    @Composable
    fun rows(window: QueueWindow): QueueRows =
        remember(window, drag, isMovePending) { rowsFor(window) }

    fun rowsFor(window: QueueWindow): QueueRows {
        if (window.songs !== this.window.songs) keys = keysFor(window)
        this.window = window
        val current = currentDrag
        return QueueRows(
            window = window,
            keys = keys,
            move = current?.move,
            canMoveRows = !isMovePending && current?.isDropped != true
        )
    }

    /**
     * Shows the dragged row, now at [from], at [to] instead. The queue only changes on [drop].
     * The keys are those the list has at these places. It can be a frame behind, and then the
     * places are not to be trusted.
     */
    fun move(from: Int, fromKey: Any?, to: Int, toKey: Any?) {
        val current = currentDrag
        if (isMovePending || current?.isDropped == true) return
        if (from == to || min(from, to) <= window.playingRow || max(from, to) >= keys.size) return
        if (fromKey != keyAt(from, current) || toKey != keyAt(to, current)) return
        if (current != null && current.move.to != from) return
        drag = Drag(keys, window.playingRow, QueueMove(current?.move?.from ?: from, to))
    }

    private fun keyAt(row: Int, drag: Drag?): Long = keys[drag?.move?.placeBefore(row) ?: row]

    /**
     * Ends the drag and returns the move the queue needs, in positions of the whole queue, or null
     * when the row is where it was. The rows keep the dropped order until the queue has it, so the
     * row doesn't jump back, and no row moves until [onMoveAnswered].
     */
    fun drop(): QueueMove? {
        val dropped = currentDrag
        if (dropped?.isDropped == true) return null
        if (dropped == null || dropped.move.from == dropped.move.to) {
            drag = null
            return null
        }
        dropped.isDropped = true
        isMovePending = true
        return QueueMove(window.queueOffset + dropped.move.from, window.queueOffset + dropped.move.to)
    }

    /**
     * The player took the move of the last [drop], or refused it. A refused one is taken back. One
     * it took stays as shown until the changed queue arrives, which can take another frame.
     */
    fun onMoveAnswered(isMoved: Boolean) {
        isMovePending = false
        val move = currentDrag?.takeIf { isMoved && it.isDropped }?.move
        if (move == null) {
            drag = null
        } else if (window.songs.showsSameSongs(keys.size, move::placeBefore)) {
            // Copies of one song changed places. The queue looks as before, so no new one arrives.
            keys = keysAfter(move)
            drag = null
        }
    }

    /**
     * Announces that the entry of the row with [key] is being taken out of the queue. When the
     * same song is next to it, the queue alone doesn't tell which of the two rows went.
     */
    fun expectRemoval(key: Long) {
        leavingKey = key
    }

    private fun keysFor(next: QueueWindow): LongArray {
        val oldKeys = keys
        currentDrag?.takeIf { it.isDropped }?.let { dropped ->
            if (next.songs.showsSameSongs(oldKeys.size, dropped.move::placeBefore)) return keysAfter(dropped.move)
        }
        // Only the details of the songs changed, so a running drag goes on.
        if (next.songs.showsSameSongs(oldKeys.size) { it }) return oldKeys

        val leaving = leavingKey?.let { oldKeys.indexOf(it) } ?: -1
        leavingKey = null
        if (leaving >= 0 && next.songs.showsSameSongs(oldKeys.size - 1) { if (it < leaving) it else it + 1 }) {
            return LongArray(next.songs.size) { oldKeys[if (it < leaving) it else it + 1] }
        }
        return matchKeys(next)
    }

    private fun keysAfter(move: QueueMove): LongArray {
        val oldKeys = keys
        return LongArray(oldKeys.size) { oldKeys[move.placeBefore(it)] }
    }

    /** Whether these are [count] songs, each the one the current rows have at [placeBefore]. */
    private inline fun List<Song>.showsSameSongs(count: Int, placeBefore: (Int) -> Int): Boolean =
        size == count && indices.all { this[it].id == window.songs[placeBefore(it)].id }

    /**
     * Keys for the rows of [next], each taken from an entry of the same song that no other row has
     * taken, or new. The playing entry keeps its key while it stays in its place, even when a copy
     * of its song is queued next to it, and both sides of it are matched on their own.
     */
    private fun matchKeys(next: QueueWindow): LongArray {
        val oldSongs = window.songs
        val newSongs = next.songs
        val result = LongArray(newSongs.size) { NO_KEY }
        val isTaken = BooleanArray(oldSongs.size)

        fun take(old: Int, new: Int) {
            result[new] = keys[old]
            isTaken[old] = true
        }

        // The end goes first: a song change drops or adds entries in front, and an insertion or
        // removal leaves both ends as they are.
        fun matchEnds(oldRange: IntRange, newRange: IntRange) {
            var oldLast = oldRange.last
            var newLast = newRange.last
            while (oldLast >= oldRange.first && newLast >= newRange.first &&
                oldSongs[oldLast].id == newSongs[newLast].id
            ) {
                take(oldLast--, newLast--)
            }
            var oldFirst = oldRange.first
            var newFirst = newRange.first
            while (oldFirst <= oldLast && newFirst <= newLast && oldSongs[oldFirst].id == newSongs[newFirst].id) {
                take(oldFirst++, newFirst++)
            }
        }

        val oldPlaying = window.playingRow
        val newPlaying = next.playingRow
        if (oldPlaying in oldSongs.indices && newPlaying in newSongs.indices &&
            window.queueOffset + oldPlaying == next.queueOffset + newPlaying &&
            oldSongs[oldPlaying].id == newSongs[newPlaying].id
        ) {
            take(oldPlaying, newPlaying)
            matchEnds(0 until oldPlaying, 0 until newPlaying)
            matchEnds(oldPlaying + 1..oldSongs.lastIndex, newPlaying + 1..newSongs.lastIndex)
        } else {
            matchEnds(oldSongs.indices, newSongs.indices)
        }
        if (NO_KEY !in result) return result

        val unused = HashMap<String, ArrayDeque<Long>>()
        for (old in oldSongs.indices) {
            if (!isTaken[old]) unused.getOrPut(oldSongs[old].id) { ArrayDeque() }.addLast(keys[old])
        }
        for (new in newSongs.indices) {
            if (result[new] == NO_KEY) result[new] = unused[newSongs[new].id]?.removeFirstOrNull() ?: nextKey++
        }
        return result
    }

    private companion object {
        const val NO_KEY = -1L
    }
}
