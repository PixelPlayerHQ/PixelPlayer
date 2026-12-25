package com.pixel.player.utils

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

fun Color.toHexString(): String {
    return String.format(Locale.US, "#%08X", this.toArgb())
}

/**
 * Attempts to fix incorrectly encoded metadata strings that frequently appear when
 * tags are saved using Windows-1252/ISO-8859-1 but are later read as UTF-8. This results
 * in characters such as "Ã", "â" or replacement symbols appearing instead of expected
 * punctuation. The function re-encodes the text when those patterns are detected and
 * removes stray control characters while keeping the original text when no adjustment
 * is necessary.
 */
fun String?.normalizeMetadataText(): String? {
    if (this == null) return null
    val trimmed = this.trim()
    if (trimmed.isEmpty()) return trimmed

    // Pure non-NUL ASCII cannot contain Windows-1252 mojibake (>= 0xC0) and is already in
    // Unicode NFC form, so skip mojibake scanning, NUL replacement, and ICU JNI normalization.
    var isCleanAscii = true
    var hasNul = false
    for (i in 0 until trimmed.length) {
        val code = trimmed[i].code
        if (code == 0) {
            hasNul = true
            isCleanAscii = false
        } else if (code >= 0x80) {
            isCleanAscii = false
        }
    }
    if (isCleanAscii) return trimmed

    // Untrimmed: the no-break space at the end of a damaged "Voilà" is half of its last letter.
    val candidate = repairUtf8Mojibake(this) ?: trimmed
    val cleaned = if (hasNul || '\u0000' in candidate) candidate.replace("\u0000", "") else candidate

    return Normalizer.normalize(cleaned, Normalizer.Form.NFC)
}

// What Windows-1252 shows for the bytes 0x80-0x9F. The five it leaves undefined, and all of them
// in Latin-1, are the control characters with the same code.
private const val WINDOWS_1252_80_TO_9F =
    "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008DŽ\u008F\u0090‘’“”•–—˜™š›œ\u009DžŸ"

/** The byte [char] stands for in Windows-1252 or Latin-1 text, or -1 when it is in neither. */
private fun singleByteOf(char: Char): Int {
    if (char.code <= 0xFF) return char.code
    val index = WINDOWS_1252_80_TO_9F.indexOf(char)
    return if (index >= 0) 0x80 + index else -1
}

/**
 * Whether the start of a multi-byte UTF-8 sequence, shown as a character between Â (0xC2) and
 * ô (0xF4), is followed by another non-ASCII character: "Ã©" = é, "Ä±" = ı, "Î±" = α, "â€™" = ’.
 */
private fun hasMojibakeSequence(text: String): Boolean {
    for (i in 1 until text.length) {
        if (text[i].code >= 0x80 && text[i - 1] in '\u00C2'..'\u00F4') return true
    }
    return false
}

/**
 * Returns the repaired text only when [text] is genuinely UTF-8 that was decoded as
 * Windows-1252 or Latin-1, or null to keep it as-is.
 *
 * The lead characters are ordinary letters too ("Château", "CORAÇÃO"), so the round trip has to
 * succeed *strictly*: every character must stand for one byte and the resulting bytes must be
 * valid UTF-8, which real text with accents virtually never satisfies ("â" followed by "t" is
 * not a UTF-8 continuation byte). [looksMisread] catches what is left.
 */
internal fun repairUtf8Mojibake(text: String): String? {
    if (!hasMojibakeSequence(text)) return null
    val bytes = ByteArray(text.length)
    for (i in text.indices) {
        val byte = singleByteOf(text[i])
        if (byte < 0) return null
        bytes[i] = byte.toByte()
    }
    val decoded = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
            .trim()
    } catch (_: CharacterCodingException) {
        return null
    }
    return decoded.takeIf { it.isNotEmpty() && it != text && !looksMisread(it) }
}

/**
 * Whether [decoded] came from correct text in which punctuation follows an accented letter. Such a
 * pair can be valid UTF-8 as well: "JOSÉ’S" would become "JOSɒS", and "Gruß…" would end in an N'Ko
 * digit. The result is a character of another script inside a Latin word, or a lowercase letter
 * inside a capitalized word.
 */
private fun looksMisread(decoded: String): Boolean {
    for (i in 1 until decoded.length) {
        val char = decoded[i]
        val previous = decoded[i - 1]
        val afterLatinLetter = previous in 'a'..'z' || previous in 'A'..'Z'
        // U+0240-U+07FF is everything two bytes can encode beyond the letters of Latin alphabets,
        // apart from the Azerbaijani ə.
        if (afterLatinLetter && char in '\u0240'..'\u07FF' && char != 'ə') return true
        if (char in '\u0100'..'\u0259' && char.isLowerCase() &&
            previous in 'A'..'Z' && i >= 2 && decoded[i - 2] in 'A'..'Z'
        ) {
            return true
        }
    }
    return false
}

fun String?.normalizeMetadataTextOrEmpty(): String {
    return normalizeMetadataText() ?: ""
}

/**
 * Written before a delimiter that belongs to a name: `Hall\, Oates`. Taggers that escape the
 * backslash itself write it twice, which means the same.
 */
private const val ESCAPE_CHARACTER = "\\"

/** The escapes in a whole credit, whichever delimiters are set. */
private val EscapeBeforePunctuation = Regex("""\\{1,2}(?=[^\p{L}\p{N}\s\\])""")

/**
 * Placeholder used internally during parsing to preserve escaped delimiters.
 */
private const val ESCAPE_PLACEHOLDER = "\u0000ESCAPED\u0000"

/**
 * Default word-based delimiters for splitting multi-artist strings.
 * These are matched case-insensitively with word boundaries.
 */
val DEFAULT_WORD_DELIMITERS = listOf("featuring", "feat.", "feat", "ft.", "ft", "vs.", "vs", "versus", "x")

// Punctuation alone cannot distinguish a collaboration from a band's name. Protect
// common ambiguous credits before applying the user's separators, including in titles.
private val intactArtistPattern = Regex(
    "(?<![\\p{L}\\p{N}])(?:" + listOf(
        "AC/DC", "Earth, Wind & Fire", "Earth Wind & Fire", "Tyler, The Creator",
        "Simon & Garfunkel", "Florence + The Machine", "Florence and the Machine",
        "Of Mice & Men", "Belle & Sebastian", "Years & Years", "Crosby, Stills & Nash",
        "Crosby, Stills, Nash & Young", "Daryl Hall & John Oates"
    ).sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}\\p{N}])",
    RegexOption.IGNORE_CASE
)

/** Slashes, ampersands and plus signs are part of names such as AC/DC, R&B and +44 unless spaced. */
private val SPACED_ONLY_DELIMITERS = setOf("/", "&", "+")

/**
 * Splits an artist string by the given character delimiters and word delimiters,
 * respecting escaped delimiters and well-known band names that contain separators.
 * Blank delimiters are ignored and repeated names are merged case-insensitively.
 *
 * @param delimiters List of character delimiter strings to split by (e.g., [";", ",", "&"]).
 *        A slash, ampersand or plus sign only splits when surrounded by whitespace.
 * @param wordDelimiters List of word-based delimiters to split by (e.g., ["feat.", "ft.", "vs."])
 *        These are matched case-insensitively with surrounding whitespace.
 *        The single-letter "x" is handled specially — only matched when surrounded by spaces.
 * @return List of individual artist names, trimmed and with escaped delimiters restored.
 *         Returns a single-element list with the original string if no splitting occurs.
 *
 * Examples:
 * - "Artist1 / Artist2".splitArtistsByDelimiters(listOf("/")) -> ["Artist1", "Artist2"]
 * - "Hall\, Oates".splitArtistsByDelimiters(listOf(",")) -> ["Hall, Oates"] (escaped)
 * - "Drake feat. Rihanna".splitArtistsByDelimiters(listOf(), listOf("feat.")) -> ["Drake", "Rihanna"]
 * - "Marshmello x Bastille".splitArtistsByDelimiters(listOf(), listOf("x")) -> ["Marshmello", "Bastille"]
 */
fun String.splitArtistsByDelimiters(
    delimiters: List<String>,
    wordDelimiters: List<String> = DEFAULT_WORD_DELIMITERS
): List<String> {
    if ((delimiters.isEmpty() && wordDelimiters.isEmpty()) || this.isBlank()) {
        return listOf(this.trim()).filter { it.isNotEmpty() }
    }

    val sortedDelimiters = delimiters.filter { it.isNotBlank() }.sortedByDescending { it.length }

    var working = this

    val escapedMappings = mutableMapOf<String, String>()
    working = intactArtistPattern.replace(working) { match ->
        val placeholder = "${ESCAPE_PLACEHOLDER}name${escapedMappings.size}${ESCAPE_PLACEHOLDER}"
        escapedMappings[placeholder] = match.value
        placeholder
    }
    // A backslash that is a delimiter itself can only be escaped by the double form.
    val takesSingleBackslash = ESCAPE_CHARACTER !in sortedDelimiters
    sortedDelimiters.forEachIndexed { index, delimiter ->
        val placeholder = "${ESCAPE_PLACEHOLDER}${index}${ESCAPE_PLACEHOLDER}"
        escapedMappings[placeholder] = delimiter
        working = working.replace(ESCAPE_CHARACTER + ESCAPE_CHARACTER + delimiter, placeholder)
        if (takesSingleBackslash) working = working.replace(ESCAPE_CHARACTER + delimiter, placeholder)
    }

    val patternParts = mutableListOf<String>()

    val sortedWordDelimiters = wordDelimiters.filter { it.isNotBlank() }.sortedByDescending { it.length }
    for (wd in sortedWordDelimiters) {
        val escaped = Regex.escape(wd)
        if (wd.length == 1) {
            patternParts.add("\\s+$escaped\\s+")
        } else {
            patternParts.add("\\s+$escaped\\s+|\\s+$escaped$|^$escaped\\s+")
        }
    }

    if (sortedDelimiters.isNotEmpty()) {
        val charPattern = sortedDelimiters.joinToString("|") {
            if (it in SPACED_ONLY_DELIMITERS) "(?<=\\s)${Regex.escape(it)}(?=\\s)" else Regex.escape(it)
        }
        patternParts.add(charPattern)
    }

    if (patternParts.isEmpty()) {
        return listOf(this.trim()).filter { it.isNotEmpty() }
    }

    val regex = cachedArtistSplitRegex(sortedDelimiters, sortedWordDelimiters, patternParts)

    val parts = working.split(regex)

    return parts
        .map { part ->
            var restored = part
            escapedMappings.forEach { (placeholder, delimiter) ->
                restored = restored.replace(placeholder, delimiter)
            }
            restored.trim()
        }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .ifEmpty { if (this.trim().isNotEmpty()) listOf(this.trim()) else emptyList() }
}

/**
 * Song subtitle text: the original [rawCredit] with its own punctuation and escapes removed,
 * followed by any of [artistNames] it does not already mention (such as guests found only in
 * the title). A missing or unknown credit gives way to the parsed names.
 */
fun formatArtistCredit(rawCredit: String, artistNames: List<String>): String {
    val names = artistNames.filter { it.isNotBlank() }.distinctBy { it.lowercase(Locale.ROOT) }
    val raw = rawCredit.trim().replace(EscapeBeforePunctuation, "")
    if (names.isEmpty()) return raw
    if (raw.isBlank() || raw.equals("Unknown Artist", ignoreCase = true) || raw == "<unknown>") {
        return names.joinToString(", ")
    }
    val missing = names.filterNot { raw.containsArtistCredit(it) }
    return if (missing.isEmpty()) raw else (listOf(raw) + missing).joinToString(", ")
}

/** Whole-word, case-insensitive match, so a credit for "Anna" does not hide a guest "Ann". */
private fun String.containsArtistCredit(name: String): Boolean {
    var start = indexOf(name, ignoreCase = true)
    while (start >= 0) {
        val end = start + name.length
        if ((start == 0 || !this[start - 1].isLetterOrDigit()) &&
            (end == length || !this[end].isLetterOrDigit())
        ) return true
        start = indexOf(name, startIndex = start + 1, ignoreCase = true)
    }
    return false
}

/**
 * Extracts featured artists from a song title and returns the cleaned title + extracted artists.
 *
 * Detects patterns like:
 * - "Song (feat. Artist)" / "Song [feat. Artist]"
 * - "Song (ft. Artist1 & Artist2)" / "Song [with Artist]"
 *
 * @param delimiters Character delimiters to further split extracted artist strings
 * @param wordDelimiters Word delimiters to further split extracted artist strings
 * @return Pair of (cleaned title, list of extracted artist names). Empty list if no artists found.
 */
fun String.extractArtistsFromTitle(
    delimiters: List<String> = emptyList(),
    wordDelimiters: List<String> = DEFAULT_WORD_DELIMITERS
): Pair<String, List<String>> {
    if (this.isBlank()) return this to emptyList()

    val extractedArtists = mutableListOf<String>()
    var cleanedTitle = this

    BRACKET_FEATURE_PATTERN.findAll(this).forEach { match ->
        val artistString = match.groupValues[1]
        val artists = artistString.splitArtistsByDelimiters(delimiters, wordDelimiters)
        extractedArtists.addAll(artists)
        cleanedTitle = cleanedTitle.replace(match.value, "")
    }

    // Unbracketed trailing feature credits are also common in embedded tags.
    TRAILING_FEATURE_PATTERN.find(cleanedTitle)?.let { trailingFeature ->
        extractedArtists.addAll(trailingFeature.groupValues[1].splitArtistsByDelimiters(delimiters, wordDelimiters))
        cleanedTitle = cleanedTitle.removeRange(trailingFeature.range)
    }

    return cleanedTitle.trim() to extractedArtists.distinctBy { it.lowercase(Locale.ROOT) }
}

private const val MAX_CACHED_SPLIT_REGEXES = 32
private val artistSplitRegexCache = ConcurrentHashMap<Pair<List<String>, List<String>>, Regex>()

private fun cachedArtistSplitRegex(
    sortedDelimiters: List<String>,
    sortedWordDelimiters: List<String>,
    patternParts: List<String>
): Regex {
    val key = sortedDelimiters to sortedWordDelimiters
    artistSplitRegexCache[key]?.let { return it }
    val compiled = Regex(patternParts.joinToString("|"), RegexOption.IGNORE_CASE)
    if (artistSplitRegexCache.size >= MAX_CACHED_SPLIT_REGEXES) {
        artistSplitRegexCache.clear()
    }
    artistSplitRegexCache.putIfAbsent(key, compiled)?.let { return it }
    return compiled
}

private val BRACKET_FEATURE_PATTERN = Regex(
    """[\(\[]\\?\s*(?:featuring|feat\.|feat|ft\.|ft|with)\s+(.+?)\s*[\)\]]""",
    RegexOption.IGNORE_CASE
)

private val TRAILING_FEATURE_PATTERN = Regex(
    """\s+(?:featuring|feat\.?|ft\.?)\s+([^()\[\]]+)$""",
    RegexOption.IGNORE_CASE
)
