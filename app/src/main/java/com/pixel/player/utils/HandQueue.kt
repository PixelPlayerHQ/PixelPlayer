package com.pixel.player.utils

import androidx.media3.common.C
import androidx.media3.common.Player

/** Where a song the user adds goes in the queue. */
enum class QueuePlacement {
    /** Right behind the playing song. */
    NEXT,

    /** Behind the songs added by hand that come next, before the rest of the queue. */
    AFTER_ADDED,

    /** At the end. */
    LAST
}

// Songs added with NEXT or AFTER_ADDED carry a mark on their queue entry (see
// MediaItemBuilder.withQueuedByHandAt). Those that come next form one run behind the playing song.
// Marked songs elsewhere have played already, or were skipped, and count as any other song.

/**
 * The places of the songs queued by hand that play right after the one at [currentIndex], in a
 * queue of [count] songs.
 */
internal fun queuedByHandNext(currentIndex: Int, count: Int, isQueuedByHand: (Int) -> Boolean): IntRange {
    val start = currentIndex + 1
    var end = start
    while (end < count && isQueuedByHand(end)) end++
    return start until end
}

internal fun Player.isQueuedByHand(index: Int): Boolean = MediaItemBuilder.isQueuedByHand(getMediaItemAt(index))

internal fun Player.queuedByHandNext(): IntRange =
    queuedByHandNext(currentMediaItemIndex, mediaItemCount) { isQueuedByHand(it) }

/** The index at which songs go in for [placement]. */
internal fun Player.insertionIndexFor(placement: QueuePlacement): Int {
    val count = mediaItemCount
    val currentIndex = currentMediaItemIndex
    if (placement == QueuePlacement.LAST || currentIndex == C.INDEX_UNSET) return count
    val index = if (placement == QueuePlacement.NEXT) currentIndex + 1 else queuedByHandNext().last + 1
    return index.coerceAtMost(count)
}

/** This order of queue indices with [next] moved right behind [current]. */
internal fun List<Int>.withNextBehind(current: Int, next: Collection<Int>): List<Int> {
    if (next.isEmpty()) return this
    val moved = next.toSet()
    return buildList(size) {
        for (index in this@withNextBehind) {
            if (index in moved) continue
            add(index)
            if (index == current) addAll(next)
        }
    }
}

/**
 * The indices of a shuffled queue in the order from before, given where each entry was then in
 * [positions]; null is a song added since. Those go to the end, except the ones queued by hand:
 * they stay behind the song they follow now.
 */
internal fun orderBeforeShuffle(positions: List<Int?>, queuedByHand: List<Boolean>): List<Int> =
    positions.indices
        .filter { it == 0 || !queuedByHand[it] }
        // Songs queued by hand at the very start have no song to follow, so nothing may play before them.
        .sortedBy { positions[it] ?: if (queuedByHand[it]) -1 else Int.MAX_VALUE }
        .flatMap { lead -> lead..queuedByHandNext(lead, positions.size, queuedByHand::get).last }
