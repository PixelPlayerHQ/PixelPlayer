package com.pixel.player.data.playlist

/**
 * Playlists in the [order] the user dragged them into. The ones without a place in it, which were
 * added since, come first, newest first.
 */
internal inline fun <T> List<T>.inCustomOrder(
    order: List<String>,
    crossinline id: (T) -> String,
    crossinline createdAt: (T) -> Long
): List<T> {
    val places = HashMap<String, Int>(order.size * 2)
    order.forEachIndexed { index, playlistId -> places[playlistId] = index }
    return sortedWith(
        compareBy<T> { places[id(it)] ?: -1 }
            .thenByDescending { createdAt(it) }
            .thenBy { id(it) }
    )
}

/** [order] with [newId] in the place of [oldId], which it replaces. */
internal fun moveInCustomOrder(order: List<String>, oldId: String, newId: String): List<String> =
    if (oldId in order) (order - newId).map { if (it == oldId) newId else it } else order

/**
 * The stored order [order] after the user put the playlists [shownIds] in that order. [newestFirst]
 * are all playlists there are, of which the ones without a place yet get one at the top. Playlists
 * the user didn't see, like those of a server that is switched off, keep their place.
 */
internal fun mergePlaylistsCustomOrder(
    order: List<String>,
    newestFirst: List<String>,
    shownIds: List<String>
): List<String> {
    val placed = order.toHashSet()
    return mergeVisiblePlaylistOrder(newestFirst.filterNot { it in placed } + order, shownIds)
}
