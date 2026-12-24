package com.pixel.player.data.service

import androidx.media3.common.MediaItem

/** Items the player can take, and where in them to start. */
internal data class PlayableItems(val items: MutableList<MediaItem>, val startIndex: Int)

/**
 * The items of a request that have something to play. An id that is not in the library, a URI and a
 * search nobody answered reach the player without a source, and ExoPlayer throws for those. Starts
 * with the item at [startIndex] or, if that one is left out, with the next one.
 *
 * @throws IllegalArgumentException when nothing is left, which makes Media3 ignore the request.
 */
internal fun playableItems(resolvedItems: List<MediaItem>, startIndex: Int = 0): PlayableItems {
    val items = resolvedItems.filterTo(ArrayList(resolvedItems.size)) { it.localConfiguration != null }
    require(items.isNotEmpty() || resolvedItems.isEmpty()) { "Nothing to play for this request" }
    val skippedBeforeStart = resolvedItems.take(startIndex.coerceAtLeast(0)).count { it.localConfiguration == null }
    return PlayableItems(
        items = items,
        startIndex = (startIndex - skippedBeforeStart).coerceIn(0, items.lastIndex.coerceAtLeast(0))
    )
}
