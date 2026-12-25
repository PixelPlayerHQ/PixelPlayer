package com.pixel.player.data.model

/**
 * This saved queue without the songs whose URI [owns] accepts, or null when nothing else is left.
 * The song after a removed current one (the first song when there is none) takes its place, from
 * its start.
 */
fun PlaybackQueueSnapshot.without(owns: (uri: String) -> Boolean): PlaybackQueueSnapshot? {
    val kept = items.filterNot { owns(it.uri) }
    if (kept.size == items.size) return this
    if (kept.isEmpty()) return null
    val keptBeforeCurrent = items.take(currentIndex.coerceAtLeast(0)).count { !owns(it.uri) }
    val index = keptBeforeCurrent.takeIf { it in kept.indices } ?: 0
    val currentRemoved = items.getOrNull(currentIndex)?.let { owns(it.uri) } == true
    return copy(
        items = kept,
        currentIndex = index,
        currentMediaId = if (currentRemoved) kept[index].mediaId else currentMediaId,
        currentPositionMs = if (currentRemoved) 0L else currentPositionMs
    )
}
