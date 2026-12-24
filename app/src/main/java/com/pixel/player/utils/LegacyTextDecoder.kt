package com.pixel.player.utils

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Decodes the whole array from [offset] on, or returns null when a byte is not valid in [charset]. */
internal fun ByteArray.decodeOrNull(charset: Charset, offset: Int = 0): String? =
    try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(this, offset, size - offset))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

/**
 * Reads text saved in an encoding from before UTF-8, which nothing in the file names. (The public
 * Android SDK leaves ICU's `CharsetDetector` out.)
 *
 * An encoding is only accepted when most of its non-ASCII bytes form what people write in it:
 * everyday characters for the East Asian encodings, well-formed words for the others. A wrong
 * choice would turn every line into nonsense, so doubtful text is refused.
 */
internal object LegacyTextDecoder {

    fun decode(bytes: ByteArray): String? =
        decodeEastAsian(bytes) ?: decodeCyrillic(bytes) ?: decodeLatin(bytes)

    // Two-byte encodings. Each keeps its everyday characters in a block of their own.

    private const val MIN_EVERYDAY_SHARE = 0.8

    /** Quotes and accents of Western text can pass for kanji, but never for kana. */
    private const val MIN_KANA_SHARE = 0.2

    private fun decodeEastAsian(bytes: ByteArray): String? {
        var pairs = 0
        var simplified = 0
        var traditional = 0
        var korean = 0
        forEachPair(bytes, isLead = { it >= 0x80 }) { lead, trail ->
            pairs++
            val highTrail = trail >= 0xA1
            if (highTrail && (lead in 0xB0..0xD7 || lead in 0xA1..0xA9)) simplified++
            if (highTrail && (lead in 0xB0..0xC8 || lead in 0xA1..0xA3)) korean++
            if (lead in 0xA1..0xC6 && (highTrail || trail in 0x40..0x7E)) traditional++
        }
        var kana = 0
        var japanese = 0
        var japanesePairs = 0
        forEachPair(bytes, isLead = { it in 0x81..0x9F || it >= 0xE0 }) { lead, trail ->
            japanesePairs++
            val isKana = lead == 0x82 && trail in 0x9F..0xF1 || lead == 0x83 && trail in 0x40..0x96
            if (isKana) kana++
            if (isKana || lead == 0x81 || lead in 0x88..0x97) japanese++
        }

        // Korean first: its block lies inside the simplified Chinese one.
        val candidates = listOf(
            "EUC-KR" to share(korean, pairs),
            "GB18030" to share(simplified, pairs),
            "Big5" to share(traditional, pairs),
            "Shift_JIS" to if (share(kana, japanesePairs) >= MIN_KANA_SHARE) share(japanese, japanesePairs) else 0.0
        )
        return candidates
            .filter { (_, everydayShare) -> everydayShare >= MIN_EVERYDAY_SHARE }
            .sortedByDescending { (_, everydayShare) -> everydayShare }
            .firstNotNullOfOrNull { (charset, _) -> bytes.decodeOrNull(Charset.forName(charset)) }
    }

    private inline fun forEachPair(bytes: ByteArray, isLead: (Int) -> Boolean, action: (lead: Int, trail: Int) -> Unit) {
        var index = 0
        while (index < bytes.size) {
            val lead = bytes[index].toInt() and 0xFF
            if (isLead(lead) && index + 1 < bytes.size) {
                action(lead, bytes[index + 1].toInt() and 0xFF)
                index++
            }
            index++
        }
    }

    private fun share(part: Int, whole: Int): Double = if (whole == 0) 0.0 else part.toDouble() / whole

    // Cyrillic: whole words of non-ASCII letters.

    private const val CYRILLIC_VOWELS = "аеёиоуыэюяіїє"
    private const val MIN_WELL_FORMED_SHARE = 0.85

    // Other alphabets read as Cyrillic have too few vowels: Greek and Hebrew stay well below this.
    private const val MIN_VOWEL_SHARE = 0.3

    private fun decodeCyrillic(bytes: ByteArray): String? =
        bytes.decodeOrNull(Charset.forName("windows-1251"))?.takeIf(::readsAsCyrillic)
            // Hebrew in windows-1255 reads as KOI8-R in capitals only.
            ?: bytes.decodeOrNull(Charset.forName("KOI8-R"))
                ?.takeIf { text -> readsAsCyrillic(text) && text.any { it in 'а'..'я' } }

    private fun readsAsCyrillic(text: String): Boolean {
        var words = 0
        var wellFormed = 0
        var letters = 0
        var vowels = 0
        for (word in WORD_REGEX.findAll(text)) {
            val cyrillic = word.value.count { it in '\u0400'..'\u04FF' }
            if (cyrillic == 0) continue
            words++
            if (cyrillic == word.value.length && hasPlainCase(word.value)) wellFormed++
            letters += cyrillic
            vowels += word.value.count { it.lowercaseChar() in CYRILLIC_VOWELS }
        }
        return share(wellFormed, words) >= MIN_WELL_FORMED_SHARE && share(vowels, letters) >= MIN_VOWEL_SHARE
    }

    // Latin: ASCII words with some accented letters or typographic quotes.

    /**
     * The accented letters of the languages written in each encoding. When two explain the text
     * equally well, the first one is meant.
     */
    private val LATIN_LETTERS = listOf(
        "windows-1252" to "àâäãáåæçéèêëíìîïñóòôöõøúùûüÿœß",
        "windows-1254" to "âçğıiîöşûü",
        "windows-1250" to "áäâăąćčçďđéęěëíîłĺľńňóöôőŕřśšşťţúüůűýźžżß"
    )
    private const val MAX_ACCENTED_SHARE = 0.4
    private const val MIN_EXPECTED_LETTER_SHARE = 0.9

    private fun decodeLatin(bytes: ByteArray): String? =
        LATIN_LETTERS
            .mapNotNull { (charset, letters) ->
                bytes.decodeOrNull(Charset.forName(charset))?.let { it to expectedLetterShare(it, letters) }
            }
            .filter { (_, expectedShare) -> expectedShare >= MIN_EXPECTED_LETTER_SHARE }
            .maxByOrNull { (_, expectedShare) -> expectedShare }
            ?.first

    /** The share of non-ASCII characters in [text] that [letters] explain, 0 when they are too many. */
    private fun expectedLetterShare(text: String, letters: String): Double {
        var asciiLetters = 0
        var expected = 0
        var unexpected = 0
        for (index in text.indices) {
            val char = text[index]
            when {
                char.code < 0x80 -> if (char.isLetter()) asciiLetters++
                // Portuguese only writes õ before an e; elsewhere it is a misread Hungarian ő.
                char.lowercaseChar() == 'õ' && text.getOrNull(index + 1)?.lowercaseChar() != 'e' -> unexpected++
                // A capital after a small letter, or a sign between two letters, is a misread letter.
                char.lowercaseChar() in letters || char == 'İ' ->
                    if (char.isUpperCase() && text.getOrNull(index - 1)?.isLowerCase() == true) unexpected++ else expected++
                char in APOSTROPHES -> Unit
                char !in PUNCTUATION || isLetterAt(text, index - 1) && isLetterAt(text, index + 1) -> unexpected++
            }
        }
        val accented = expected + unexpected
        return when {
            accented == 0 -> 1.0
            share(accented, accented + asciiLetters) > MAX_ACCENTED_SHARE -> 0.0
            else -> share(expected, accented)
        }
    }

    private const val APOSTROPHES = "’‘´–—…"
    private const val PUNCTUATION = "“”„«»‹›¡¿·•°©®™\u00A0"
    private val WORD_REGEX = Regex("""\p{L}+""")

    private fun isLetterAt(text: String, index: Int): Boolean = text.getOrNull(index)?.isLetter() == true

    /** All small, all capital, or only the first letter capital. */
    private fun hasPlainCase(word: String): Boolean =
        word.drop(1).none { it.isUpperCase() } || word.none { it.isLowerCase() }
}
