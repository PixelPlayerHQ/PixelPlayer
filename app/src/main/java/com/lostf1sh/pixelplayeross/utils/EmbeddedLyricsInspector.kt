package com.lostf1sh.pixelplayeross.utils

import com.lostf1sh.pixelplayeross.data.model.Lyrics

/** Why a present embedded-lyrics tag could not be used. */
enum class EmbeddedLyricsIssueKind {
    /** A recognised but unsupported container or markup (JSON, non-TTML XML, ...). */
    UNSUPPORTED_FORMAT,

    /** A supported format (TTML, Kugou) that failed to parse. */
    PARSE_ERROR,

    /** The tag content is mostly undecodable bytes: a problem with the file, not the app. */
    CORRUPTED
}

/**
 * Decides, from a tag property map alone, whether a song carries usable embedded lyrics,
 * none at all, or lyrics that are present but cannot be used.
 *
 * [Result.Unusable] is returned only when a lyrics field is demonstrably there and demonstrably
 * broken. A missing tag, an empty tag, a tag holding only LRC header lines, or a tag that could
 * not be read are all [Result.Absent].
 */
internal object EmbeddedLyricsInspector {

    sealed interface Result {
        data class Usable(
            val lyrics: Lyrics,
            /** The tag text exactly as stored, suitable for persisting. */
            val rawText: String,
            val tagKey: String
        ) : Result

        /** No lyrics field, or one with nothing displayable in it. Not an error. */
        data object Absent : Result

        data class Unusable(
            val kind: EmbeddedLyricsIssueKind,
            val tagKey: String,
            /** Best-effort label of the payload shape: `TTML`, `XML`, `JSON`, `Kugou`, `binary`. */
            val formatLabel: String,
            val contentLength: Int,
            /** First characters of the tag with control characters made visible. */
            val snippet: String
        ) : Result
    }

    // The historical order first: it decides which field wins ties.
    private val CANONICAL_KEYS = listOf("LYRICS", "SYNCEDLYRICS", "TTML", "UNSYNCEDLYRICS")

    // ID3v2 USLT frames with a description surface as `LYRICS:<DESC>` (Picard, Mp3tag), Vorbis
    // comments carry `LYRICS-ENG`, `UNSYNCED LYRICS`, and so on.
    private val LYRICS_KEY_REGEX =
        Regex("^(?:(?:UN)?SYNCED[ _-]?)?LYRICS(?:[:\\-_ ].*)?$|^TTML(?:[:\\-_ ].*)?$")

    private val TIMESTAMP_REGEX = Regex("""\[\d{1,2}:\d{2}|<\d{1,2}:\d{2}""")
    private val KUGOU_LINE_REGEX = Regex("""^\[(\d+),\d+].*$""")
    // Android's ICU regex engine requires literal closing braces to be escaped.
    private val JSON_OBJECT_REGEX = Regex("""^\{\s*"[^"]*"\s*:[\s\S]*\}$""")
    private val JSON_ARRAY_REGEX = Regex("""^\[\s*\{\s*"[^"]*"\s*:[\s\S]*\}\s*\]$""")
    private val XML_PAYLOAD_REGEX =
        Regex("""^(?:<\?xml\b|<!doctype\b|<(?:html|lyrics?|transcript|subtitles?)\b)""", RegexOption.IGNORE_CASE)

    private const val SNIPPET_LENGTH = 200
    private const val GARBAGE_MIN_COUNT = 8
    private const val REPLACEMENT_CHARACTER = '\uFFFD'

    fun isLyricsKey(key: String): Boolean = LYRICS_KEY_REGEX.matches(key.trim().uppercase())

    /** Every (key, value) pair that could hold lyrics, best-ranked key first. */
    private fun candidates(propertyMap: Map<String, Array<String>>?): List<Pair<String, String>> {
        if (propertyMap.isNullOrEmpty()) return emptyList()
        return propertyMap.entries
            .filter { isLyricsKey(it.key) }
            .sortedWith(
                compareBy<Map.Entry<String, Array<String>>> {
                    CANONICAL_KEYS.indexOf(it.key.trim().uppercase()).let { index ->
                        if (index >= 0) index else CANONICAL_KEYS.size
                    }
                }.thenBy { it.key.trim().uppercase() }
            )
            .flatMap { (key, values) -> values.map { value -> key to value } }
    }

    /**
     * Cheap field pick for the library-scan hot path: no parsing, no romanization. Skips fields
     * that are recognisably not lyrics (JSON, XML, binary), then prefers one that looks
     * timestamped, otherwise the first non-blank one.
     */
    fun pickRawField(propertyMap: Map<String, Array<String>>?): String? {
        val readable = candidates(propertyMap)
            .map { it.second }
            .filter { value ->
                val text = stripLeadingLyricsDocumentNoise(value).trimEnd()
                text.isNotBlank() && unreadablePayload(text) == null
            }
        return readable.firstOrNull { looksSynced(it) } ?: readable.firstOrNull()
    }

    /** True for stored text that is recognisably not lyrics (JSON, non-TTML XML, binary). */
    fun isUnreadablePayload(raw: String): Boolean =
        unreadablePayload(stripLeadingLyricsDocumentNoise(raw).trimEnd()) != null

    fun inspect(propertyMap: Map<String, Array<String>>?): Result {
        var firstPlain: Result.Usable? = null
        var firstUnusable: Result.Unusable? = null

        for ((key, value) in candidates(propertyMap)) {
            when (val evaluated = evaluate(key, value)) {
                null -> Unit
                is Result.Usable -> {
                    if (!evaluated.lyrics.synced.isNullOrEmpty()) return evaluated
                    if (firstPlain == null) firstPlain = evaluated
                }
                is Result.Unusable -> if (firstUnusable == null) firstUnusable = evaluated
                Result.Absent -> Unit
            }
        }

        return firstPlain ?: firstUnusable ?: Result.Absent
    }

    /** [Result.Usable], [Result.Unusable], or null when the field holds nothing displayable. */
    private fun evaluate(key: String, raw: String): Result? {
        val text = stripLeadingLyricsDocumentNoise(raw).trimEnd()
        if (text.isBlank()) return null

        fun unusable(kind: EmbeddedLyricsIssueKind, label: String) = Result.Unusable(
            kind = kind,
            tagKey = key,
            formatLabel = label,
            contentLength = raw.length,
            snippet = snippetOf(text)
        )

        // The generic parser accepts any text as plain lyrics, so structured payloads must be
        // recognised up front or they would be displayed verbatim.
        unreadablePayload(text)?.let { (kind, label) -> return unusable(kind, label) }

        val parsed = LyricsUtils.parseLyrics(raw)
        if (hasVisibleText(parsed)) {
            return Result.Usable(lyrics = parsed.copy(areFromRemote = false), rawText = raw, tagKey = key)
        }

        // Nothing displayable came out. Only formats we claim to read count as parse errors;
        // header-only LRC, invisible characters and the like simply mean "no lyrics here".
        return when {
            looksLikeTtmlDocument(text) -> unusable(EmbeddedLyricsIssueKind.PARSE_ERROR, "TTML")
            isKugouShaped(text) -> unusable(EmbeddedLyricsIssueKind.PARSE_ERROR, "Kugou")
            else -> null
        }
    }

    /** The issue and format label of a payload that is recognisably not lyrics text, or null. */
    private fun unreadablePayload(text: String): Pair<EmbeddedLyricsIssueKind, String>? = when {
        looksLikeTtmlDocument(text) -> null
        isJsonPayload(text) -> EmbeddedLyricsIssueKind.UNSUPPORTED_FORMAT to "JSON"
        XML_PAYLOAD_REGEX.containsMatchIn(text) -> EmbeddedLyricsIssueKind.UNSUPPORTED_FORMAT to "XML"
        isMostlyGarbage(text) -> EmbeddedLyricsIssueKind.CORRUPTED to "binary"
        else -> null
    }

    private fun hasVisibleText(lyrics: Lyrics): Boolean =
        lyrics.synced.orEmpty().any { line ->
            line.line.isNotBlank() || line.words.orEmpty().any { it.word.isNotBlank() }
        } || lyrics.plain.orEmpty().any { it.isNotBlank() }

    private fun looksSynced(value: String): Boolean =
        TIMESTAMP_REGEX.containsMatchIn(value) || looksLikeTtmlDocument(stripLeadingLyricsDocumentNoise(value))

    private fun isJsonPayload(text: String): Boolean =
        JSON_OBJECT_REGEX.matches(text) || JSON_ARRAY_REGEX.matches(text)

    // Same threshold LyricsUtils uses to tell a Kugou line start (ms) from an LRC minute value.
    private fun isKugouShaped(text: String): Boolean =
        text.lineSequence().any { line ->
            val startMs = KUGOU_LINE_REGEX.matchEntire(line.trim())?.groupValues?.get(1)?.toLongOrNull()
            startMs != null && startMs > 999L
        }

    /**
     * True only when the text is dominated by undecodable bytes. The thresholds are deliberately
     * conservative: real lyrics in any script, even with a stray replacement character, stay
     * well below them.
     */
    private fun isMostlyGarbage(text: String): Boolean {
        var total = 0
        var bad = 0
        for (char in text) {
            if (char.isWhitespace()) continue
            total++
            if (char == REPLACEMENT_CHARACTER || char.isISOControl()) bad++
        }
        return bad >= GARBAGE_MIN_COUNT && bad * 4 >= total
    }

    private fun snippetOf(text: String): String = buildString {
        for (char in text.take(SNIPPET_LENGTH)) {
            when {
                char == '\n' || char == '\t' -> append(char)
                char == '\r' -> Unit
                char.isISOControl() || char == REPLACEMENT_CHARACTER ->
                    append("\\u").append(char.code.toString(16).padStart(4, '0'))
                else -> append(char)
            }
        }
    }
}
