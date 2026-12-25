package com.pixel.player.data.service

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.utils.QUEUE_BATCH_SIZE
import com.pixel.player.utils.QueueFill
import java.util.IdentityHashMap
import kotlin.math.abs

/** Songs on each side of the current one that a long queue starts with. */
private const val FIRST_STAGE_RADIUS = 50

/**
 * Which songs of a saved queue of [size] go into the player at once: all of them, or for a long
 * queue those around [startIndex], as building thousands of sources would hold up the first frames.
 */
internal fun firstRestoreStage(size: Int, startIndex: Int): IntRange =
    if (size <= QUEUE_BATCH_SIZE) {
        0 until size
    } else {
        maxOf(0, startIndex - FIRST_STAGE_RADIUS)..minOf(size - 1, startIndex + FIRST_STAGE_RADIUS)
    }

/** Songs around the first stage of a saved queue, each with its index in the saved queue. */
internal class RestOfQueue(val before: List<IndexedValue<MediaItem>>, val after: List<IndexedValue<MediaItem>>)

/**
 * Adds the rest of the [saved] queue around its [firstStage], which the player already holds,
 * while the user can already use the player. See [QueueFill]. Items come with their index in the
 * saved queue, which tells copies of a song apart. Used on the player's thread; [loadRest] builds
 * the items off it.
 */
internal class StagedQueueRestore(
    private val saved: PlaybackQueueSnapshot,
    firstStage: List<IndexedValue<MediaItem>>,
    private val loadRest: suspend () -> RestOfQueue,
) {
    private val fill = QueueFill(firstStage.map { it.value })
    private val savedIndexOf = IdentityHashMap<MediaItem, Int>()
    private var rest: RestOfQueue? = null

    init {
        firstStage.forEach { savedIndexOf[it.value] = it.index }
    }

    fun isStillIn(player: Player): Boolean = fill.isStillIn(player)

    /**
     * The whole saved queue at [currentItem], the one [playback] is about, for saving before all
     * of it is in the player.
     */
    fun wholeQueueAt(currentItem: MediaItem?, playback: PlaybackQueueSnapshot): PlaybackQueueSnapshot {
        // A live station's item is replaced whenever it announces a song, so it is found by id.
        val index = savedIndexOf[currentItem] ?: saved.items.indices
            .filter { saved.items[it].mediaId == playback.currentMediaId }
            .minByOrNull { abs(it - saved.currentIndex) }
        return if (index != null) {
            playback.copy(items = saved.items, currentIndex = index)
        } else {
            // A song added meanwhile plays, which the saved queue does not have.
            playback.copy(
                items = saved.items,
                currentMediaId = saved.currentMediaId,
                currentIndex = saved.currentIndex,
                currentPositionMs = saved.currentPositionMs
            )
        }
    }

    /** Adds the songs around the first ones; returns whether all of them were added. */
    suspend fun addRest(currentPlayer: () -> Player): Boolean {
        val loaded = loadRest()
        rest = loaded
        (loaded.before + loaded.after).forEach { savedIndexOf[it.value] = it.index }
        return fill.addRest(
            before = loaded.before.map { it.value },
            after = loaded.after.map { it.value },
            currentPlayer = currentPlayer
        )
    }

    /**
     * What completes the entries the player holds now with the songs still missing. It keeps
     * working after the player was cleared; songs that were in the player before and were removed
     * from it stay removed.
     */
    fun completion(): suspend (held: List<MediaItem>) -> List<MediaItem> {
        val missing = rest?.let { loaded ->
            RestOfQueue(
                before = loaded.before.filterNot { fill.hasPlaced(it.value) },
                after = loaded.after.filterNot { fill.hasPlaced(it.value) }
            )
        }
        return { held ->
            val first = held.indexOfFirst(fill::hasPlaced)
            if (first < 0) {
                held
            } else {
                val end = held.indexOfLast(fill::hasPlaced) + 1
                val around = missing ?: loadRest()
                held.subList(0, first) + around.before.map { it.value } +
                    held.subList(first, end) + around.after.map { it.value } +
                    held.subList(end, held.size)
            }
        }
    }
}
