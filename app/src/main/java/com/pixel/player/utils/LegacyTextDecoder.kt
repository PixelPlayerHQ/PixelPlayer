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
 * Decodes a text file from another app by its byte order mark, else as UTF-8, else in the encoding
 * [LegacyTextDecoder] recognizes. Null when none of them fits.
 */
internal fun ByteArray.decodeTextFile(): String? = when {
    startsWith(0xEF, 0xBB, 0xBF) -> decodeOrNull(Charsets.UTF_8, offset = 3)
    startsWith(0xFF, 0xFE) -> decodeOrNull(Charsets.UTF_16LE, offset = 2)
    startsWith(0xFE, 0xFF) -> decodeOrNull(Charsets.UTF_16BE, offset = 2)
    else -> decodeOrNull(Charsets.UTF_8) ?: LegacyTextDecoder.decode(this)
}

private fun ByteArray.startsWith(vararg prefix: Int): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it].toByte() }

/**
 * Reads text saved in an encoding from before UTF-8, which nothing in the file names. (The public
 * Android SDK leaves ICU's `CharsetDetector` out.)
 *
 * An encoding is only accepted when most of its non-ASCII bytes form what people write in it:
 * everyday characters for the East Asian encodings, well-formed words for the others. A wrong
 * choice would turn every line into nonsense, so doubtful text is refused.
 */
internal object LegacyTextDecoder {

    fun decode(bytes: ByteArray): String? {
        val eastAsian = eastAsianReadings(bytes)
        if (eastAsian.none { familiarity(it) >= MIN_FAMILIAR_SHARE }) decodeThai(bytes)?.let { return it }
        return if (eastAsian.isEmpty()) decodeCyrillic(bytes) ?: decodeLatin(bytes) else mostFamiliar(eastAsian)
    }

    // Thai: one byte per letter, in the bytes of Chinese characters, so its spelling has to tell.

    private val THAI = '\u0E01'..'\u0E5B'
    private val THAI_CONSONANTS = 'ก'..'ฮ'
    private val THAI_LETTERS = 'ก'..'\u0E4E'
    private val THAI_VOWELS_AND_TONES = 'ะ'..'\u0E4E'
    private const val THAI_VOWEL_SIGNS = "\u0E31\u0E34\u0E35\u0E36\u0E37\u0E38\u0E39"
    private const val THAI_TONE_SIGNS = "\u0E47\u0E48\u0E49\u0E4A\u0E4B\u0E4C"

    /** Out of use, or only for Pali and old books. */
    private const val RARE_THAI = "ฃฅ\u0E3A\u0E4D\u0E4E๏๚๛"

    /** A few Chinese characters can follow the Thai spelling rules by chance. */
    private const val MIN_THAI_LETTERS = 16
    private const val MAX_MISPLACED_SHARE = 0.02
    private const val MIN_THAI_VOWEL_SHARE = 0.25

    /** Cyrillic letters are never in the bytes of the first consonants. */
    private const val MIN_FIRST_CONSONANT_SHARE = 0.2

    /** [bytes] in windows-874, or null when vowels and tone marks are not where Thai has them. */
    private fun decodeThai(bytes: ByteArray): String? {
        val text = String(CharArray(bytes.size) { thaiCharOf(bytes[it].toInt() and 0xFF) ?: return null })
        var letters = 0
        var firstConsonants = 0
        var vowels = 0
        var misplaced = 0
        for (index in text.indices) {
            val char = text[index]
            if (char !in THAI) continue
            letters++
            if (char in 'ก'..'ฟ') firstConsonants++
            val previous = text.getOrElse(index - 1) { ' ' }
            val next = text.getOrElse(index + 1) { ' ' }
            val isPlaced = when (char) {
                in THAI_VOWEL_SIGNS -> previous in THAI_CONSONANTS
                in THAI_TONE_SIGNS -> previous in THAI_CONSONANTS || previous in THAI_VOWEL_SIGNS
                'ะ', 'า', 'ำ' -> previous in THAI_CONSONANTS || previous in THAI_TONE_SIGNS || previous in "\u0E31า"
                // Two เ are often typed for one แ.
                in 'เ'..'ไ' -> next in THAI_CONSONANTS || next == 'เ'
                in RARE_THAI -> false
                in '๐'..'๙', '฿' -> previous !in THAI_LETTERS && next !in THAI_LETTERS
                else -> true
            }
            if (char in THAI_VOWELS_AND_TONES) vowels++
            // The second byte of a Chinese character is often an ASCII letter.
            if (!isPlaced || isAsciiLetter(previous) || isAsciiLetter(next)) misplaced++
        }
        return text.takeIf {
            letters >= MIN_THAI_LETTERS && share(misplaced, letters) <= MAX_MISPLACED_SHARE &&
                share(vowels, letters) >= MIN_THAI_VOWEL_SHARE &&
                share(firstConsonants, letters) >= MIN_FIRST_CONSONANT_SHARE
        }
    }

    private fun isAsciiLetter(char: Char): Boolean = char in 'a'..'z' || char in 'A'..'Z'

    // Not every Android version is certain to have a windows-874 charset.
    private fun thaiCharOf(byte: Int): Char? = when (byte) {
        in 0x00..0x7F -> byte.toChar()
        0x80 -> '€'
        0x85 -> '…'
        in 0x91..0x97 -> "‘’“”•–—"[byte - 0x91]
        0xA0 -> '\u00A0'
        in 0xA1..0xDA, in 0xDF..0xFB -> '\u0E01' + (byte - 0xA1)
        else -> null
    }

    // Two-byte encodings. Each keeps its everyday characters in a block of their own.

    private const val MIN_EVERYDAY_SHARE = 0.8

    /** Quotes and accents of Western text can pass for kanji, but never for kana. */
    private const val MIN_KANA_SHARE = 0.2

    /** Second bytes above ASCII make up more than half of Big5, but none of "Är" or "Âm" read as it. */
    private const val MIN_HIGH_TRAIL_SHARE = 0.2

    /** What [bytes] say in each East Asian encoding whose everyday characters make up most of them. */
    private fun eastAsianReadings(bytes: ByteArray): List<String> {
        var pairs = 0
        var highTrails = 0
        var simplified = 0
        var traditional = 0
        var korean = 0
        var eucKana = 0
        var eucJapanese = 0
        forEachPair(bytes, isLead = { it >= 0x80 }) { lead, trail ->
            pairs++
            val highTrail = trail >= 0xA1
            if (highTrail) highTrails++
            if (highTrail && (lead in 0xB0..0xD7 || lead in 0xA1..0xA9)) simplified++
            if (highTrail && (lead in 0xB0..0xC8 || lead in 0xA1..0xA3)) korean++
            if (highTrail && lead in 0xA4..0xA5) eucKana++
            if (highTrail && (lead in 0xB0..0xCF || lead in 0xA1..0xA5)) eucJapanese++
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

        return listOf(
            "EUC-KR" to share(korean, pairs),
            "GB18030" to share(simplified, pairs),
            "Big5" to share(traditional, pairs),
            "EUC-JP" to if (share(eucKana, pairs) >= MIN_KANA_SHARE) share(eucJapanese, pairs) else 0.0,
            "Shift_JIS" to if (share(kana, japanesePairs) >= MIN_KANA_SHARE) share(japanese, japanesePairs) else 0.0
        )
            .filter { (_, everydayShare) -> everydayShare >= MIN_EVERYDAY_SHARE }
            .mapNotNull { (charset, _) ->
                bytes.decodeOrNull(Charset.forName(charset))?.takeUnless { text ->
                    charset == "Big5" && share(highTrails, pairs) < MIN_HIGH_TRAIL_SHARE &&
                        share(text.count { it in FREQUENT_CHARACTERS }, pairs) < MIN_FAMILIAR_SHARE
                }
            }
            .distinct()
    }

    /**
     * The blocks of these encodings overlap, so the same bytes can be Korean, Chinese and Japanese
     * at once. The language they were written in then shows in how many of the characters are
     * among its most frequent ones; in the other readings hardly any are. Null when that does not
     * settle it either.
     */
    private fun mostFamiliar(readings: List<String>): String? {
        if (readings.size == 1) return readings.single()
        val byFamiliarity = readings.map { it to familiarity(it) }.sortedByDescending { it.second }
        val (best, share) = byFamiliarity.first()
        return best.takeIf { share >= MIN_FAMILIAR_SHARE && share >= byFamiliarity[1].second * 2 }
    }

    private const val MIN_FAMILIAR_SHARE = 0.15

    /** The share of Chinese characters and Hangul in [text] that are [FREQUENT_CHARACTERS]. */
    private fun familiarity(text: String): Double {
        val characters = text.filter { it in '\u4E00'..'\u9FFF' || it in '\uAC00'..'\uD7A3' }
        return if (characters.isEmpty()) 1.0 else share(characters.count { it in FREQUENT_CHARACTERS }, characters.length)
    }

    /** Most used in Korean, simplified Chinese, traditional Chinese and Japanese lyrics. */
    private val FREQUENT_CHARACTERS: Set<Char> = (
        "이다는가나을를의에고지하사그너내도로서한어해아니라기자리만은시게인마대오우여보있없말수날안것눈물랑처럼면던더모든길밤꿈속러요야네줄걸난널" +
            "的一是不了在人有我他这个们中来上大为和地到以说时要就出会可也你对生能而子那得着下自之年过后里用道行所然家成多么去" +
            "如都没起看天分还好小样心她前开但因只从想日无爱梦夜风歌飞雨泪星唱再永远谁情世界手眼听光路话给走回头笑忘记海花" +
            "這個們來為說時會對過後裡麼沒還樣開從無愛夢風飛淚遠誰聽話給頭記愿願" +
            "君僕今何見言思声空明日二間度笑顔涙忘出月色桜恋"
        ).toSet()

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
        var longestWord = 0
        var wellFormed = 0
        var letters = 0
        var vowels = 0
        for (word in WORD_REGEX.findAll(text)) {
            val cyrillic = word.value.count { it in '\u0400'..'\u04FF' }
            if (cyrillic == 0) continue
            words++
            longestWord = maxOf(longestWord, cyrillic)
            if (cyrillic == word.value.length && hasPlainCase(word.value)) wellFormed++
            letters += cyrillic
            vowels += word.value.count { it.lowercaseChar() in CYRILLIC_VOWELS }
        }
        // A lone "À" is a Cyrillic word too.
        return longestWord > 1 && share(wellFormed, words) >= MIN_WELL_FORMED_SHARE &&
            share(vowels, letters) >= MIN_VOWEL_SHARE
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

    // Turkish has a few words without any ASCII letter, such as "ışığı"; in other alphabets all are.
    private const val MAX_FOREIGN_WORD_SHARE = 0.5
    private const val MIN_EXPECTED_LETTER_SHARE = 0.9

    private fun decodeLatin(bytes: ByteArray): String? =
        LATIN_LETTERS
            .mapNotNull { (charset, letters) ->
                bytes.decodeOrNull(Charset.forName(charset))?.let { it to expectedLetterShare(it, letters) }
            }
            .filter { (_, expectedShare) -> expectedShare >= MIN_EXPECTED_LETTER_SHARE }
            .maxByOrNull { (_, expectedShare) -> expectedShare }
            ?.first

    /** The share of non-ASCII characters in [text] that [letters] explain, 0 for another alphabet. */
    private fun expectedLetterShare(text: String, letters: String): Double {
        if (isInAnotherAlphabet(text)) return 0.0
        var expected = 0
        var unexpected = 0
        for (index in text.indices) {
            val char = text[index]
            when {
                char.code < 0x80 -> Unit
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
        return if (accented == 0) 1.0 else share(expected, accented)
    }

    /** Words in Latin letters mix accented letters with plain ones; Greek or Hebrew ones cannot. */
    private fun isInAnotherAlphabet(text: String): Boolean {
        var accentedWords = 0
        var foreignWords = 0
        for (word in WORD_REGEX.findAll(text)) {
            if (word.value.all { it.code < 0x80 }) continue
            accentedWords++
            if (word.value.length > 1 && word.value.none { it.code < 0x80 }) foreignWords++
        }
        return share(foreignWords, accentedWords) > MAX_FOREIGN_WORD_SHARE
    }

    private const val APOSTROPHES = "’‘´–—…"
    private const val PUNCTUATION = "“”„«»‹›¡¿·•°©®™\u00A0"
    private val WORD_REGEX = Regex("""\p{L}+""")

    private fun isLetterAt(text: String, index: Int): Boolean = text.getOrNull(index)?.isLetter() == true

    /** All small, all capital, or only the first letter capital. */
    private fun hasPlainCase(word: String): Boolean =
        word.drop(1).none { it.isUpperCase() } || word.none { it.isLowerCase() }
}
