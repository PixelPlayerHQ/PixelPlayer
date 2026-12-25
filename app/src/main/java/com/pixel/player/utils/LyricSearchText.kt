package com.pixel.player.utils

import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private val APOSTROPHE = Regex("['’ʼ]")
private val NON_LYRIC_WORD_CHARACTERS = Regex("""[^\p{L}\p{M}\p{N}]+""")
private val LYRIC_TIMINGS = Regex(
    """\[\d+:\d{2}(?:[.:]\d{1,3})?]|<\d+:\d{2}(?:[.:]\d{1,3})?>|\[\d+,\d+]|<\d+,\d+,\d+>"""
)
private val LYRIC_VOICE_PREFIX = Regex("""^(?:v\d{1,4}\s*:|\[(?:bg|tr):)\s*""", RegexOption.IGNORE_CASE)

internal fun normalizeLyricSearchQuery(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFC)
        .replace(APOSTROPHE, "")
        .replace(NON_LYRIC_WORD_CHARACTERS, " ")
        .trim()

internal fun lyricsContainPhrase(songId: Long, raw: String, normalizedQuery: String): Boolean {
    if (normalizedQuery.isEmpty()) return false
    val clean = stripLeadingLyricsDocumentNoise(raw)
    val text = if (looksLikeTtmlDocument(clean)) {
        TtmlSearchTexts.getOrExtract(songId, clean)
    } else {
        searchTextOf(clean)
    }
    return text.contains(normalizedQuery, ignoreCase = true)
}

private fun searchTextOf(lrc: String): String =
    normalizeLyricSearchQuery(
        lrc.lineSequence()
            .map { it.trim() }
            .filterNot(LRC_HEADER_REGEX::matches)
            .joinToString(" ") { line ->
                line.replace(LYRIC_TIMINGS, "").trimStart().replaceFirst(LYRIC_VOICE_PREFIX, "")
            }
    )

/**
 * The searchable text of TTML lyrics, whose XML is slow to parse. A search goes through the whole
 * library in the same order every time, so a full cache keeps what it has: evicting the oldest
 * entry would throw out each song just before its next turn.
 */
private object TtmlSearchTexts {
    private const val MAX_CHARS = 2_000_000

    private class Entry(val contentHash: Int, val contentLength: Int, val text: String)

    private val entries = ConcurrentHashMap<Long, Entry>()
    private val storedChars = AtomicInteger()

    fun getOrExtract(songId: Long, ttml: String): String {
        val cached = entries[songId]
        if (cached != null && cached.contentHash == ttml.hashCode() && cached.contentLength == ttml.length) {
            return cached.text
        }
        val text = TtmlLyricsParser.parseToEnhancedLrc(ttml)?.let(::searchTextOf).orEmpty()
        val growth = text.length - (cached?.text?.length ?: 0)
        if (storedChars.addAndGet(growth) <= MAX_CHARS) {
            entries[songId] = Entry(ttml.hashCode(), ttml.length, text)
        } else {
            storedChars.addAndGet(-growth)
        }
        return text
    }
}
