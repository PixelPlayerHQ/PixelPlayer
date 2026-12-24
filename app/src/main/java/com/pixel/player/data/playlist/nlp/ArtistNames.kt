package com.pixel.player.data.playlist.nlp

import kotlin.math.abs

/**
 * Finds the artists of a library in the words of a request. Built once per [LibraryIndex], so
 * reading a request costs a lookup per word instead of a search per artist.
 */
internal class ArtistNames(songs: List<IndexedSong>) {

    /** An artist name found in a request. [artists] holds every library spelling of those words. */
    class Match(val start: Int, val end: Int, val artists: Set<String>)

    private class Name(val words: List<String>) {
        val artists = HashSet<String>()
        var songs = 0
    }

    private val names: Collection<Name>
    private val byFirstWord: Map<String, List<Name>>

    init {
        val byWords = HashMap<List<String>, Name>()
        val wordsOf = HashMap<String, List<String>>()
        for (song in songs) {
            for (artist in song.artistNames) {
                val words = wordsOf.getOrPut(artist) { NlpText.words(artist) }
                if (words.isEmpty()) continue
                val name = byWords.getOrPut(words) { Name(words) }
                name.artists.add(artist)
                name.songs++
            }
        }
        names = byWords.values
        byFirstWord = names.groupBy { it.words.first() }
    }

    /** Artists by their name as one word, the way "AC/DC", "Jay-Z" and "P!nk" are often typed. */
    private val bySpelling: Map<String, List<Name>> by lazy {
        val result = HashMap<String, MutableList<Name>>()
        for (name in names) {
            for (spelling in name.artists.mapTo(HashSet(), ::spellingOf)) {
                if (spelling.isNotEmpty()) result.getOrPut(spelling) { ArrayList(1) }.add(name)
            }
        }
        result
    }

    /** Words of names in scripts written without spaces, to find them inside a run of text. */
    val unspacedWords: Set<String> by lazy {
        names.asSequence().flatMap { it.words }
            .filterTo(HashSet()) { NlpText.isUnspaced(it[0]) && NlpText.letterCount(it) >= MIN_UNSPACED_LETTERS }
    }

    /** Every complete artist name in [words], longest first; they may overlap. */
    fun matches(words: List<String>): List<Match> = words.indices.flatMap { start ->
        byFirstWord[words[start]].orEmpty().mapNotNull { name ->
            val end = start + name.words.size
            if (end <= words.size && words.subList(start, end) == name.words) Match(start, end, name.artists) else null
        }
    }.sortedByDescending { match -> words.subList(match.start, match.end).sumOf { it.length } }

    /** Artists written exactly like [text] once spaces and punctuation are left out. */
    fun spelled(text: String): Set<String> = bySpelling[text].orEmpty().flatMapTo(HashSet()) { it.artists }

    /** The artist one letter away from [text], for typing mistakes in names long enough to be sure. */
    fun misspelled(text: String): Set<String> = bySpelling.entries.asSequence()
        .filter { (spelling, _) -> spelling.length >= MIN_TYPO_LENGTH && isOneEditApart(text, spelling) }
        .flatMap { it.value }
        .maxByOrNull { it.songs }?.artists.orEmpty()

    /** The artist with the most songs whose name has all of [words], for "Einaudi" or "Eilish". */
    fun containing(words: List<String>): Set<String> {
        if (words.none { NlpText.letterCount(it) >= MIN_PARTIAL_LETTERS }) return emptySet()
        return names.filter { it.words.containsAll(words) }.maxByOrNull { it.songs }?.artists.orEmpty()
    }

    private fun spellingOf(artist: String): String = NlpText.fold(
        buildString(artist.length) {
            artist.forEachIndexed { i, c ->
                when {
                    c.isLetterOrDigit() -> append(c)
                    c == '$' -> append('s')
                    c == '!' && isLetterAt(artist, i - 1) && isLetterAt(artist, i + 1) -> append('i')
                }
            }
        }
    )

    private fun isLetterAt(text: String, index: Int): Boolean = text.getOrNull(index)?.isLetter() == true

    /** One letter added, left out or replaced. */
    private fun isOneEditApart(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) return false
        val short = if (a.length <= b.length) a else b
        val long = if (a.length <= b.length) b else a
        var same = 0
        while (same < short.length && short[same] == long[same]) same++
        if (same == long.length) return false
        val shortRest = if (short.length == long.length) same + 1 else same
        return short.substring(shortRest) == long.substring(same + 1)
    }

    private companion object {
        const val MIN_UNSPACED_LETTERS = 2
        const val MIN_PARTIAL_LETTERS = 4
        const val MIN_TYPO_LENGTH = 5
    }
}
