package com.pixel.player.utils

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.coroutines.yield

/**
 * Songs added to the player per call. Every call copies the whole timeline and builds a source per
 * song on the main thread, so small batches cost more in total and big ones hold up a frame.
 */
internal const val QUEUE_BATCH_SIZE = 500

/**
 * Inserts [items] at [index] in batches, letting other main-thread work run in between. Stops
 * before a batch when [canContinue] is false. Returns whether all of [items] were added.
 */
internal suspend fun Player.addMediaItemsInBatches(
    index: Int,
    items: List<MediaItem>,
    canContinue: () -> Boolean = { true },
): Boolean {
    var added = 0
    while (added < items.size) {
        if (!canContinue()) return false
        val end = minOf(added + QUEUE_BATCH_SIZE, items.size)
        addMediaItems(index + added, items.subList(added, end))
        added = end
        yield()
    }
    return true
}

/**
 * Adds the rest of a queue in batches around the entries of it that are already [placed]. The
 * queue can be edited meanwhile: the rest goes around whatever is left of them, so skips and
 * edits stay as they are. Once none of them is left, another queue was started or this one was
 * cleared, and nothing more is added.
 */
internal class QueueFill(placed: List<MediaItem>) {
    private val placed = Collections.newSetFromMap(IdentityHashMap<MediaItem, Boolean>())
        .apply { addAll(placed) }

    fun hasPlaced(item: MediaItem): Boolean = item in placed

    fun isStillIn(player: Player): Boolean = firstPlacedIndex(player) != null

    /**
     * Adds [before] and [after] to the player [currentPlayer] returns, which a crossfade can
     * change in between. Returns whether all of them were added.
     */
    suspend fun addRest(
        before: List<MediaItem>,
        after: List<MediaItem>,
        currentPlayer: () -> Player,
    ): Boolean {
        // What plays next goes in first.
        for (batch in after.chunked(QUEUE_BATCH_SIZE)) {
            val player = currentPlayer()
            val lastIndex = lastPlacedIndex(player) ?: return false
            add(player, lastIndex + 1, batch)
        }
        for (batch in before.asReversed().chunked(QUEUE_BATCH_SIZE)) {
            val player = currentPlayer()
            val firstIndex = firstPlacedIndex(player) ?: return false
            add(player, firstIndex, batch.asReversed())
        }
        return true
    }

    private suspend fun add(player: Player, index: Int, batch: List<MediaItem>) {
        player.addMediaItems(index, batch)
        placed.addAll(batch)
        yield()
    }

    private fun firstPlacedIndex(player: Player): Int? =
        (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it) in placed }

    private fun lastPlacedIndex(player: Player): Int? =
        (player.mediaItemCount - 1 downTo 0).firstOrNull { player.getMediaItemAt(it) in placed }
}
