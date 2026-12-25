package com.pixel.player.data.service.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * Arithmetic behind the crossfade queue window.
 *
 * [DualPlayerEngine] prepares the incoming crossfade player with only a slice of the queue
 * so preparing a transition stays cheap on very large queues, then grows it piece by piece
 * while the current song plays ([growWindow]). The MediaSession presents that
 * player as soon as the fade starts, and the presented timeline *is* the app's queue — the
 * queue sheet, absolute-index queue edits and the snapshot persisted for process death all
 * read it. The slice therefore has to be completed to the full queue before the player is
 * presented: an edit applied to the slice leaves nothing to splice the rest back onto, and the
 * queue silently shrinks to the window for good.
 *
 * Kept separate from the engine (like [AudioDecoderPolicy]) so the index maths is unit
 * testable without an ExoPlayer.
 */
internal object QueueWindowPolicy {

    /** Largest timeline handed to the auxiliary player while preparing a crossfade. */
    const val MAX_AUXILIARY_TIMELINE_ITEMS = 200

    /** Songs added per step when the prepared window grows to the whole queue. */
    const val GROW_STEP_ITEMS = 500

    /**
     * Half-open `[start, end)` slice of a [count]-item queue to prepare around
     * [targetIndex]. Returns the whole queue when it already fits in [maxItems].
     */
    fun windowBounds(
        targetIndex: Int,
        count: Int,
        maxItems: Int = MAX_AUXILIARY_TIMELINE_ITEMS
    ): Pair<Int, Int> {
        if (count <= maxItems) return 0 to count

        val halfWindow = maxItems / 2
        var start = (targetIndex - halfWindow).coerceAtLeast(0)
        val end = (start + maxItems).coerceAtMost(count)
        start = (end - maxItems).coerceAtLeast(0)
        return start to end
    }

    /** Ranges of the full queue missing from a windowed timeline, in splice order. */
    data class RestorePlan(
        /** Items after the window; appended first so the append indices stay valid. */
        val tail: IntRange?,
        /** Items before the window; prepended second, shifting the current index. */
        val head: IntRange?
    ) {
        val isNoOp: Boolean get() = tail == null && head == null
    }

    /**
     * Work needed to turn a window of [windowLength] items starting at [windowStart] back
     * into the full [queueSize]-item queue, or `null` when the window is not a valid slice
     * of that queue (the queue was edited while the window was in place, so the offsets can
     * no longer be trusted and splicing would duplicate or drop tracks).
     */
    fun restorePlan(windowStart: Int, windowLength: Int, queueSize: Int): RestorePlan? {
        if (queueSize < 0 || windowLength < 0) return null
        if (windowStart < 0) return null
        val windowEnd = windowStart + windowLength
        if (windowEnd > queueSize) return null

        return RestorePlan(
            tail = if (windowEnd < queueSize) windowEnd until queueSize else null,
            head = if (windowStart > 0) 0 until windowStart else null
        )
    }

    /**
     * Adds the next [maxItems] songs missing from [player], which holds the slice of [queue]
     * starting at [windowStart]: first those after it, then those before it. Returns where the
     * slice starts now, or null once it is the whole queue.
     */
    fun growWindow(
        player: Player,
        windowStart: Int,
        queue: List<MediaItem>,
        maxItems: Int = GROW_STEP_ITEMS
    ): Int? {
        val windowLength = player.mediaItemCount
        val windowEnd = windowStart + windowLength
        if (windowEnd < queue.size) {
            val newEnd = (windowEnd + maxItems).coerceAtMost(queue.size)
            player.addMediaItems(windowLength, queue.subList(windowEnd, newEnd))
            return windowStart
        }
        if (windowStart > 0) {
            val newStart = (windowStart - maxItems).coerceAtLeast(0)
            player.addMediaItems(0, queue.subList(newStart, windowStart))
            return newStart
        }
        return null
    }

    /**
     * Completes [player], which holds the slice of [queue] starting at [windowStart], to the
     * whole [queue] around its current item. Returns false, leaving [player] as it is, when what
     * it holds is not that slice: splicing against wrong offsets would duplicate or drop tracks.
     * Nothing is left to add once [growWindow] has run to its end.
     *
     * The tail is appended before the head so the append indices stay valid; prepending
     * afterwards shifts the current index, which Media3 handles without interrupting playback.
     */
    fun spliceFullQueue(player: Player, windowStart: Int, queue: List<MediaItem>): Boolean {
        val windowLength = player.mediaItemCount
        if (windowLength == 0) return false
        val plan = restorePlan(windowStart, windowLength, queue.size) ?: return false
        if (player.getMediaItemAt(0).mediaId != queue[windowStart].mediaId ||
            player.getMediaItemAt(windowLength - 1).mediaId != queue[windowStart + windowLength - 1].mediaId
        ) {
            return false
        }
        plan.tail?.let { player.addMediaItems(windowLength, queue.subList(it.first, it.last + 1)) }
        plan.head?.let { player.addMediaItems(0, queue.subList(it.first, it.last + 1)) }
        return true
    }
}
