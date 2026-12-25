package com.pixel.player.utils

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pixel.player.data.model.BackgroundVocals
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.model.SyncedWord
import com.pixel.player.presentation.utils.rememberLoopingPhase
import kotlinx.coroutines.flow.Flow

import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** What Save Lyrics writes into the `.lrc` file. */
enum class LyricsFileFormat {
    /** A time for every word. Players without enhanced LRC support show the word tags as text. */
    WORD_SYNCED,

    /** A time for every line. */
    LINE_SYNCED,

    /** The sung text alone. */
    PLAIN
}

/**
 * LRC header lines, which are never sung: `[ar:…]`, `[offset:…]`, and the ones Kugou and QQ Music
 * write. Any other `[word: …]` line, such as `[Chorus: Rihanna]`, is part of the lyrics.
 */
internal val LRC_HEADER_REGEX = Regex(
    "^\\[\\s*(?:ti|ar|al|au|lr|by|offset|length|re|ve|la|tool|id|hash|sign|qq|total|language|kana|encoding|#)\\s*:.*]$",
    RegexOption.IGNORE_CASE
)

object LyricsUtils {

    private const val TIME = "\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?"
    private const val TIME_GROUPS = "(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?"

    // A time tag in front of a row, down to [1:02] and [00:12.5]. A short one can also be part of
    // the text ("[3:16]"), so it only counts in lyrics with more than one row like it.
    private val LRC_ANY_TIME_TAG_REGEX = Regex("\\[$TIME_GROUPS]")
    private val LRC_FULL_TIME_TAG_REGEX = Regex("\\[(\\d{2,3}):(\\d{2})[.:](\\d{2,3})]")

    // A time tag inside the text. Without a fraction it is a reference: "John [3:16]".
    private val LRC_INLINE_TIME_TAG_REGEX = Regex("\\[\\d{1,3}:\\d{2}[.:]\\d{1,3}]")

    /** The most text repeated rows may add, so that a small file cannot unfold into gigabytes. */
    private const val MAX_REPEATED_CHARS = 1_000_000L

    /** How far apart lines are kept that an `[offset:]` moves before the start of the song. */
    private const val CLAMPED_LINE_STEP_MS = 10

    private val LRC_WORD_REGEX = Pattern.compile("<$TIME_GROUPS>([^<]*)")
    private val LRC_WORD_TAG_REGEX = Regex("<$TIME>")
    private val LRC_WORD_SPLIT_REGEX = Regex("(?=<$TIME>)")
    private val LRC_OFFSET_REGEX = Regex("^\\[\\s*offset\\s*:\\s*([+-]?\\d{1,7})\\s*(?:ms\\s*)?]$", RegexOption.IGNORE_CASE)
    private val TRANSLATION_CREDIT_REGEX = Regex("^\\s*by\\s*[:：].+", RegexOption.IGNORE_CASE)

    // Enhanced-LRC backing vocals for the line above: [bg: <00:12.00>(oh <00:12.40>yeah)]
    private val LRC_BACKGROUND_LINE_REGEX = Regex("^\\[bg:(.*)]$", RegexOption.IGNORE_CASE)

    // Translation of the line above, read only for a line with no main text: [tr: (Uh uh)]
    private val LRC_TRANSLATION_LINE_REGEX = Regex("^\\[tr:(.*)]$", RegexOption.IGNORE_CASE)

    // Enhanced-LRC singer prefix, before or right after the first word tag: "v1: Hi", "<00:01.00>v2:Hi".
    private val LRC_VOICE_PREFIX_REGEX = Regex(
        "^(<$TIME>)?\\s*v(\\d{1,4})\\s*:\\s*",
        RegexOption.IGNORE_CASE
    )

    private val KUGOU_LINE_REGEX = Pattern.compile("^\\[(\\d+),(\\d+)](.*)$")
    private val KUGOU_WORD_PATTERN = Pattern.compile("<(\\d+),(\\d+),(\\d+)>([^<]*)")

    /**
     * Parses lyrics in LRC, enhanced LRC, Kugou, TTML or plain-text format.
     * @param lyricsText The raw lyrics text to process.
     * @return Synced lyrics whose plain lines mirror the synced ones (text, then translation), or
     * plain lyrics with one empty line between stanzas. Neither holds a romanization: the lyrics
     * screen adds it with [MultiLangRomanizer.romanizeLines] while the user wants to see it.
     */
    fun parseLyrics(lyricsText: String?): Lyrics {
        if (lyricsText.isNullOrEmpty()) {
            return Lyrics(plain = emptyList(), synced = emptyList())
        }

        // Files written on macOS and iOS often store Vietnamese and other accented text
        // decomposed, with each tone mark as its own code point that a timed token can cut off.
        val normalizedInput = stripLeadingLyricsDocumentNoise(lyricsText).toNfc()
        if (looksLikeTtmlDocument(normalizedInput)) {
            val converted = TtmlLyricsParser.parseToEnhancedLrc(normalizedInput)
                ?: return Lyrics(plain = emptyList(), synced = emptyList())
            return parseLyrics(converted)
        }

        val rawLines = normalizedInput.lines().map { stripInvisibleCharacters(it).trim() }
        val leadingTag = if (hasSeveralTimedRows(rawLines)) LRC_ANY_TIME_TAG_REGEX else LRC_FULL_TIME_TAG_REGEX
        val lines = rawLines.map { withoutLeadingJunk(it, leadingTag) }
        val offsetMs = lines
            .firstNotNullOfOrNull { LRC_OFFSET_REGEX.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
            ?: 0

        if (lines.any(::isKugouLine)) {
            return parseKugouLyrics(lines, offsetMs)
        }

        val timedRows = mutableListOf<TimedRow>()
        val plainLines = mutableListOf<String>()
        // True while the only timed row is the empty one made for backing vocals before any line.
        var holdsOpeningBackground = false

        for (line in lines) {
            val lastRow = timedRows.lastOrNull()
            if (line.isEmpty()) {
                if (plainLines.isNotEmpty() && plainLines.last().isNotEmpty()) plainLines.add("")
                continue
            }

            val backgroundMatch = LRC_BACKGROUND_LINE_REGEX.matchEntire(line)
            if (backgroundMatch != null) {
                val background = parseBackgroundVocals(
                    rawBody = backgroundMatch.groupValues[1],
                    anchorTimeMs = lastRow?.line?.time ?: 0
                ) ?: continue
                if (lastRow != null) {
                    lastRow.update(line) { it.copy(background = it.background.mergedWith(background)) }
                } else if (!background.words.isNullOrEmpty()) {
                    // Backing vocals before the first sung line get an empty main line of their
                    // own, like a TTML paragraph sung only in the background, so they still hide
                    // with the background vocals setting.
                    holdsOpeningBackground = true
                    val time = background.words.first().time
                    timedRows.add(
                        TimedRow(
                            line = SyncedLine(time = time, line = "", background = background),
                            times = listOf(time),
                            sourceChars = line.length
                        )
                    )
                }
                continue
            }
            // Only read under a line with no main text, the one place translationLrcLine writes it;
            // anywhere else it is skipped like a header tag, since a line with text writes its
            // translation at its own time and would not read a `[tr: …]` translation back the same way.
            val translationMatch = LRC_TRANSLATION_LINE_REGEX.matchEntire(line)
            if (translationMatch != null) {
                val translation = translationMatch.groupValues[1].trim()
                if (lastRow != null && lastRow.line.line.isBlank() && translation.isNotEmpty()) {
                    lastRow.update(line) {
                        it.copy(translation = it.translation?.let { rows -> "$rows\n$translation" } ?: translation)
                    }
                }
                continue
            }
            if (LRC_HEADER_REGEX.matches(line)) continue

            val timedRow = parseTimedRow(line, leadingTag)
            if (timedRow != null) {
                // Backing vocals written just before a line at that line's own time are sung with
                // it, unless a `[tr: …]` line already gave them a translation of their own.
                val opening = timedRows.firstOrNull()?.takeIf {
                    holdsOpeningBackground &&
                        it.line.line.isBlank() &&
                        it.line.translation == null &&
                        it.line.time == timedRow.line.time
                }
                holdsOpeningBackground = false
                if (opening != null) {
                    timedRows.clear()
                    timedRow.line = timedRow.line.copy(background = opening.line.background)
                    timedRow.sourceChars += opening.sourceChars
                }
                timedRows.add(timedRow)
            } else {
                val text = withoutLoneQuote(LRC_INLINE_TIME_TAG_REGEX.replace(line, "").trimStart())
                if (text.isBlank()) continue
                if (lastRow != null) {
                    lastRow.update(line) { it.withUntimedRow(text) }
                } else {
                    plainLines.add(text)
                }
            }
        }

        return if (timedRows.isNotEmpty()) {
            syncedLyrics(unfoldRepeats(timedRows), offsetMs)
        } else {
            Lyrics(plain = plainLines.dropLastWhile { it.isEmpty() })
        }
    }

    /**
     * A row and what is written below it for the same line, sung at each of [times]. [line] is
     * timed for the first of them.
     */
    private class TimedRow(var line: SyncedLine, val times: List<Int>, var sourceChars: Int) {
        inline fun update(sourceRow: String, change: (SyncedLine) -> SyncedLine) {
            line = change(line)
            sourceChars += sourceRow.length
        }
    }

    /**
     * One line for every time a row is sung. A row whose repeats would go past [MAX_REPEATED_CHARS]
     * is only kept at its first time.
     */
    private fun unfoldRepeats(rows: List<TimedRow>): List<SyncedLine> {
        var charsLeft = MAX_REPEATED_CHARS
        return buildList {
            for (row in rows) {
                add(row.line)
                val addedChars = (row.times.size - 1L) * row.sourceChars
                if (addedChars > charsLeft) continue
                charsLeft -= addedChars
                for (index in 1..row.times.lastIndex) add(row.line.delayedBy(row.times[index] - row.line.time))
            }
        }
    }

    /** [lines] in singing order, translations paired, shifted by the document's `[offset:]`. */
    private fun syncedLyrics(lines: List<SyncedLine>, offsetMs: Int): Lyrics {
        val synced = shiftedSooner(pairTranslationLines(lines.sortedBy { it.time }), offsetMs)
        return Lyrics(synced = synced, plain = synced.map(::plainTextOf))
    }

    /**
     * Shows [lines] sooner by [offsetMs], or later when it is negative. Lines that would start
     * before the song keep a small distance: sung at one time, they would be read back from a
     * saved file as a line and its translation.
     */
    private fun shiftedSooner(lines: List<SyncedLine>, offsetMs: Int): List<SyncedLine> {
        if (offsetMs == 0) return lines
        var previousTime = -1
        var previousStart = 0
        var earliest = 0
        return lines.map { line ->
            val shifted = line.time - offsetMs
            val start = if (line.time == previousTime) previousStart else maxOf(shifted, earliest)
            previousTime = line.time
            previousStart = start
            earliest = if (start > shifted) start + CLAMPED_LINE_STEP_MS else 0
            line.delayedBy(-offsetMs, earliestMs = if (start > shifted) start else 0)
        }
    }

    private fun plainTextOf(line: SyncedLine): String {
        // A line sung only in the background reads as its backing vocals.
        val sung = line.line.ifBlank { line.background?.text.orEmpty() }
        return if (line.translation.isNullOrEmpty()) sung else sung + "\n" + line.translation
    }

    /** Whether at least two rows start with a time tag of any form. */
    private fun hasSeveralTimedRows(lines: List<String>): Boolean {
        var timed = 0
        return lines.any { line ->
            val start = line.indexOf('[')
            if (start >= 0 && isJunk(line, start) && LRC_ANY_TIME_TAG_REGEX.matchesAt(line, start)) timed++
            timed >= 2
        }
    }

    /**
     * [line] without quotes, a misread BOM or other characters some tools leave in front of a tag.
     * Letters are never junk, and neither is anything in front of a bracket that is no LRC tag:
     * `Oh oh oh [x2]` stays whole.
     */
    private fun withoutLeadingJunk(line: String, leadingTag: Regex): String {
        val start = line.indexOf('[')
        if (start <= 0 || !isJunk(line, start)) return line
        val tagged = line.substring(start)
        val isLrcTag = leadingTag.matchesAt(tagged, 0) ||
            LRC_BACKGROUND_LINE_REGEX.matches(tagged) ||
            LRC_TRANSLATION_LINE_REGEX.matches(tagged) ||
            LRC_HEADER_REGEX.matches(tagged)
        return if (isLrcTag) tagged else line
    }

    private fun isJunk(line: String, end: Int): Boolean =
        (0 until end).none { line[it].isLetter() } || line.startsWith(MISREAD_UTF8_BOM) && end == MISREAD_UTF8_BOM.length

    /**
     * Reads a row that starts with time tags: `[00:10.00][00:40.00]Chorus` is sung twice. Tags
     * inside the text are dropped; a row that has them times its words that way, so there the
     * second leading tag is the first word's and not a repeat. Null when the row has no time of
     * its own.
     */
    private fun parseTimedRow(row: String, leadingTag: Regex): TimedRow? {
        val times = ArrayList<Int>(1)
        var bodyStart = 0
        while (true) {
            var next = bodyStart
            while (next < row.length && row[next].isWhitespace()) next++
            val tag = leadingTag.matchAt(row, next) ?: break
            times.add(tag.timeMs())
            bodyStart = tag.range.last + 1
        }
        if (times.isEmpty()) return null

        val body = withoutLoneQuote(row.substring(bodyStart).trim())
        val untaggedBody = LRC_INLINE_TIME_TAG_REGEX.replace(body, "").trimStart()
        val (voice, text) = splitVoicePrefix(untaggedBody)
        val line = if (text.contains(LRC_WORD_TAG_REGEX)) {
            SyncedLine(
                time = times.first(),
                line = LRC_WORD_TAG_REGEX.replace(text, ""),
                words = parseTimedWords(text, times.first()).takeIf { it.isNotEmpty() },
                voice = voice
            )
        } else {
            SyncedLine(time = times.first(), line = text, voice = voice)
        }
        return TimedRow(
            line = line,
            times = if (untaggedBody.length == body.length) times.distinct() else times.take(1),
            sourceChars = body.length
        )
    }

    /**
     * This line with an untimed [row] that follows it. The row stays on a row of its own, except
     * when its words are timed like the line's: then it carries on the same line.
     */
    private fun SyncedLine.withUntimedRow(row: String): SyncedLine {
        val text = LRC_WORD_TAG_REGEX.replace(row, "")
        if (words != null && text.length != row.length) {
            return copy(line = line.trimEnd() + " " + text.trim(), words = words + parseTimedWords(row, time))
        }
        return copy(line = if (line.isEmpty()) text else line + "\n" + text)
    }

    private fun MatchResult.timeMs(): Int = timeMs(groupValues[1], groupValues[2], groupValues[3])

    /** `.5`, `.50` and `.500` are all half a second. */
    private fun timeMs(minutes: String, seconds: String, fraction: String): Int =
        (minutes.toInt() * 60 + seconds.toInt()) * 1_000 + fraction.padEnd(3, '0').toInt()

    /** Moves the line and all its words, but none of them to before [earliestMs]. */
    private fun SyncedLine.delayedBy(delayMs: Int, earliestMs: Int = 0): SyncedLine = copy(
        time = (time + delayMs).coerceAtLeast(earliestMs),
        words = words?.map { it.delayedBy(delayMs, earliestMs) },
        background = background?.copy(words = background.words?.map { it.delayedBy(delayMs, earliestMs) })
    )

    private fun SyncedWord.delayedBy(delayMs: Int, earliestMs: Int): SyncedWord {
        val start = (time + delayMs).coerceAtLeast(earliestMs)
        return copy(time = start, endTime = endTime?.plus(delayMs)?.takeIf { it > start })
    }

    /** Splits a leading `vN:` singer prefix off a line body, keeping a word tag that came before it. */
    private fun splitVoicePrefix(text: String): Pair<Int?, String> {
        val match = LRC_VOICE_PREFIX_REGEX.find(text) ?: return null to text
        val voice = match.groupValues[2].toIntOrNull() ?: return null to text
        return voice to match.groupValues[1] + text.substring(match.range.last + 1)
    }

    /**
     * Splits an enhanced-LRC line body into timed syllables. A syllable starts a new visual word
     * only when whitespace separates it from the one before, so `<00:45.73>whis<00:46.29>per`
     * stays one word. A tag with no text after it marks when the previous syllable ends.
     */
    private fun parseTimedWords(text: String, lineTimestampMs: Int): List<SyncedWord> {
        val words = mutableListOf<SyncedWord>()
        var pendingWordBoundary = false

        for (part in text.split(LRC_WORD_SPLIT_REGEX)) {
            if (part.isEmpty()) continue
            val wordMatcher = LRC_WORD_REGEX.matcher(part)
            if (wordMatcher.find()) {
                val wordTimestamp = timeMs(
                    minutes = wordMatcher.group(1).orEmpty(),
                    seconds = wordMatcher.group(2).orEmpty(),
                    fraction = wordMatcher.group(3).orEmpty()
                )
                val timedWordTextRaw = wordMatcher.group(4).orEmpty()
                    .substringBefore("\\n")
                    .substringBefore("\\r")
                val startsNewWord = words.isEmpty() ||
                    pendingWordBoundary ||
                    timedWordTextRaw.firstOrNull()?.isWhitespace() == true
                val timedWordText = timedWordTextRaw.trim()
                val endsWithWhitespace = timedWordTextRaw.lastOrNull()?.isWhitespace() == true
                // A bare closing tag ("bones<00:12.80>") neither starts nor cancels a word break.
                pendingWordBoundary = if (timedWordText.isEmpty()) {
                    pendingWordBoundary || endsWithWhitespace
                } else {
                    endsWithWhitespace
                }
                if (timedWordText.isEmpty()) {
                    words.endLastSyllableAt(wordTimestamp)
                } else {
                    words.addSyllable(
                        SyncedWord(
                            time = wordTimestamp,
                            word = timedWordText,
                            startsNewWord = startsNewWord
                        )
                    )
                }
            } else {
                if (words.isEmpty()) {
                    val visibleLeading = part.trim()
                    pendingWordBoundary = part.last().isWhitespace()
                    if (visibleLeading.isNotEmpty()) {
                        words.add(SyncedWord(time = lineTimestampMs, word = visibleLeading))
                    }
                } else if (part.any { it.isWhitespace() }) {
                    pendingWordBoundary = true
                }
            }
        }
        return words
    }

    private fun MutableList<SyncedWord>.endLastSyllableAt(timeMs: Int) {
        val last = lastOrNull() ?: return
        if (last.endTime == null && timeMs > last.time) {
            this[lastIndex] = last.copy(endTime = timeMs)
        }
    }

    /**
     * Adds [syllable], or folds it into the previous one when it starts with a combining mark or a
     * joiner: a tone mark cut off from its letter cannot be drawn on its own (it shows as a dotted
     * circle), and a joiner has nothing left to join.
     */
    private fun MutableList<SyncedWord>.addSyllable(syllable: SyncedWord) {
        val previous = lastOrNull()
        if (previous == null || !syllable.word.startsWithCombiningMark()) {
            add(syllable)
            return
        }
        this[lastIndex] = previous.copy(
            word = (previous.word + syllable.word).toNfc(),
            endTime = listOfNotNull(previous.endTime, syllable.endTime).maxOrNull()
        )
    }

    private fun String.startsWithCombiningMark(): Boolean {
        if (isEmpty()) return false
        if (this[0] == ZERO_WIDTH_JOINER) return true
        return when (Character.getType(codePointAt(0)).toByte()) {
            Character.NON_SPACING_MARK,
            Character.ENCLOSING_MARK,
            Character.COMBINING_SPACING_MARK -> true
            else -> false
        }
    }

    private fun parseBackgroundVocals(rawBody: String, anchorTimeMs: Int): BackgroundVocals? {
        val body = rawBody.trim()
        val text = LRC_WORD_TAG_REGEX.replace(body, "").trim()
        if (text.isEmpty()) return null
        val words = if (body.contains(LRC_WORD_TAG_REGEX)) parseTimedWords(body, anchorTimeMs) else emptyList()
        return BackgroundVocals(text = text, words = words.takeIf { it.isNotEmpty() })
    }

    /** Joins consecutive `[bg:]` lines for the same main line into one backing part. */
    private fun BackgroundVocals?.mergedWith(next: BackgroundVocals): BackgroundVocals {
        if (this == null) return next
        val mergedWords = if (words != null && next.words != null) {
            words + next.words.mapIndexed { index, word ->
                if (index == 0) word.copy(startsNewWord = true) else word
            }
        } else {
            // Timed and untimed parts cannot share one word list; show the joined text instead.
            null
        }
        return BackgroundVocals(text = "$text ${next.text}", words = mergedWords)
    }

    /**
     * Whether [line] is in Kugou format, `[lineStartMs,lineDurationMs]…`. Its word tags give it
     * away; without any, the start must be too large for a pair of numbers in brackets.
     */
    internal fun isKugouLine(line: String): Boolean {
        val m = KUGOU_LINE_REGEX.matcher(line)
        return m.matches() &&
            ((m.group(1)?.toLongOrNull() ?: 0L) > 999L || KUGOU_WORD_PATTERN.matcher(m.group(3).orEmpty()).find())
    }

    /**
     * Parses a Kugou / Paxsenix word-by-word LRC file into [Lyrics].
     *
     * Line format:
     *   [lineStartMs,lineDurationMs]<wordOffset1Ms,dur,0>word1<wordOffset2Ms,dur,0>word2…
     *
     * Word offsets are *relative* to the line start.
     * A word token with offset 0 and no preceding tokens means the token is the
     * line itself; subsequent 0-offset tokens are continuations (startsNewWord = false).
     */
    private fun parseKugouLyrics(lines: List<String>, offsetMs: Int): Lyrics {
        val syncedLines = mutableListOf<SyncedLine>()

        for (line in lines) {
            val headerMatcher = KUGOU_LINE_REGEX.matcher(line)
            if (!headerMatcher.matches()) continue
            val lineStartMs = headerMatcher.group(1)?.toLongOrNull() ?: continue
            val body = headerMatcher.group(3) ?: ""

            val words = mutableListOf<SyncedWord>()
            val wordMatcher = KUGOU_WORD_PATTERN.matcher(body)
            var previousEndsWithSpace = true

            // Text in front of the first tag is sung from the start of the line.
            val leading = if (wordMatcher.find()) body.substring(0, wordMatcher.start()) else ""
            wordMatcher.reset()
            if (leading.isNotBlank()) {
                words.add(SyncedWord(time = lineStartMs.toInt(), word = leading.trim()))
                previousEndsWithSpace = leading.last().isWhitespace()
            }

            while (wordMatcher.find()) {
                val wordOffsetMs = wordMatcher.group(1)?.toLongOrNull() ?: 0L
                val wordDurationMs = wordMatcher.group(2)?.toLongOrNull() ?: 0L
                val rawText = wordMatcher.group(4) ?: ""

                val wordText = rawText.trim()
                val startsNew = words.isEmpty() ||
                    previousEndsWithSpace ||
                    rawText.firstOrNull()?.isWhitespace() == true ||
                    (wordOffsetMs > 0L && shouldSeparateKugouTokens(words.lastOrNull()?.word, wordText))
                previousEndsWithSpace = rawText.lastOrNull()?.isWhitespace() == true

                if (wordText.isEmpty()) continue

                val wordStartMs = lineStartMs + wordOffsetMs
                words.addSyllable(
                    SyncedWord(
                        time = wordStartMs.toInt(),
                        word = wordText,
                        startsNewWord = startsNew,
                        endTime = (wordStartMs + wordDurationMs).toInt().takeIf { wordDurationMs > 0L }
                    )
                )
            }

            val text = if (words.isEmpty()) {
                KUGOU_WORD_PATTERN.matcher(body).replaceAll("$4").trim()
            } else {
                joinedText(words)
            }
            if (text.isEmpty()) continue

            syncedLines.add(
                SyncedLine(
                    time = lineStartMs.toInt(),
                    line = text,
                    words = words.takeIf { it.isNotEmpty() }
                )
            )
        }

        if (syncedLines.isEmpty()) return Lyrics(plain = emptyList(), synced = emptyList())
        return syncedLyrics(syncedLines, offsetMs)
    }

    private fun joinedText(words: List<SyncedWord>): String = buildString {
        words.forEachIndexed { index, word ->
            if (index > 0 && word.startsNewWord) append(' ')
            append(word.word)
        }
    }

    /**
     * Some Kugou producers omit spaces between timed Latin-script tokens. Recover those
     * visual word boundaries without adding artificial gaps between writing systems that
     * normally do not place a space between every timed glyph.
     */
    private fun shouldSeparateKugouTokens(previous: String?, current: String): Boolean {
        val previousChar = previous?.lastOrNull { !it.isWhitespace() } ?: return false
        val currentChar = current.firstOrNull { !it.isWhitespace() } ?: return false

        if (currentChar.isLetterOrDigit()) {
            if (previousChar.isLetterOrDigit()) {
                return usesVisibleInterWordSpacing(previousChar) &&
                    usesVisibleInterWordSpacing(currentChar)
            }
            return previousChar !in KUGOU_JOINING_PUNCTUATION
        }
        return false
    }

    internal fun usesVisibleInterWordSpacing(char: Char): Boolean = when (
        Character.UnicodeScript.of(char.code)
    ) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        Character.UnicodeScript.THAI,
        Character.UnicodeScript.LAO,
        Character.UnicodeScript.KHMER,
        Character.UnicodeScript.MYANMAR -> false
        else -> true
    }

    private val KUGOU_JOINING_PUNCTUATION = setOf('\'', '\u2019', '-', '\u2010', '\u2011')

    /**
     * Pairs consecutive synced lines that share the same timestamp.
     * The second line is treated as a translation of the first.
     * Only pairs one translation per original — a third line at the same timestamp stays separate.
     * A line marked for another singer (`v2:` after `v1:`) is a duet part, not a translation.
     * An empty line (one sung only in the background) takes no line as its translation, since the
     * next line may be sung at the same time; its translation is read from a `[tr: …]` line instead.
     */
    internal fun pairTranslationLines(lines: List<SyncedLine>): List<SyncedLine> {
        if (lines.size < 2) return lines
        val result = mutableListOf<SyncedLine>()
        var i = 0
        while (i < lines.size) {
            val current = lines[i]
            val next = lines.getOrNull(i + 1)
            if (
                next != null &&
                next.time == current.time &&
                current.translation == null &&
                current.line.isNotBlank() &&
                next.line.isNotBlank() &&
                (next.voice == null || next.voice == current.voice)
            ) {
                val translationParts = mutableListOf(next.line)
                var consumed = 2
                while (true) {
                    val trailing = lines.getOrNull(i + consumed) ?: break
                    if (trailing.time != current.time || !isTranslationCreditLine(trailing.line)) break
                    translationParts.add(trailing.line)
                    consumed++
                }
                result.add(
                    current.copy(
                        translation = translationParts.joinToString("\n"),
                        background = current.background ?: next.background
                    )
                )
                i += consumed
            } else {
                result.add(current)
                i++
            }
        }
        return result
    }

    internal fun stripLrcTimestamps(value: String): String =
        if (value.isEmpty()) value else LRC_INLINE_TIME_TAG_REGEX.replace(value, "").trimStart()

    internal fun isTranslationCreditLine(line: String): Boolean {
        val normalized = stripLrcTimestamps(line).trim()
        return normalized.isNotEmpty() && TRANSLATION_CREDIT_REGEX.matches(normalized)
    }

    /**
     * Converts synced lyrics to line-timed LRC.
     * Each line is formatted as [mm:ss.xx]text, keeping `vN:` singer prefixes, `[bg: …]`
     * backing vocals and translations. Word times are left out; [toEnhancedLrc] keeps them.
     * @param syncedLines The list of synced lines to convert.
     * @return A string in LRC format.
     */
    fun syncedToLrcString(syncedLines: List<SyncedLine>): String =
        toEnhancedLrc(syncedLines, includeWordTimings = false)

    /**
     * Writes synced lyrics as enhanced LRC that [parseLyrics] reads back into the same lines:
     * a `vN:` singer prefix, `<mm:ss.xx>` syllable tags (plus a closing tag where a syllable's
     * end is known), a `[bg: …]` line for backing vocals, then translations at the line's time
     * (as `[tr: …]` lines under a line with no main text, see [translationLrcLine]).
     * The backing line comes before the translations so it attaches to the sung line again.
     */
    fun toEnhancedLrc(lines: List<SyncedLine>, includeWordTimings: Boolean = true): String {
        return lines.sortedBy { it.time }.flatMap { line ->
            val timestamp = "[${if (includeWordTimings) formatExactLrcTimestamp(line.time) else formatLrcTimestamp(line.time)}]"
            buildList {
                val body = line.words
                    ?.takeIf { includeWordTimings && it.isNotEmpty() }
                    // Untimed rows merged into the line are not among its words.
                    ?.let { formatTimedWords(it) + line.line.dropWhile { char -> char != '\n' } }
                    ?: line.line
                add(timestamp + line.voice?.let { "v$it:" }.orEmpty() + body)

                line.background?.let { background ->
                    val backgroundBody = background.words
                        ?.takeIf { includeWordTimings && it.isNotEmpty() }
                        ?.let(::formatTimedWords)
                        ?: background.text
                    if (backgroundBody.isNotBlank()) add("[bg:$backgroundBody]")
                }

                line.translation
                    ?.lines()
                    ?.filter { it.isNotBlank() }
                    ?.forEach { translationLine -> add(translationLrcLine(timestamp, line.line, translationLine)) }
            }
        }.joinToString("\n")
    }

    /**
     * One line of [mainLine]'s translation. A line with main text takes the next line at its own
     * time as its translation, which other players read too. An empty main line (sung only in the
     * background) cannot: a line sung at that time would read back as its translation, so its
     * translation is written as `[tr: …]` instead.
     */
    internal fun translationLrcLine(timestamp: String, mainLine: String, translationLine: String): String =
        if (mainLine.isBlank()) "[tr:$translationLine]" else timestamp + translationLine

    private fun formatTimedWords(words: List<SyncedWord>): String = buildString {
        words.forEachIndexed { index, word ->
            if (index > 0 && word.startsNewWord) append(' ')
            append('<').append(formatExactLrcTimestamp(word.time)).append('>').append(word.word)
            word.endTime
                ?.takeIf { it > word.time }
                ?.let { append('<').append(formatExactLrcTimestamp(it)).append('>') }
        }
    }

    internal fun formatLrcTimestamp(timeMs: Int): String {
        val safeTimeMs = timeMs.coerceAtLeast(0)
        val totalSeconds = safeTimeMs / 1_000
        val hundredths = (safeTimeMs % 1_000) / 10
        return String.format(Locale.US, "%02d:%02d.%02d", totalSeconds / 60, totalSeconds % 60, hundredths)
    }

    /** Like [formatLrcTimestamp], with a third digit when the time is not a whole hundredth. */
    private fun formatExactLrcTimestamp(timeMs: Int): String {
        val milliseconds = timeMs.coerceAtLeast(0) % 10
        return if (milliseconds == 0) formatLrcTimestamp(timeMs) else formatLrcTimestamp(timeMs) + milliseconds
    }

    /** Whether any sung or backing part of [lyrics] is timed word by word. */
    fun hasWordTimings(lyrics: Lyrics): Boolean =
        lyrics.synced.orEmpty().any { !it.words.isNullOrEmpty() || !it.background?.words.isNullOrEmpty() }

    /**
     * The text of a `.lrc` file holding [lyrics] in [format], or an empty string when there are no
     * lyrics. Lyrics without times are always written as plain text.
     */
    fun toLrcString(lyrics: Lyrics, format: LyricsFileFormat): String {
        val synced = lyrics.synced.orEmpty()
        return when {
            synced.isEmpty() -> lyrics.plain.orEmpty().joinToString("\n")
            format == LyricsFileFormat.WORD_SYNCED -> toEnhancedLrc(synced)
            format == LyricsFileFormat.LINE_SYNCED -> syncedToLrcString(synced)
            else -> synced.joinToString("\n") { it.line.ifBlank { it.background?.text.orEmpty() } }
        }
    }
}

private fun String.toNfc(): String =
    if (Normalizer.isNormalized(this, Normalizer.Form.NFC)) this else Normalizer.normalize(this, Normalizer.Form.NFC)

internal const val ZERO_WIDTH_NON_JOINER = '\u200C'
internal const val ZERO_WIDTH_JOINER = '\u200D'

/** A UTF-8 byte order mark read as Latin-1. */
private const val MISREAD_UTF8_BOM = "\u00EF\u00BB\u00BF"

/**
 * Drops control characters, byte order marks, soft hyphens and text direction marks, which only
 * get in the way of tags and word breaks. Zero-width joiners and non-joiners stay: Persian,
 * Sinhala and other scripts are spelled with them, and so are joined emoji.
 */
internal fun stripInvisibleCharacters(value: String): String = value.filterNot { char ->
    char != ZERO_WIDTH_NON_JOINER && char != ZERO_WIDTH_JOINER &&
        (char.category == CharCategory.FORMAT || char.isISOControl() && char != '\t' && char != '\n')
}

/** The opening or closing quote some exports wrap the lyrics in, left alone on a row. */
private fun withoutLoneQuote(row: String): String = if (row == "\"" || row == "'") "" else row

internal fun stripLeadingLyricsDocumentNoise(value: String): String {
    return value.trimStart { char ->
        char.isWhitespace() ||
            char == '\uFEFF' ||
            Character.getType(char).toByte() == Character.FORMAT
    }
}

internal fun looksLikeTtmlDocument(value: String): Boolean {
    // Match bare <tt>, namespaced <tt:tt>, and SMIL wrappers (<smil>) used
    // by some Apple Music and broadcast TTML variants.
    fun String.startsWithTtmlRoot(): Boolean =
        startsWith("<tt", ignoreCase = true) ||
            startsWith("<smil", ignoreCase = true)

    if (value.startsWithTtmlRoot()) return true

    if (!value.startsWith("<?xml", ignoreCase = true)) return false

    return value
        .substringAfter("?>", missingDelimiterValue = "")
        .trimStart()
        .startsWithTtmlRoot()
}

@Composable
fun ProviderText(
    providerText: String,
    uri: String,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
    accentColor: Color? = null
) {
    val uriHandler = LocalUriHandler.current
    val linkColor = accentColor ?: MaterialTheme.colorScheme.primary
    val textColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    val annotatedString = buildAnnotatedString {
        withStyle(style = SpanStyle(color = textColor)) {
            append(providerText)
        }
        withLink(
            LinkAnnotation.Url(
                url = uri,
                styles = TextLinkStyles(style = SpanStyle(color = linkColor))
            )
        ) {
            append(" LRCLIB")
        }
    }

    val baseStyle = MaterialTheme.typography.bodySmall
    val finalStyle = textAlign?.let { baseStyle.copy(textAlign = it) } ?: baseStyle

    Text(
        text = annotatedString,
        style = finalStyle,
        modifier = modifier
    )
}

/**
 * Renders animated musical-note bubbles for an active instrumental break line. The line keeps its
 * height while it is not current, so the lyrics around it do not jump when the break starts or ends.
 * Paused bubbles stay where they are.
 */
@Composable
fun BubblesLine(
    isCurrent: Boolean,
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val visibility = animateFloatAsState(
        targetValue = if (isCurrent) 1f else 0f,
        animationSpec = tween(durationMillis = 300),
        label = "bubbles_visibility"
    )
    val isShown by remember { derivedStateOf { visibility.value > 0f } }
    if (!isCurrent && !isShown) {
        Spacer(modifier = modifier.size(64.dp, 48.dp))
        return
    }

    val phase = rememberLoopingPhase(running = isPlaying, periodMillis = 3500)

    val density = LocalDensity.current
    val bubbleRadius = remember(density) { with(density) { 4.dp.toPx() } }

    val (morphableCircle, morphableNote) = remember(bubbleRadius) {
        val circleNodes = createCirclePathNodes(radius = bubbleRadius)
        val noteNodes = createVectorNotePathNodes(targetSize = bubbleRadius * 2.5f)

        makePathsCompatible(circleNodes, noteNodes)
        circleNodes to noteNodes
    }
    val reusablePath = remember { Path() }

    Canvas(modifier = modifier.size(64.dp, 48.dp).graphicsLayer { alpha = visibility.value }) {
        val bubbleCount = 3
        val bubbleColor = color.copy(alpha = 0.7f)
        val animatedValue = phase.floatValue

        for (i in 0 until bubbleCount) {
            val progress = (animatedValue + i * (1f / bubbleCount)) % 1f
            val yOffset = sin(progress * 2 * PI).toFloat() * 8.dp.toPx()

            val morphProgress = when {
                progress in 0f..0.25f -> progress / 0.25f
                progress in 0.25f..0.5f -> 1.0f - (progress - 0.25f) / 0.25f
                else -> 0f
            }.coerceIn(0f, 1f)

            val scale = lerpFloat(1.0f, 1.4f, morphProgress)
            val xOffsetCorrection = lerpFloat(0f, bubbleRadius * 1.8f, morphProgress)

            lerpPathInto(
                start = morphableCircle,
                stop = morphableNote,
                fraction = morphProgress,
                outPath = reusablePath
            )

            translate(left = (size.width / (bubbleCount + 1)) * (i + 1)) {
                val drawOffset = Offset(x = xOffsetCorrection, y = size.height / 2 + yOffset)

                translate(left = drawOffset.x, top = drawOffset.y) {
                    scale(scale = scale, pivot = Offset.Zero) {
                        drawPath(
                            path = reusablePath,
                            color = bubbleColor
                        )
                    }
                }
            }
        }
    }
}

private fun lerpPathInto(
    start: List<PathNode>,
    stop: List<PathNode>,
    fraction: Float,
    outPath: Path
) {
    outPath.rewind()
    for (index in start.indices) {
        val startNode = start[index]
        val stopNode = stop[index]
        when (startNode) {
            is PathNode.MoveTo -> {
                val stopMoveTo = stopNode as PathNode.MoveTo
                outPath.moveTo(
                    lerpFloat(startNode.x, stopMoveTo.x, fraction),
                    lerpFloat(startNode.y, stopMoveTo.y, fraction)
                )
            }
            is PathNode.LineTo -> {
                val stopLineTo = stopNode as? PathNode.LineTo
                if (stopLineTo != null) {
                    outPath.lineTo(
                        lerpFloat(startNode.x, stopLineTo.x, fraction),
                        lerpFloat(startNode.y, stopLineTo.y, fraction)
                    )
                } else {
                    outPath.lineTo(startNode.x, startNode.y)
                }
            }
            is PathNode.CurveTo -> {
                val stopCurveTo = stopNode as PathNode.CurveTo
                outPath.cubicTo(
                    lerpFloat(startNode.x1, stopCurveTo.x1, fraction),
                    lerpFloat(startNode.y1, stopCurveTo.y1, fraction),
                    lerpFloat(startNode.x2, stopCurveTo.x2, fraction),
                    lerpFloat(startNode.y2, stopCurveTo.y2, fraction),
                    lerpFloat(startNode.x3, stopCurveTo.x3, fraction),
                    lerpFloat(startNode.y3, stopCurveTo.y3, fraction)
                )
            }
            is PathNode.Close -> outPath.close()
            else -> {}
        }
    }
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float {
    return start + (stop - start) * fraction
}

private fun makePathsCompatible(nodes1: MutableList<PathNode>, nodes2: MutableList<PathNode>): Pair<MutableList<PathNode>, MutableList<PathNode>> {
    while (nodes1.size < nodes2.size) {
        nodes1.add(nodes1.size - 1, nodes1[nodes1.size - 2])
    }
    while (nodes2.size < nodes1.size) {
        nodes2.add(nodes2.size - 1, nodes2[nodes2.size - 2])
    }
    return nodes1 to nodes2
}

private fun createVectorNotePathNodes(targetSize: Float): MutableList<PathNode> {
    val pathData = "M239.5,1.9c-4.6,1.1 -8.7,3.6 -12.2,7.3 -6.7,6.9 -6.3,-2.5 -6.3,151.9 0,76.9 -0.3,140 -0.7,140.2 -0.5,0.3 -4.2,-0.9 -8.3,-2.5 -48.1,-19.3 -102.8,-8.3 -138.6,27.7 -35.8,36.1 -41.4,85.7 -13.6,120.7 18.6,23.4 52.8,37.4 86.2,35.3 34.8,-2.1 65.8,-16 89.5,-39.9 14.5,-14.6 24.9,-31.9 30.7,-50.6l2.3,-7.5 0.2,-133c0.2,-73.2 0.5,-133.6 0.8,-134.2 0.8,-2.4 62,28.5 84.3,42.4 22.4,14.1 34.1,30.4 37.2,51.9 2.4,16.5 -2.2,34.5 -13,50.9 -6,9.1 -7,12.1 -4.8,14.3 2.2,2.2 5.3,1.2 13.8,-4.5 26.4,-17.9 45.6,-48 50,-78.2 1.9,-12.9 0.8,-34.3 -2.4,-46.1 -8.7,-31.7 -30.4,-58 -64.1,-77.8 -64.3,-37.9 -116,-67.3 -119.6,-68.1 -5,-1.2 -7.1,-1.2 -11.4,-0.2z"
    val parser = PathParser().parsePathString(pathData)

    val groupScale = 0.253f
    val bounds = Path().apply { parser.toPath(this) }.getBounds()
    val maxDimension = max(bounds.width, bounds.height)
    val scale = if (maxDimension > 0f) targetSize / (maxDimension * groupScale) else 1f

    val matrix = Matrix()
    matrix.translate(x = -bounds.left, y = -bounds.top)
    matrix.scale(x = groupScale * scale, y = groupScale * scale)
    val finalWidth = bounds.width * groupScale * scale
    val finalHeight = bounds.height * groupScale * scale

    matrix.translate(x = -finalWidth / 2f, y = -finalHeight / 2f)

    return parser.toNodes().toAbsolute().transform(matrix).toCurvesOnly()
}

private fun createCirclePathNodes(radius: Float): MutableList<PathNode> {
    val kappa = 0.552284749831f
    val rk = radius * kappa
    return mutableListOf(
        PathNode.MoveTo(0f, -radius),
        PathNode.CurveTo(rk, -radius, radius, -rk, radius, 0f),
        PathNode.CurveTo(radius, rk, rk, radius, 0f, radius),
        PathNode.CurveTo(-rk, radius, -radius, rk, -radius, 0f),
        PathNode.CurveTo(-radius, -rk, -rk, -radius, 0f, -radius),
        PathNode.Close
    )
}

private fun List<PathNode>.toAbsolute(): MutableList<PathNode> {
    val absoluteNodes = mutableListOf<PathNode>()
    var currentX = 0f
    var currentY = 0f
    this.forEach { node ->
        when (node) {
            is PathNode.MoveTo -> { currentX = node.x; currentY = node.y; absoluteNodes.add(node) }
            is PathNode.RelativeMoveTo -> { currentX += node.dx; currentY += node.dy; absoluteNodes.add(PathNode.MoveTo(currentX, currentY)) }
            is PathNode.LineTo -> { currentX = node.x; currentY = node.y; absoluteNodes.add(node) }
            is PathNode.RelativeLineTo -> { currentX += node.dx; currentY += node.dy; absoluteNodes.add(PathNode.LineTo(currentX, currentY)) }
            is PathNode.CurveTo -> { currentX = node.x3; currentY = node.y3; absoluteNodes.add(node) }
            is PathNode.RelativeCurveTo -> {
                absoluteNodes.add(PathNode.CurveTo(currentX + node.dx1, currentY + node.dy1, currentX + node.dx2, currentY + node.dy2, currentX + node.dx3, currentY + node.dy3))
                currentX += node.dx3; currentY += node.dy3
            }
            is PathNode.Close -> absoluteNodes.add(node)
            else -> {}
        }
    }
    return absoluteNodes
}

private fun MutableList<PathNode>.toCurvesOnly(): MutableList<PathNode> {
    val curveNodes = mutableListOf<PathNode>()
    var lastX = 0f
    var lastY = 0f

    this.forEach { node ->
        when(node) {
            is PathNode.MoveTo -> { curveNodes.add(node); lastX = node.x; lastY = node.y }
            is PathNode.LineTo -> { curveNodes.add(PathNode.CurveTo(lastX, lastY, node.x, node.y, node.x, node.y)); lastX = node.x; lastY = node.y }
            is PathNode.CurveTo -> { curveNodes.add(node); lastX = node.x3; lastY = node.y3 }
            is PathNode.Close -> curveNodes.add(node)
            else -> {}
        }
    }
    return curveNodes
}

private fun List<PathNode>.transform(matrix: Matrix): MutableList<PathNode> {
    return this.map { node ->
        when (node) {
            is PathNode.MoveTo -> {
                val p = matrix.map(Offset(node.x, node.y))
                PathNode.MoveTo(p.x, p.y)
            }
            is PathNode.LineTo -> {
                val p = matrix.map(Offset(node.x, node.y))
                PathNode.LineTo(p.x, p.y)
            }
            is PathNode.CurveTo -> {
                val p1 = matrix.map(Offset(node.x1, node.y1))
                val p2 = matrix.map(Offset(node.x2, node.y2))
                val p3 = matrix.map(Offset(node.x3, node.y3))
                PathNode.CurveTo(p1.x, p1.y, p2.x, p2.y, p3.x, p3.y)
            }
            else -> node
        }
    }.toMutableList()
}
