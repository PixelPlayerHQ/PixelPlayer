package com.lostf1sh.pixelplayeross.utils

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/** Bulk queue edits that never remove or replace the playing MediaItem. */
internal object ShuffleQueuePlayerOps {
    /**
     * Rebuilds the queue as [before] + playing item + [after], with the playing item ending up at
     * [targetIndex]. The playing item is only ever moved, so its decoder and position stay as they
     * are. Returns false, leaving the player untouched, when [expectedCurrentItem] no longer plays.
     */
    fun replaceAroundCurrent(
        player: Player,
        expectedCurrentItem: MediaItem,
        targetIndex: Int,
        before: List<MediaItem>,
        after: List<MediaItem>,
    ): Boolean {
        val currentIndex = player.currentMediaItemIndex
        val count = player.mediaItemCount
        if (currentIndex !in 0 until count ||
            player.currentMediaItem != expectedCurrentItem ||
            before.size != targetIndex
        ) {
            return false
        }

        if (currentIndex == targetIndex) {
            // The usual anchored shuffle keeps this index. Replacing both sides in place avoids
            // moving the playing entry to the front and back, and the queue positions in between.
            if (currentIndex > 0) player.replaceMediaItems(0, currentIndex, before)
            player.replaceMediaItems(currentIndex + 1, count, after)
            return true
        }

        // Move the playing entry first; a constant number of commands even for a whole library.
        if (currentIndex > 0) player.moveMediaItem(currentIndex, 0)
        player.replaceMediaItems(1, count, after)
        if (before.isNotEmpty()) player.addMediaItems(0, before)
        return true
    }
}
