package com.pixel.player.presentation.viewmodel

import androidx.media3.common.Player

/**
 * Moves the queue entry at [from] to [to], and returns whether it did. It refuses when these places
 * no longer hold [movedId] and [targetId], the songs the user saw there, or when playback has
 * reached one of them: a move that had to wait would otherwise take a different song, or the
 * playing one.
 */
internal fun Player.moveUpcomingItem(from: Int, movedId: String, to: Int, targetId: String): Boolean {
    if (minOf(from, to) <= currentMediaItemIndex || maxOf(from, to) >= mediaItemCount) return false
    if (getMediaItemAt(from).mediaId != movedId || getMediaItemAt(to).mediaId != targetId) return false
    moveMediaItem(from, to)
    return true
}
