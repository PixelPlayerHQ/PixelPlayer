package com.pixel.player.utils

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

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

/** The entries of a player's queue at one moment, and which of them was the current one. */
internal class QueueEntries(val items: List<MediaItem>, val currentIndex: Int) {
    val current: MediaItem get() = items[currentIndex]

    /** Whether [player] still holds these entries around the same current one. */
    fun isStillIn(player: Player): Boolean = player.mediaItemCount == items.size &&
        player.currentMediaItemIndex == currentIndex &&
        player.currentMediaItem === current
}

/**
 * The queue of this player, or null when it is empty. A timeline never changes, so the entries of
 * a long one are read off the main thread.
 */
internal suspend fun Player.readQueue(): QueueEntries? {
    val timeline = currentTimeline
    val currentIndex = currentMediaItemIndex
    if (currentIndex !in 0 until timeline.windowCount) return null
    val items = withContext(Dispatchers.Default) {
        val window = Timeline.Window()
        List(timeline.windowCount) { timeline.getWindow(it, window).mediaItem }
    }
    return QueueEntries(items, currentIndex)
}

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

    /**
     * Puts the entries of [queue] in [order], given as their indices in it, while the playing one
     * plays on. [items] are the entries to put there, by their index in [queue], when some of them
     * were built again. Returns as [replaceAroundCurrent] does.
     */
    suspend fun arrange(
        queue: QueueEntries,
        order: List<Int>,
        items: List<MediaItem> = queue.items,
        currentPlayer: () -> Player
    ): Boolean {
        val targetIndex = order.indexOf(queue.currentIndex)
        if (targetIndex < 0) return false
        val isUnchanged = order.indices.all { order[it] == it && items[it] === queue.items[it] }
        if (isUnchanged) return queue.isStillIn(currentPlayer())
        val entries = order.map(items::get)
        return replaceAroundCurrent(
            queue = queue,
            before = entries.subList(0, targetIndex),
            after = entries.subList(targetIndex + 1, entries.size),
            currentPlayer = currentPlayer
        )
    }

    /**
     * Turns [queue] into [before] + playing item + [after]. Both sides are edited around the
     * playing item, the later one first, so the song that plays next changes only once. What is
     * far from it in a long queue follows in batches (see [QueueFill]), to the player
     * [currentPlayer] then returns. Returns false, leaving the player untouched, when it no longer
     * holds [queue], and also when another queue replaced this one before all of it was added.
     */
    suspend fun replaceAroundCurrent(
        queue: QueueEntries,
        before: List<MediaItem>,
        after: List<MediaItem>,
        currentPlayer: () -> Player,
    ): Boolean {
        val player = currentPlayer()
        if (!queue.isStillIn(player)) return false

        val nearBefore = before.takeLast(QUEUE_BATCH_SIZE)
        val nearAfter = after.take(QUEUE_BATCH_SIZE)
        replaceRange(player, queue.currentIndex + 1, queue.items.size, nearAfter)
        replaceRange(player, 0, queue.currentIndex, nearBefore)
        if (nearBefore.size == before.size && nearAfter.size == after.size) return true

        // The old entries are gone, so a caller that goes away must not leave the queue cut short.
        return withContext(NonCancellable) {
            yield()
            QueueFill(nearBefore + queue.current + nearAfter).addRest(
                before = before.dropLast(nearBefore.size),
                after = after.drop(nearAfter.size),
                currentPlayer = currentPlayer
            )
        }
    }

    private fun replaceRange(player: Player, fromIndex: Int, toIndex: Int, items: List<MediaItem>) {
        when {
            items.isEmpty() -> if (fromIndex < toIndex) player.removeMediaItems(fromIndex, toIndex)
            fromIndex == toIndex -> player.addMediaItems(fromIndex, items)
            else -> player.replaceMediaItems(fromIndex, toIndex, items)
        }
    }
}
