package com.lostf1sh.pixelplayeross.data.playlist.importer

import java.text.Normalizer

/**
 * Text keys for matching song, artist and playlist names written by other apps and people:
 * case, diacritics, punctuation and "feat." credits do not matter, and the loose title also
 * drops version notes ("(Remastered 2011)", "- Radio Edit").
 */
object PlaylistTextNormalizer {
    private val MARKS = Regex("\\p{M}+")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val SPACES = Regex("\\s+")

    /** "(feat. X)", "[ft X]", "(featuring X)", "(with X)" anywhere in a title. */
    private val BRACKETED_FEATURING = Regex("\\s*[(\\[{]\\s*(?:feat\\.?|ft\\.?|featuring|with)\\s[^)\\]}]*[)\\]}]", RegexOption.IGNORE_CASE)

    /** A trailing " feat. X" / " ft. X" / " featuring X" credit. */
    private val TRAILING_FEATURING = Regex("\\s+(?:feat\\.?|ft\\.?|featuring)\\s.*$", RegexOption.IGNORE_CASE)

    private val BRACKETED = Regex("\\s*[(\\[{][^)\\]}]*[)\\]}]")

    /** " - Remastered 2009", " - Live", " - Radio Edit": a dash note after the title. */
    private val DASH_NOTE = Regex(
        "\\s+[-–—]\\s+.*\\b(?:remaster(?:ed)?|live|edit|version|mix|remix|mono|stereo|acoustic|demo|bonus|deluxe|single|instrumental)\\b.*$",
        RegexOption.IGNORE_CASE,
    )

    private val ARTIST_SEPARATORS = Regex(
        "\\s*(?:,|;|/|&|\\+|\\bx\\b|\\band\\b|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bvs\\.?|\\bwith\\b)\\s*",
        RegexOption.IGNORE_CASE,
    )

    private val SPECIAL_LETTERS = mapOf(
        'ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ł' to "l", 'đ' to "d", 'ð' to "d", 'þ' to "th", 'ı' to "i",
    )

    /** Lowercase letters and digits separated by single spaces, without diacritics. */
    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD).replace(MARKS, "")
        val folded = if (decomposed.none { it in SPECIAL_LETTERS }) decomposed else buildString(decomposed.length) {
            for (char in decomposed) append(SPECIAL_LETTERS[char] ?: char)
        }
        return folded.replace("&", " and ").replace(NON_WORD, " ").replace(SPACES, " ").trim()
    }

    /** The title without "feat." credits. */
    fun titleKey(title: String): String =
        normalize(title.replace(BRACKETED_FEATURING, "").replace(TRAILING_FEATURING, ""))

    /** The title without credits and version notes; falls back to [titleKey] if nothing is left. */
    fun looseTitleKey(title: String): String {
        val stripped = title.replace(BRACKETED_FEATURING, "").replace(TRAILING_FEATURING, "")
            .replace(BRACKETED, "").replace(DASH_NOTE, "")
        return normalize(stripped).ifEmpty { titleKey(title) }
    }

    /** Every credited artist of [artist] ("A feat. B & C" is A, B and C) as keys. */
    fun artistKeys(artist: String): Set<String> =
        artist.split(ARTIST_SEPARATORS).mapNotNullTo(LinkedHashSet()) { part ->
            normalize(part).takeIf { it.isNotEmpty() && it !in UNKNOWN_ARTISTS }
        }

    /** The whole credit as one key, "the" prefix dropped ("The Beatles" = "Beatles"). */
    fun artistKey(artist: String): String = normalize(artist).removePrefix("the ")

    /**
     * The candidate named [name]: the exact name, else the only one starting with it, else the
     * shortest one containing it. Null when nothing fits or several fit equally.
     */
    fun <T> bestNameMatch(candidates: List<T>, name: String, nameOf: (T) -> String): T? {
        val key = normalize(name)
        if (key.isEmpty()) return null
        val keyed = candidates.map { it to normalize(nameOf(it)) }
        keyed.firstOrNull { it.second == key }?.let { return it.first }
        keyed.filter { it.second.startsWith(key) }.singleOrNull()?.let { return it.first }
        val containing = keyed.filter { key in it.second }
        val shortest = containing.minOfOrNull { it.second.length } ?: return null
        return containing.filter { it.second.length == shortest }.singleOrNull()?.first
    }

    /** 1 for equal strings down to 0 for nothing in common, by edit distance. */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val longest = maxOf(a.length, b.length)
        if (longest == 0) return 1.0
        return 1.0 - editDistance(a, b).toDouble() / longest
    }

    private fun editDistance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private val UNKNOWN_ARTISTS = setOf("unknown", "unknown artist", "various artists", "various")
}
