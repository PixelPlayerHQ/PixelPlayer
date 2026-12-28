package com.pixel.player.presentation.viewmodel

import androidx.media3.common.Player
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.isQueuedByHand

/**
 * Moves the queue entry at [from] to [to], and returns whether it did. It refuses when these places
 * no longer hold [movedId] and [targetId], the songs the user saw there, or when playback has
 * reached one of them: a move that had to wait would otherwise take a different song, or the
 * playing one.
 *
 * A song dropped among those queued by hand becomes one of them, and one of them dropped behind
 * other songs no longer is one, so that Add to queue keeps adding behind what comes next.
 */
internal fun Player.moveUpcomingItem(from: Int, movedId: String, to: Int, targetId: String): Boolean {
    if (minOf(from, to) <= currentMediaItemIndex || maxOf(from, to) >= mediaItemCount) return false
    if (getMediaItemAt(from).mediaId != movedId || getMediaItemAt(to).mediaId != targetId) return false
    val item = getMediaItemAt(from)
    val wasQueuedByHand = isQueuedByHand(from)
    val before = if (to > from) to else to - 1
    val behind = before + 1
    val joinsHandQueue = (behind < mediaItemCount && isQueuedByHand(behind)) ||
        (wasQueuedByHand && (before == currentMediaItemIndex || isQueuedByHand(before)))
    moveMediaItem(from, to)
    if (joinsHandQueue != wasQueuedByHand) {
        val queuedAtMs = if (joinsHandQueue) System.currentTimeMillis() else null
        replaceMediaItem(to, MediaItemBuilder.withQueuedByHandAt(item, queuedAtMs))
    }
    return true
}
