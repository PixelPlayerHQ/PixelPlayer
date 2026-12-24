package com.pixel.player.utils

import com.pixel.player.data.model.Song
import com.pixel.player.data.shuffle.RuleBasedShuffle
import com.pixel.player.data.shuffle.ShuffleRules
import kotlinx.coroutines.yield
import kotlin.random.Random

object QueueUtils {

    /**
     * Batch size for yielding during shuffle of very large collections.
     * Every [SHUFFLE_YIELD_BATCH] swaps we yield to avoid blocking the caller coroutine.
     */
    private const val SHUFFLE_YIELD_BATCH = 512

    /**
     * Selects up to [limit] unique song ids in [sortedIds] order, always keeping [currentSongId]
     * (appended if absent, such as an external track). Past [limit], keeps [currentSongId] plus a
     * uniform random sample of the remaining ids in their original order so callers can load only
     * the chosen songs from the database instead of materializing the full library.
     */
    fun sampleLibraryIds(
        sortedIds: List<String>,
        currentSongId: String,
        limit: Int = Int.MAX_VALUE,
        random: Random = Random.Default
    ): List<String> {
        val seen = HashSet<String>(sortedIds.size + 1)
        val result = ArrayList<String>(sortedIds.size + 1)
        for (id in sortedIds) {
            if (seen.add(id)) result.add(id)
        }
        if (seen.add(currentSongId)) result.add(currentSongId)
        return sampleInOrder(result, limit, result.indexOf(currentSongId), random)
    }

    /**
     * Up to [limit] of [items], picked at random and left in their order. The one at [keptIndex],
     * when given, is always among them.
     */
    fun <T> sampleInOrder(
        items: List<T>,
        limit: Int,
        keptIndex: Int = -1,
        random: Random = Random.Default
    ): List<T> {
        if (items.size <= limit) return items
        val hasKept = keptIndex in items.indices
        val kept = BooleanArray(items.size)
        if (hasKept) kept[keptIndex] = true
        val others = IntArray(if (hasKept) items.size - 1 else items.size)
        var cursor = 0
        for (index in items.indices) if (!kept[index]) others[cursor++] = index
        // A partial Fisher-Yates picks the rest uniformly.
        for (picked in 0 until (if (hasKept) limit - 1 else limit)) {
            val swap = picked + random.nextInt(others.size - picked)
            val chosen = others[swap]
            others[swap] = others[picked]
            others[picked] = chosen
            kept[chosen] = true
        }
        return items.filterIndexed { index, _ -> kept[index] }
    }

    /**
     * The songs a whole-library shuffle mixes: each library song once, in library order, with
     * the exact [currentSong] kept even when it is not part of the library (an external file).
     * Past [limit] songs, the playing song and a random sample of the others are kept, still in
     * library order, so an extreme library does not become an unbounded queue.
     */
    fun libraryShuffleSource(
        library: List<Song>,
        currentSong: Song,
        limit: Int = Int.MAX_VALUE,
        random: Random = Random.Default
    ): List<Song> {
        val seen = HashSet<String>(library.size + 1)
        val result = ArrayList<Song>(library.size + 1)
        for (song in library) {
            if (seen.add(song.id)) result.add(if (song.id == currentSong.id) currentSong else song)
        }
        if (seen.add(currentSong.id)) result.add(currentSong)
        return sampleInOrder(result, limit, result.indexOfFirst { it.id == currentSong.id }, random)
    }

    fun <T> fisherYatesCopy(source: List<T>, random: Random = Random.Default): List<T> {
        if (source.size <= 1) return source.toList()
        val mutable = source.toMutableList()
        for (i in mutable.lastIndex downTo 1) {
            val j = random.nextInt(i + 1)
            if (i != j) {
                val tmp = mutable[i]
                mutable[i] = mutable[j]
                mutable[j] = tmp
            }
        }
        return mutable
    }

    private fun generateShuffleOrder(size: Int, anchorIndex: Int, random: Random = Random.Default): IntArray {
        if (size <= 1) return IntArray(size) { it }

        val clampedAnchor = anchorIndex.coerceIn(0, size - 1)
        val pool = IntArray(size - 1)
        var cursor = 0
        for (i in 0 until size) {
            if (i != clampedAnchor) {
                pool[cursor++] = i
            }
        }

        for (i in pool.lastIndex downTo 1) {
            val swapIndex = random.nextInt(i + 1)
            if (i != swapIndex) {
                val tmp = pool[i]
                pool[i] = pool[swapIndex]
                pool[swapIndex] = tmp
            }
        }

        val order = IntArray(size)
        var poolIndex = 0
        for (i in 0 until size) {
            order[i] = if (i == clampedAnchor) clampedAnchor else pool[poolIndex++]
        }
        return order
    }

    /**
     * Suspendable version of [generateShuffleOrder] that yields periodically for large queues.
     * This prevents ANR when shuffling 10,000+ songs by cooperating with the coroutine dispatcher.
     */
    private suspend fun generateShuffleOrderSuspending(
        size: Int,
        anchorIndex: Int,
        random: Random = Random.Default
    ): IntArray {
        if (size <= 1) return IntArray(size) { it }

        val clampedAnchor = anchorIndex.coerceIn(0, size - 1)
        val pool = IntArray(size - 1)
        var cursor = 0
        var workSinceYield = 0
        for (i in 0 until size) {
            if (i != clampedAnchor) {
                pool[cursor++] = i
            }
            workSinceYield++
            if (workSinceYield >= SHUFFLE_YIELD_BATCH) {
                workSinceYield = 0
                yield()
            }
        }

        for (i in pool.lastIndex downTo 1) {
            val swapIndex = random.nextInt(i + 1)
            if (i != swapIndex) {
                val tmp = pool[i]
                pool[i] = pool[swapIndex]
                pool[swapIndex] = tmp
            }
            workSinceYield++
            if (workSinceYield >= SHUFFLE_YIELD_BATCH) {
                workSinceYield = 0
                yield()
            }
        }

        val order = IntArray(size)
        var poolIndex = 0
        for (i in 0 until size) {
            order[i] = if (i == clampedAnchor) clampedAnchor else pool[poolIndex++]
            workSinceYield++
            if (workSinceYield >= SHUFFLE_YIELD_BATCH) {
                workSinceYield = 0
                yield()
            }
        }
        return order
    }

    fun buildAnchoredShuffleQueue(
        currentQueue: List<Song>,
        anchorIndex: Int,
        random: Random = Random.Default
    ): List<Song> {
        if (currentQueue.size <= 1) return currentQueue.toList()
        val order = generateShuffleOrder(currentQueue.size, anchorIndex, random)
        return List(order.size) { idx -> currentQueue[order[idx]] }
    }

    /**
     * Suspendable shuffle that yields periodically for large queues (10,000+).
     * Maintains O(n) Fisher-Yates complexity with uniform randomness, or follows the active
     * shuffle [rules] (weighted and artist-spread, O(n log n)).
     */
    suspend fun buildAnchoredShuffleQueueSuspending(
        currentQueue: List<Song>,
        anchorIndex: Int,
        startAtZero: Boolean = false,
        random: Random = Random.Default,
        rules: ShuffleRules = ShuffleRules.NONE
    ): List<Song> = anchoredShuffleOrder(currentQueue, anchorIndex, startAtZero, random, rules).map(currentQueue::get)

    /** The order of [buildAnchoredShuffleQueueSuspending] as indices of [currentQueue]. */
    suspend fun anchoredShuffleOrder(
        currentQueue: List<Song>,
        anchorIndex: Int,
        startAtZero: Boolean = false,
        random: Random = Random.Default,
        rules: ShuffleRules = ShuffleRules.NONE
    ): List<Int> = when {
        currentQueue.size <= 1 -> currentQueue.indices.toList()
        rules.isActive -> RuleBasedShuffle.anchoredOrder(currentQueue, anchorIndex, startAtZero, rules, random)
        startAtZero -> generateShuffleOrderStartAtZero(currentQueue.size, anchorIndex, random).asList()
        else -> generateShuffleOrderSuspending(currentQueue.size, anchorIndex, random).asList()
    }

    private suspend fun generateShuffleOrderStartAtZero(
        size: Int,
        anchorIndex: Int,
        random: Random = Random.Default
    ): IntArray {
        if (size <= 1) return IntArray(size) { it }
        val clampedAnchor = anchorIndex.coerceIn(0, size - 1)
        val pool = IntArray(size - 1)
        var cursor = 0
        var workSinceYield = 0
        
        for (i in 0 until size) {
            if (i != clampedAnchor) {
                pool[cursor++] = i
            }
            workSinceYield++
            if (workSinceYield >= SHUFFLE_YIELD_BATCH) {
                workSinceYield = 0
                yield()
            }
        }
        
        for (i in pool.lastIndex downTo 1) {
            val swapIndex = random.nextInt(i + 1)
            if (i != swapIndex) {
                val tmp = pool[i]
                pool[i] = pool[swapIndex]
                pool[swapIndex] = tmp
            }
            workSinceYield++
            if (workSinceYield >= SHUFFLE_YIELD_BATCH) {
                workSinceYield = 0
                yield()
            }
        }
        
        val order = IntArray(size)
        order[0] = clampedAnchor
        
        for (i in 0 until pool.size) {
            order[i + 1] = pool[i]
             workSinceYield++
            if (workSinceYield >= SHUFFLE_YIELD_BATCH) {
                workSinceYield = 0
                yield()
            }
        }
        
        return order
    }

    /**
     * Album art URIs of the songs within [radius] of [index] in [queue], without the song at
     * [index] itself. Positions outside the queue and songs without artwork are skipped, and
     * neighbours that share an album only appear once.
     */
    fun neighborArtworkUris(queue: List<Song>, index: Int, radius: Int = 1): List<String> {
        if (index !in queue.indices) return emptyList()
        return (index - radius..index + radius)
            .asSequence()
            .filter { it != index && it in queue.indices }
            .mapNotNull { queue[it].albumArtUriString?.takeIf { uri -> uri.isNotBlank() } }
            .distinct()
            .toList()
    }
}
