package com.pixel.player.data.playlist.nlp

import java.text.Normalizer
import java.util.Collections

/**
 * Pure, allocation-light text utilities shared by the offline NLP engine.
 *
 * Everything here is deterministic and side-effect free so it can be unit tested in
 * isolation and reused for both query parsing and library indexing. The two invariants
 * that make matching work are:
 *
 *  1. Both the query terms and the library terms are pushed through the exact same
 *     [normalize] + [stem] pipeline, so accents and simple inflections cancel out on
 *     both sides ("melancólico" == "melancolico", "relajantes" ~ "relajante").
 *  2. The stemmer is intentionally conservative — it only strips endings that are
 *     overwhelmingly inflectional in English and Spanish, to avoid collapsing unrelated
 *     words (a classic over-stemming failure).
 */
object NlpText {

    private val COMBINING_MARKS = "\\p{Mn}+".toRegex()

    /** Splits on any run of characters that are not letters, digits, or '#' (for hashtags/decades). */
    private val TOKEN_SPLIT = "[^\\p{L}\\p{Nd}#]+".toRegex()

    /** The Arabic article with the prefixes written onto it, longest first. */
    private val ARABIC_ARTICLES = listOf("وال", "بال", "لل", "ال")
    private const val MIN_LETTERS_AFTER_ARTICLE = 3

    /**
     * Lowercases and folds diacritics so accented and unaccented spellings compare equal.
     * Uses NFD decomposition then drops Unicode combining marks: `Ñ` -> `n`, `á` -> `a`.
     */
    fun normalize(text: String): String {
        if (text.all { it.code < ASCII_END }) return text.lowercase()
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return COMBINING_MARKS.replace(decomposed, "")
    }

    /**
     * Normalizes then splits into tokens, dropping single-character tokens (they carry no
     * signal and inflate document frequency). Order is preserved; duplicates are kept so
     * callers can decide whether to dedupe.
     */
    fun tokenize(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return TOKEN_SPLIT.split(normalize(text))
            .filter { it.length > 1 }
    }

    /**
     * Where the words of [normalized] text are. A word is a run of letters, digits and '#', cut
     * where a script written without spaces meets another one ("90年代", "queen的歌"). Unlike
     * [tokenize] it keeps single characters, so names like "AC/DC" and "Guns N' Roses" stay whole.
     */
    fun wordRanges(normalized: String): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        var start = -1
        for (i in 0..normalized.length) {
            val inWord = i < normalized.length && isWordChar(normalized, i)
            if (start >= 0 && (!inWord || isUnspaced(normalized[i]) != isUnspaced(normalized[i - 1]))) {
                ranges.add(start until i)
                start = -1
            }
            if (inWord && start < 0) start = i
        }
        return ranges
    }

    /** The words of [normalized] text; see [wordRanges]. */
    fun words(normalized: String): List<String> = wordRanges(normalized).map { normalized.substring(it) }

    /** Identity of a title or name that ignores its punctuation and spacing. */
    fun wordKey(normalized: String): String = words(normalized).joinToString(" ")

    /** True when [phrase] occurs in [words], as whole words in the same order. */
    fun containsWords(words: List<String>, phrase: List<String>): Boolean =
        phrase.isNotEmpty() && Collections.indexOfSubList(words, phrase) >= 0

    private fun isWordChar(text: String, index: Int): Boolean {
        val c = text[index]
        return c.isLetterOrDigit() || c == '#' || (c.isSurrogate() && isSupplementaryLetter(text, index))
    }

    private fun isSupplementaryLetter(text: String, index: Int): Boolean {
        val start = if (text[index].isHighSurrogate()) index else index - 1
        return start >= 0 && Character.isLetter(text.codePointAt(start))
    }

    /** True for scripts written without spaces between words, and Korean, which attaches particles. */
    fun isUnspaced(c: Char): Boolean = c >= '\u0E00' && (
        c <= '\u0E7F' || // Thai
            c in '\u1100'..'\u11FF' || c in '\u3130'..'\u318F' || c in '\uA960'..'\uA97F' || c in '\uAC00'..'\uD7FF' || // Hangul
            c in '\u3040'..'\u30FF' || c in '\u31F0'..'\u31FF' || c in '\uFF66'..'\uFF9F' || // Kana
            c in '\u3005'..'\u3007' || c in '\u3400'..'\u9FFF' || c in '\uF900'..'\uFAFF' || c.isSurrogate() // Han
        )

    /**
     * True when [index] does not split a Hangul syllable of [normalized] text, where [normalize]
     * leaves a syllable as its separate letters.
     */
    fun isSyllableStart(normalized: String, index: Int): Boolean =
        index >= normalized.length || !isInsideSyllable(normalized[index])

    /** Characters a reader counts in a [normalized] word: a decomposed Hangul syllable is one. */
    fun letterCount(normalized: String): Int = normalized.count { !isInsideSyllable(it) }

    /** Vowels and final consonants of a decomposed Hangul syllable. */
    private fun isInsideSyllable(c: Char): Boolean = c in '\u1160'..'\u11FF'

    /**
     * Folds a [normalized] word further, to match request vocabulary however it is typed: Turkish
     * dotless i, đ and ß without their keyboards, other digits as 0-9, and Arabic words without the
     * attached article. Names are never folded.
     */
    fun fold(normalized: String): String {
        if (normalized.all { it.code < ASCII_END }) return normalized
        val folded = buildString(normalized.length) {
            for (c in normalized) {
                when {
                    c == 'ı' -> append('i')
                    c == 'đ' -> append('d')
                    c == 'ß' -> append("ss")
                    c == 'ة' -> append('ه')
                    c == 'ى' -> append('ي')
                    c.isDigit() -> append('0' + c.digitToInt())
                    else -> append(c)
                }
            }
        }
        val article = ARABIC_ARTICLES.firstOrNull {
            folded.startsWith(it) && folded.length - it.length >= MIN_LETTERS_AFTER_ARTICLE
        } ?: return folded
        return folded.substring(article.length)
    }

    /** [tokenize] followed by [stem] on each token. */
    fun stemTokens(text: String): List<String> = tokenize(text).map { stem(it) }

    /**
     * Conservative light stemmer for English and Spanish inflection. Applied symmetrically
     * to query and library terms — it does not need to produce linguistically correct
     * lemmas, only *stable, convergent* ones so that different surface forms of the same
     * word reduce to an identical stem.
     *
     * The ordering is deliberate. Spanish pluralizes vowel-ending words with `-s`
     * (relajante -> relajantes) and consonant-ending words with `-es`
     * (canción -> canciones). Dropping a single trailing `s`, then a trailing `e`, then a
     * gender vowel makes both the singular and the plural converge:
     *   relajantes -> relajante -> relajant   ==   relajante -> relajant
     *   canciones  -> cancione  -> cancion    ==   cancion   -> cancion
     *   nuevos/nueva/nuevo/nuevas             ->   nuev
     *
     * No drop ever reduces a stem below [MIN_STEM_LENGTH], which protects short words
     * (love, data, song, rock) from being mangled. Tokens containing digits (decades,
     * years, "mp3") are returned untouched.
     */
    fun stem(token: String): String {
        if (token.length <= MIN_STEM_LENGTH) return token
        if (token.any { it.isDigit() }) return token

        var t = token

        // English gerund / past tense are terminal — a gerund won't also carry a plural.
        if (t.endsWith("ing") && t.length - 3 >= MIN_STEM_LENGTH) return undouble(t.dropLast(3))
        if (t.endsWith("ed") && t.length - 2 >= MIN_STEM_LENGTH) return undouble(t.dropLast(2))

        // Plural: strip a single trailing `s`. This turns `-es` into `-e`, which the next
        // rule then removes, converging consonant-plurals with their singular.
        if (t.endsWith("s") && t.length - 1 >= MIN_STEM_LENGTH) t = t.dropLast(1)

        // Trailing `e` (bridges vowel-plural singulars and consonant-plural stems).
        if (t.endsWith("e") && t.length - 1 >= MIN_STEM_LENGTH) t = t.dropLast(1)

        // Spanish gender vowel (relajanta/relajanto style; also electronica -> electronic).
        if ((t.endsWith("o") || t.endsWith("a")) && t.length - 1 >= MIN_STEM_LENGTH) {
            t = t.dropLast(1)
        }

        return t
    }

    /**
     * English doubles the final consonant of a short verb before `-ing`/`-ed` (run -> running,
     * jog -> jogging), so stripping the suffix alone leaves `runn`, which never meets `run`.
     * `l`, `s` and `z` are skipped because they double in the base form itself (chill, miss,
     * buzz). This is the one place a stem may drop below [MIN_STEM_LENGTH]: the base verb is
     * short enough to be returned untouched, so the gerund has to come down to meet it.
     */
    private fun undouble(stem: String): String {
        val last = stem.last()
        if (stem.length <= UNDOUBLED_MIN_LENGTH || last != stem[stem.length - 2]) return stem
        if (last in "aeioulsz") return stem
        return stem.dropLast(1)
    }

    private const val UNDOUBLED_MIN_LENGTH = 3
    private const val ASCII_END = 128

    /** Minimum characters a stem may keep. Below this, inflectional stripping is skipped. */
    const val MIN_STEM_LENGTH = 4
}
