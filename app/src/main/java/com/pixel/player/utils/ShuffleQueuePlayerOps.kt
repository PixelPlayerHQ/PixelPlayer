package com.pixel.player.utils

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline

/**
 * Whether ExoPlayer's own shuffle order has to stand in for the app's. The app shuffles by
 * reordering the queue, and the native flag on top of that only changes the next song again,
 * which cuts the audio near the end of a song. It is needed when shuffle is turned on while no
 * [appControllerConnected] can reorder the queue.
 */
internal fun shouldUseNativeShuffle(
    shuffleEnabled: Boolean,
    appliedByApp: Boolean,
    appControllerConnected: Boolean
): Boolean = shuffleEnabled && !appliedByApp && !appControllerConnected

/** Indices of all entries in the order ExoPlayer's own shuffle plays them in. */
internal fun Timeline.shuffledPlayOrder(): List<Int> =
    generateSequence(getFirstWindowIndex(true).takeIf { it != C.INDEX_UNSET }) { index ->
        getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true).takeIf { it != C.INDEX_UNSET }
    }.toList()

/** Queue edits that never move or replace the playing MediaItem. */
internal object ShuffleQueuePlayerOps {
    /**
     * Removes every entry [matches] accepts, with at most one edit on each side of the playing
     * one: removing a long mixed queue run by run would publish a new timeline for every run.
     * When the playing entry goes too, the next one kept plays from its start; without one,
     * playback pauses on the first entry left. A queue with nothing left is stopped and cleared.
     */
    fun removeItems(player: Player, matches: (MediaItem) -> Boolean) {
        val count = player.mediaItemCount
        val currentIndex = player.currentMediaItemIndex
        val before = ArrayList<MediaItem>()
        val after = ArrayList<MediaItem>()
        var keepsCurrent = false
        for (index in 0 until count) {
            val item = player.getMediaItemAt(index)
            when {
                matches(item) -> Unit
                index < currentIndex -> before.add(item)
                index == currentIndex -> keepsCurrent = true
                else -> after.add(item)
            }
        }

        if (keepsCurrent) {
            if (after.size < count - currentIndex - 1) replaceRange(player, currentIndex + 1, count, after)
            if (before.size < currentIndex) replaceRange(player, 0, currentIndex, before)
            return
        }
        when {
            count == 0 -> Unit
            before.isEmpty() && after.isEmpty() -> {
                player.stop()
                player.clearMediaItems()
            }
            else -> {
                if (after.isEmpty()) player.pause()
                player.setMediaItems(before + after, if (after.isEmpty()) 0 else before.size, 0L)
            }
        }
    }

    /** Puts the entries in [order], given as their present indices, while the playing one plays on. */
    fun arrange(player: Player, order: List<Int>) {
        val playing = player.currentMediaItem ?: return
        val targetIndex = order.indexOf(player.currentMediaItemIndex)
        if (targetIndex < 0 || order.indices.all { order[it] == it }) return
        val entries = order.map(player::getMediaItemAt)
        replaceAroundCurrent(
            player = player,
            expectedCurrentItem = playing,
            targetIndex = targetIndex,
            before = entries.subList(0, targetIndex),
            after = entries.subList(targetIndex + 1, entries.size)
        )
    }

    /**
     * Rebuilds the queue as [before] + playing item + [after], with the playing item ending up at
     * [targetIndex]. Both sides are edited around the playing item, the later one first, so the
     * song that plays next changes only once. Returns false, leaving the player untouched, when
     * [expectedCurrentItem] no longer plays.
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

        replaceRange(player, currentIndex + 1, count, after)
        replaceRange(player, 0, currentIndex, before)
        return true
    }

    private fun replaceRange(player: Player, fromIndex: Int, toIndex: Int, items: List<MediaItem>) {
        when {
            items.isEmpty() -> if (fromIndex < toIndex) player.removeMediaItems(fromIndex, toIndex)
            fromIndex == toIndex -> player.addMediaItems(fromIndex, items)
            else -> player.replaceMediaItems(fromIndex, toIndex, items)
        }
    }

    /**
     * Moves the other entries around the playing one until the queue holds [desiredIds] in order,
     * with the playing entry at [targetIndex]. The player must hold exactly those songs, and play
     * the one at [targetIndex]. Entries keep their MediaItems. With [desiredTags], a song queued
     * more than once has each copy go to the place of its own tag, told by [tagOf], where one is
     * left; any copy takes the place otherwise.
     *
     * The songs after the playing one go first, starting with the next, so that changes only once.
     */
    fun reorderAroundCurrent(
        player: Player,
        targetIndex: Int,
        desiredIds: List<String>,
        desiredTags: List<String?>?,
        tagOf: (MediaItem) -> String?,
    ) {
        val count = desiredIds.size
        val ids = MutableList(count) { player.getMediaItemAt(it).mediaId }
        val tags = desiredTags?.let { MutableList(count) { tagOf(player.getMediaItemAt(it)) } }
        var currentIndex = player.currentMediaItemIndex

        /** Puts an entry fitting [desiredIndex] at [position], taken from one of [candidates]. */
        fun place(desiredIndex: Int, position: Int, candidates: List<Int>) {
            val id = desiredIds[desiredIndex]
            val fits = { index: Int ->
                ids[index] == id && (tags == null || tags[index] == desiredTags[desiredIndex])
            }
            if (position in candidates && fits(position)) return
            val from = candidates.firstOrNull(fits)
                ?: position.takeIf { it in candidates && ids[it] == id }
                ?: candidates.first { ids[it] == id }
            if (from == position) return
            // Taking an entry from before the playing one shifts everything after it down.
            val to = if (from < currentIndex && position > currentIndex) position - 1 else position
            player.moveMediaItem(from, to)
            ids.add(to, ids.removeAt(from))
            tags?.let { it.add(to, it.removeAt(from)) }
            when {
                from < currentIndex && to >= currentIndex -> currentIndex--
                from > currentIndex && to <= currentIndex -> currentIndex++
            }
        }

        val afterCount = count - 1 - targetIndex
        for (offset in 1..afterCount) {
            val position = currentIndex + offset
            place(targetIndex + offset, position, (0 until currentIndex) + (position until count))
        }
        for (position in 0 until targetIndex) {
            place(
                desiredIndex = position,
                position = position,
                candidates = (position until currentIndex) + (currentIndex + afterCount + 1 until count)
            )
        }
    }
}
