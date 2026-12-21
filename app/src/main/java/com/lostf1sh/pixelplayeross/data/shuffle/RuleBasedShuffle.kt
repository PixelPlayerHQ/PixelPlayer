package com.lostf1sh.pixelplayeross.data.shuffle

import com.lostf1sh.pixelplayeross.data.model.Song
import java.util.PriorityQueue
import kotlin.math.ln
import kotlin.random.Random

/**
 * Shuffles that follow [ShuffleRules] (mucke-style shuffle rules):
 *
 * - Favor liked songs: a weighted random permutation (Efraimidis-Spirakis). Every song still
 *   plays once; a liked song is [LIKED_WEIGHT] times as likely as another to come next.
 * - Spread artists: the shuffled order is re-sequenced so no artist plays twice in a row
 *   whenever the songs allow it, keeping the shuffled order otherwise. When one artist holds
 *   more than half of what is left, its songs go first among the alternatives so the fewest
 *   repeats remain. Songs without a known artist never count as a repeat.
 *
 * Runs in O(n log n), so whole-library shuffles stay quick.
 */
object RuleBasedShuffle {
    /** How much likelier a liked song is to come next than another song. */
    const val LIKED_WEIGHT = 3.0

    private val UNKNOWN_ARTISTS = setOf("", "unknown", "unknown artist", "<unknown>")

    /**
     * [songs] with the song at [anchorIndex] kept in place, at the start when [startAtZero], and
     * the others shuffled by [rules]. The playing song leads, so the first shuffled song avoids
     * its artist too.
     */
    fun anchoredSongs(
        songs: List<Song>,
        anchorIndex: Int,
        startAtZero: Boolean,
        rules: ShuffleRules,
        random: Random = Random.Default,
    ): List<Song> {
        if (songs.size <= 1) return songs.toList()
        val anchor = anchorIndex.coerceIn(0, songs.lastIndex)
        val anchorSong = songs[anchor]
        val others = ArrayList<Song>(songs.size - 1)
        songs.forEachIndexed { index, song -> if (index != anchor) others += song }
        val leads = startAtZero || anchor == 0
        val ordered = order(
            items = others,
            rules = rules,
            random = random,
            isLiked = { it.id in rules.likedSongIds },
            artistOf = ::artistOf,
            previousArtist = if (leads) artistOf(anchorSong) else null,
        )
        val result = ArrayList<Song>(songs.size)
        val insertAt = if (leads) 0 else anchor
        for (index in 0 until insertAt) result += ordered[index]
        result += anchorSong
        for (index in insertAt until ordered.size) result += ordered[index]
        return result
    }

    /** [songs] in an order following [rules], the first one included. */
    fun songs(songs: List<Song>, rules: ShuffleRules, random: Random = Random.Default): List<Song> = order(
        items = songs,
        rules = rules,
        random = random,
        isLiked = { it.id in rules.likedSongIds },
        artistOf = ::artistOf,
    )

    /**
     * [items] in a random order following [rules]. [previousArtist] is the artist that plays
     * right before the first item, when known.
     */
    fun <T> order(
        items: List<T>,
        rules: ShuffleRules,
        random: Random,
        isLiked: (T) -> Boolean,
        artistOf: (T) -> String?,
        previousArtist: String? = null,
    ): List<T> {
        if (items.size <= 1) return items.toList()
        val base = if (rules.favorLiked) {
            weightedOrder(items.size, random) { if (isLiked(items[it])) LIKED_WEIGHT else 1.0 }
        } else {
            uniformOrder(items.size, random)
        }
        val order = if (rules.spreadArtists) {
            val groups = HashMap<String, Int>()
            val groupOf = IntArray(items.size)
            var nextGroup = 0
            for (index in items.indices) {
                val artist = artistKey(artistOf(items[index]))
                // Unknown artists are each their own group, so they never count as a repeat.
                groupOf[index] = if (artist == null) nextGroup++ else groups.getOrPut(artist) { nextGroup++ }
            }
            val previousGroup = artistKey(previousArtist)?.let { groups[it] } ?: -1
            spread(base, groupOf, nextGroup, previousGroup)
        } else {
            base
        }
        return List(order.size) { items[order[it]] }
    }

    internal fun artistKey(artist: String?): String? =
        artist?.trim()?.lowercase()?.takeUnless { it in UNKNOWN_ARTISTS }

    private fun artistOf(song: Song): String = song.primaryArtist.name

    private fun uniformOrder(size: Int, random: Random): IntArray {
        val order = IntArray(size) { it }
        for (i in order.lastIndex downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = order[i]
            order[i] = order[j]
            order[j] = tmp
        }
        return order
    }

    /**
     * Weighted random permutation: each item draws `ln(u) / weight` and the highest draws come
     * first, which picks items one by one with probability proportional to their weight.
     */
    private inline fun weightedOrder(size: Int, random: Random, weightOf: (Int) -> Double): IntArray {
        val keys = DoubleArray(size) { index ->
            // 1 - nextDouble() is in (0, 1], so the logarithm stays finite.
            ln(1.0 - random.nextDouble()) / weightOf(index)
        }
        return (0 until size).sortedByDescending { keys[it] }.toIntArray()
    }

    /**
     * Re-sequences [order] so consecutive items avoid sharing a group where possible: each step
     * takes the earliest remaining item of a group other than the last one, unless one group
     * holds more than half of what is left, which then has to go now.
     */
    private fun spread(order: IntArray, groupOf: IntArray, groupCount: Int, previousGroup: Int): IntArray {
        val size = order.size
        // Positions in [order] of each group's items, ascending (compressed rows).
        val counts = IntArray(groupCount)
        for (item in order) counts[groupOf[item]]++
        val start = IntArray(groupCount + 1)
        for (group in 0 until groupCount) start[group + 1] = start[group] + counts[group]
        val positions = IntArray(size)
        val fill = start.copyOf(groupCount)
        for (position in 0 until size) positions[fill[groupOf[order[position]]]++] = position
        val head = IntArray(groupCount)
        val remaining = counts

        // Earliest next item per group: entries pack (position, group); stale entries are skipped.
        val byPosition = PriorityQueue<Long>(groupCount.coerceAtLeast(1))
        // Largest group: entries pack (remaining, group), highest first; stale entries are skipped.
        val bySize = PriorityQueue<Long>(groupCount.coerceAtLeast(1), compareByDescending { it })
        for (group in 0 until groupCount) {
            if (remaining[group] == 0) continue
            byPosition += pack(positions[start[group]], group)
            bySize += pack(remaining[group], group)
        }

        fun nextPositionOf(group: Int) = positions[start[group] + head[group]]

        fun liveEarliest(): Long? {
            while (true) {
                val entry = byPosition.peek() ?: return null
                val group = low(entry)
                if (remaining[group] > 0 && nextPositionOf(group) == high(entry)) return entry
                byPosition.poll()
            }
        }

        val result = IntArray(size)
        var previous = previousGroup
        for (step in 0 until size) {
            val left = size - step
            var largest = bySize.peek()!!
            while (remaining[low(largest)] != high(largest)) {
                bySize.poll()
                largest = bySize.peek()!!
            }
            val chosen = if (2 * high(largest) > left) {
                low(largest)
            } else {
                val first = liveEarliest()!!
                if (low(first) != previous) {
                    low(first)
                } else {
                    byPosition.poll()
                    val second = liveEarliest()
                    byPosition += first
                    if (second == null) low(first) else low(second)
                }
            }
            result[step] = order[nextPositionOf(chosen)]
            head[chosen]++
            remaining[chosen]--
            if (remaining[chosen] > 0) {
                byPosition += pack(nextPositionOf(chosen), chosen)
                bySize += pack(remaining[chosen], chosen)
            }
            previous = chosen
        }
        return result
    }

    private fun pack(high: Int, low: Int): Long = (high.toLong() shl 32) or low.toLong()
    private fun high(entry: Long): Int = (entry ushr 32).toInt()
    private fun low(entry: Long): Int = entry.toInt()
}
