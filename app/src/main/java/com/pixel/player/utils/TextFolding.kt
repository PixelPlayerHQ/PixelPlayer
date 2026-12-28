package com.pixel.player.utils

import java.text.Normalizer
import java.util.Locale

/**
 * [text] as search and A-Z order compare it: lowercase, without accents and in one Unicode
 * spelling, so "beyonce" is "Beyoncé" and "isik" is "Işık". Spaces and punctuation stay, with
 * typographic marks as their ASCII ones. The result does not depend on the device language, which
 * keeps stored results comparable.
 */
fun foldText(text: String): String {
    if (text.all { it.code < ASCII_END }) return text.lowercase()
    val decomposed = Normalizer.normalize(text, Normalizer.Form.NFKD)
    val plain = buildString(decomposed.length) {
        decomposed.forEachIndexed { index, char ->
            if (!isAccent(char) || isBreveOfShortI(decomposed, index)) append(char)
        }
    }.lowercase()
    val folded = buildString(plain.length) {
        for (char in plain) {
            when (char) {
                // Letters of their own to Unicode, but typed as these where the keyboard lacks them.
                'ı' -> append('i')
                'đ', 'ð' -> append('d')
                'ø' -> append('o')
                'ł' -> append('l')
                'ħ' -> append('h')
                'ß' -> append("ss")
                'æ' -> append("ae")
                'œ' -> append("oe")
                'þ' -> append("th")
                // Sigma has this form only at the end of a word, so a longer word would not match.
                'ς' -> append('σ')
                // Typographic marks sort after Z, and nobody types them into a search.
                '‘', '’', '‚', '‹', '›', 'ʼ', 'ʻ' -> append('\'')
                '“', '”', '„', '«', '»' -> append('"')
                '\u2010', '\u2011', '\u2012', '–', '—' -> append('-')
                '¿' -> append('?')
                '¡' -> append('!')
                else -> append(char)
            }
        }
    }
    return Normalizer.normalize(folded, Normalizer.Form.NFC)
}

/**
 * What two spellings of one artist's name have in common: everything but letter case, surrounding
 * whitespace and Arabic vowel signs, which most Arabic text leaves out. Unlike in [foldText],
 * accents and hamzas count, because names that differ in them can belong to different artists.
 */
fun artistNameKey(name: String): String {
    val normalized = name.normalizeMetadataTextOrEmpty()
    val plain = if (normalized.any(::isArabicVowelSign)) normalized.filterNot(::isArabicVowelSign) else normalized
    return plain.lowercase(Locale.ROOT)
}

/** Whether [a] and [b] are spellings of one artist's name; see [artistNameKey]. */
fun isSameArtistName(a: String, b: String): Boolean = artistNameKey(a) == artistNameKey(b)

/** Tanwin, the short vowels, shadda and sukun, and the superscript alef. */
private fun isArabicVowelSign(char: Char): Boolean = char in '\u064B'..'\u0652' || char == '\u0670'

/**
 * The order of names in the library's lists, for lists sorted in memory: by [foldText], as the
 * `*_folded` columns are. Create one for each sort, because it remembers the names it has folded.
 */
fun foldedNameOrder(): Comparator<String> {
    val foldedNames = HashMap<String, String>()
    fun folded(name: String) = foldedNames.getOrPut(name) { foldText(name) }
    return Comparator { a, b -> folded(a).compareTo(folded(b)) }
}

/**
 * Whether decomposed text reads the same without [char]: accents of Latin, Greek and Cyrillic
 * letters, Hebrew points and Arabic vowel signs. In other scripts, such as Japanese or Thai, a
 * combining mark makes another sound and is kept.
 */
private fun isAccent(char: Char): Boolean =
    char in '\u0300'..'\u036F' ||
        char in '\u0591'..'\u05C7' && char.category == CharCategory.NON_SPACING_MARK ||
        char in '\u064B'..'\u065F' || char == '\u0670'

/** Cyrillic й decomposes into и and a breve, but is a letter of its own. */
private fun isBreveOfShortI(decomposed: String, index: Int): Boolean =
    decomposed[index] == '\u0306' && index > 0 && decomposed[index - 1].let { it == 'и' || it == 'И' }

private const val ASCII_END = 0x80
