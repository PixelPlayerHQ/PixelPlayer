package com.pixel.player.data.playlist

/**
 * Applies a reorder of the songs a playlist currently shows to its full stored order. The result
 * always holds exactly the songs of [storedIds]: a new order neither adds nor removes any.
 *
 * The detail screen only lists songs that resolve in the library right now, so songs in
 * excluded folders, on unmounted storage or on a signed-out server are missing from
 * [newVisibleOrder], and so are songs added since the screen was drawn. Visible slots in
 * [storedIds] take the new order one by one, and every other id keeps its original position.
 * Ids of [newVisibleOrder] that aren't stored any more are skipped.
 *
 * Playlists may contain the same id more than once, so ids are matched copy by copy.
 */
internal fun mergeVisiblePlaylistOrder(
    storedIds: List<String>,
    newVisibleOrder: List<String>
): List<String> {
    val storedCopies = HashMap<String, Int>()
    storedIds.forEach { storedCopies.merge(it, 1, Int::plus) }
    val shownCopies = HashMap<String, Int>()
    val order = newVisibleOrder.filter { id ->
        val copy = shownCopies[id] ?: 0
        (copy < (storedCopies[id] ?: 0)).also { isStored -> if (isStored) shownCopies[id] = copy + 1 }
    }
    val reordered = order.iterator()
    return storedIds.map { id ->
        val left = shownCopies[id] ?: 0
        if (left == 0) return@map id
        shownCopies[id] = left - 1
        reordered.next()
    }
}
