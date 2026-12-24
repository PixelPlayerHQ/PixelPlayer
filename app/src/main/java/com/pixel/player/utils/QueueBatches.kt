package com.pixel.player.utils

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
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
