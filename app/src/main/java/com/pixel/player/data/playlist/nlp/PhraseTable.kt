package com.pixel.player.data.playlist.nlp

/**
 * Phrases, as lists of words, and what each stands for. A phrase word ending in [ANY_ENDING]
 * accepts every word that starts with it ("fro*" covers "froh" and "frohe"); only a phrase's own
 * words match, never a part of a longer word.
 */
internal class PhraseTable<T>(phrases: Iterable<Pair<List<String>, T>>) {

    /** The values of every phrase of [length] words that matched. */
    class Match<T>(val length: Int, val values: List<T>)

    private class Entry<T>(val words: List<String>, val value: T)

    private val byFirstWord = HashMap<String, MutableList<Entry<T>>>()

    /** Entries whose first word accepts any ending, so it cannot be looked up. */
    private val byFirstPrefix = ArrayList<Entry<T>>()
    private var longest = 0

    init {
        for ((words, value) in phrases) {
            val first = words.firstOrNull() ?: continue
            val entry = Entry(words, value)
            if (first.endsWith(ANY_ENDING)) byFirstPrefix.add(entry)
            else byFirstWord.getOrPut(first) { ArrayList(1) }.add(entry)
            longest = maxOf(longest, words.size)
        }
    }

    /** The longest phrase that starts at [start] and ends by [end]. */
    fun longestAt(words: List<String>, start: Int, end: Int = words.size): Match<T>? {
        if (start >= end) return null
        val values = ArrayList<T>(2)
        var length = 0
        for (entries in listOf(byFirstWord[words[start]].orEmpty(), byFirstPrefix)) {
            for (entry in entries) {
                val size = entry.words.size
                if (size < length || start + size > end || !fits(entry.words, words, start)) continue
                if (size > length) {
                    values.clear()
                    length = size
                }
                values.add(entry.value)
            }
        }
        return if (length == 0) null else Match(length, values)
    }

    /** The longest phrase whose last word is right before [end], starting no earlier than [from]. */
    fun longestEndingAt(words: List<String>, end: Int, from: Int = 0): Match<T>? {
        for (start in maxOf(from, end - longest) until end) {
            val match = longestAt(words, start, end)
            if (match != null && match.length == end - start) return match
        }
        return null
    }

    /** Every word used in a phrase, without the ending mark. */
    fun vocabulary(): Set<String> = (byFirstWord.values.flatten() + byFirstPrefix)
        .flatMapTo(HashSet()) { entry -> entry.words.map { it.removeSuffix(ANY_ENDING.toString()) } }

    private fun fits(phrase: List<String>, words: List<String>, start: Int): Boolean = phrase.indices.all { i ->
        val expected = phrase[i]
        val word = words[start + i]
        if (expected.endsWith(ANY_ENDING)) word.regionMatches(0, expected, 0, expected.length - 1) else word == expected
    }

    companion object {
        const val ANY_ENDING = '*'
    }
}
