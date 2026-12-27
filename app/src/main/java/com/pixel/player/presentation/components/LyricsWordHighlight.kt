package com.pixel.player.presentation.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.util.lerp
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.model.SyncedWord
import com.pixel.player.data.preferences.LyricsWordHighlightStyle
import com.pixel.player.utils.LyricsUtils

/**
 * One visual word: the syllables that no whitespace separates, drawn as a single text run so
 * "whis" + "per" reads as "whisper" and can only wrap at real word boundaries.
 */
@Immutable
internal class LyricClusterText(
    val words: List<SyncedWord>,
    val text: String,
    /** Offset in [text] where each syllable of [words] starts. */
    val syllableStarts: IntArray
) {
    val startTimeMs: Long get() = words.first().time.toLong()

    fun syllableEnd(index: Int): Int = syllableStarts.getOrNull(index + 1) ?: text.length
}

/** This word with a line break before each of the offsets [wraps]. */
internal fun LyricClusterText.brokenAt(wraps: IntArray): LyricClusterText {
    val wrapped = WrappedLyricText(text, wraps)
    return LyricClusterText(
        words = words,
        text = wrapped.text,
        syllableStarts = IntArray(syllableStarts.size) { wrapped.offsetOf(syllableStarts[it]) }
    )
}

internal fun buildClusterText(words: List<SyncedWord>): LyricClusterText {
    val starts = IntArray(words.size)
    val text = buildString {
        words.forEachIndexed { index, word ->
            starts[index] = length
            append(word.word)
        }
    }
    return LyricClusterText(words = words, text = text, syllableStarts = starts)
}

/** Sanitized, clustered syllables of a line or of its backing vocals; null when nothing is timed. */
internal fun buildLyricClusters(words: List<SyncedWord>?): List<LyricClusterText>? =
    words
        ?.let(::sanitizeSyncedWords)
        ?.takeIf { it.isNotEmpty() }
        ?.let(::clusterSyncedWords)
        ?.map { buildClusterText(it.words) }

private enum class LyricWordPhase {
    Pending,
    Moving,
    Settled
}

/** Where the highlight is inside a word: the syllable being sung and how far through it. */
internal data class ClusterHighlightFrame(
    /** Index of the syllable being sung, or -1 before the word starts. */
    val syllableIndex: Int,
    /** Progress through that syllable, from 0 to 1. */
    val fraction: Float
) {
    companion object {
        val NotStarted = ClusterHighlightFrame(syllableIndex = -1, fraction = 0f)
    }
}

/** How long the last syllable of a line sweeps when the file gives no end for it. */
internal const val MAX_TRAILING_SYLLABLE_SWEEP_MS = 1_200L

/** Width of the soft sweep edge, relative to the font size. */
private const val SWEEP_FEATHER_EM = 0.5f

/** Room between words, about as wide as a space, relative to the font size. */
private const val WORD_GAP_EM = 0.22f

/** How far a sung word rises and how wide a held word glows, relative to the font size. */
private const val WORD_LIFT_EM = 0.06f
private const val WORD_GLOW_RADIUS_EM = 0.4f
private const val WORD_GLOW_ALPHA = 0.7f

/** How long the highlight of a sung line takes to fade when the enhanced motion is off. */
private const val PLAIN_HIGHLIGHT_FADE_MS = 160

/** Singer numbers from this value up sing together (Apple Music's `v1000`) and stay centered. */
internal const val GROUP_VOICE = 1_000

internal fun resolveSyllableEndMs(
    words: List<SyncedWord>,
    index: Int,
    nextClusterStartMs: Long?,
    lineEndMs: Long
): Long {
    val word = words[index]
    val startMs = word.time.toLong()
    val endMs = word.endTime?.toLong()?.takeIf { it > startMs }
        ?: words.getOrNull(index + 1)?.time?.toLong()
        ?: nextClusterStartMs
        ?: (startMs + MAX_TRAILING_SYLLABLE_SWEEP_MS)
    return normalizeWordEndTime(
        currentWordTimeMs = startMs,
        nextWordTimeMs = endMs,
        lineEndTimeMs = lineEndMs
    )
}

/**
 * Timestamp-driven progress through a word, so the sweep keeps pace with the singer: a held
 * syllable sweeps slowly, a syllable with a known end finishes early, and the last syllable
 * of a line without an end sweeps for at most [MAX_TRAILING_SYLLABLE_SWEEP_MS].
 */
internal fun resolveClusterHighlightFrame(
    words: List<SyncedWord>,
    positionMs: Long,
    nextClusterStartMs: Long?,
    lineEndMs: Long
): ClusterHighlightFrame {
    val index = words.indexOfLast { it.time.toLong() <= positionMs }
    if (index < 0) return ClusterHighlightFrame.NotStarted
    val startMs = words[index].time.toLong()
    val endMs = resolveSyllableEndMs(words, index, nextClusterStartMs, lineEndMs)
    val fraction = ((positionMs - startMs).toFloat() / (endMs - startMs).toFloat()).coerceIn(0f, 1f)
    return ClusterHighlightFrame(syllableIndex = index, fraction = fraction)
}

/** Syllables [first] to [last] of a cluster, held long enough to glow together. */
@Immutable
internal data class HeldSyllables(
    val first: Int,
    val last: Int,
    val startMs: Long,
    val endMs: Long
)

/**
 * The parts of a cluster that glow. Scripts written without spaces put a whole line in one
 * cluster, so there every syllable has to be held by itself; other scripts glow as whole words.
 */
internal fun resolveHeldSyllables(
    words: List<SyncedWord>,
    nextClusterStartMs: Long?,
    lineEndMs: Long
): List<HeldSyllables> = buildList {
    var first = 0
    for (index in words.indices) {
        val next = words.getOrNull(index + 1)
        if (next != null && isWrittenWithSpaces(words[index].word) && isWrittenWithSpaces(next.word)) continue
        val startMs = words[first].time.toLong()
        val endMs = resolveSyllableEndMs(words, index, nextClusterStartMs, lineEndMs)
        // Without an end in the file the last word of a line only looks held.
        val hasKnownEnd = next != null || nextClusterStartMs != null || words[index].endTime != null
        if (hasKnownEnd && endMs - startMs > GLOW_MIN_HOLD_MS) {
            add(HeldSyllables(first = first, last = index, startMs = startMs, endMs = endMs))
        }
        first = index + 1
    }
}

private fun isWrittenWithSpaces(text: String): Boolean = text.all(LyricsUtils::usesVisibleInterWordSpacing)

/**
 * Side of a line in the duet layout: odd singers on the left, even singers on the right and
 * groups in the middle. Lines without a singer keep the alignment the user picked.
 */
internal fun resolveLineAlignment(
    voice: Int?,
    userAlignment: String,
    duetLayout: Boolean
): String = when {
    !duetLayout || voice == null || voice <= 0 -> userAlignment
    voice >= GROUP_VOICE -> "center"
    voice % 2 == 1 -> "left"
    else -> "right"
}

/** The duet layout only makes sense when at least two different singers are marked. */
internal fun hasMultipleVoices(lines: List<SyncedLine>): Boolean {
    val voices = HashSet<Int>()
    for (line in lines) {
        line.voice?.let(voices::add)
        if (voices.size >= 2) return true
    }
    return false
}

/**
 * The position a line is drawn for. Once the playback has left the line the highlight fades as it
 * was: complete when the line ended, or wherever a seek back interrupted it.
 */
private class SungLine(
    private val positionProvider: () -> Long,
    private val startMs: Long,
    private val endMs: Long
) {
    private var lastSungMs = Long.MIN_VALUE

    val isBeingSung: Boolean get() = positionProvider() in startMs until endMs

    fun positionMs(): Long {
        val positionMs = positionProvider()
        if (positionMs >= startMs) lastSungMs = positionMs
        return lastSungMs
    }
}

/**
 * Lays out the words of a line (or of its backing vocals) and highlights them as they are
 * sung. Only words in motion read the playback position, and only in their layer and draw
 * blocks, so playback does not recompose the line.
 */
@Composable
internal fun SyncedWordFlow(
    clusters: List<LyricClusterText>,
    positionProvider: () -> Long,
    rangeStartMs: Long,
    rangeEndMs: Long,
    style: TextStyle,
    fontWeight: FontWeight,
    wrapsAsBold: Boolean,
    highlightedColor: Color,
    unhighlightedColor: Color,
    highlightStyle: LyricsWordHighlightStyle,
    motionEnabled: Boolean,
    lyricsAlignment: String,
    fade: LyricLookFade? = null,
    modifier: Modifier = Modifier
) {
    // A word wider than the row (a whole CJK line has no spaces) wraps inside its own text.
    val textAlign = lyricsTextAlign(lyricsAlignment)
    val sungLine = remember(positionProvider, rangeStartMs, rangeEndMs) {
        SungLine(positionProvider, rangeStartMs, rangeEndMs)
    }
    val isBeingSung by remember(sungLine) { derivedStateOf { sungLine.isBeingSung } }
    // The first word is sung as the line starts, so only the end of a line fades.
    val highlightAlpha = animateFloatAsState(
        targetValue = if (isBeingSung) 1f else 0f,
        animationSpec = when {
            isBeingSung -> snap()
            motionEnabled -> tween(LINE_FOCUS_MS, easing = LineFocusEasing)
            else -> tween(PLAIN_HIGHLIGHT_FADE_MS, easing = FastOutSlowInEasing)
        },
        label = "lineHighlight"
    )
    val density = LocalDensity.current
    val wordGap = remember(style.fontSize, density) {
        if (style.fontSize.isSpecified) with(density) { (style.fontSize * WORD_GAP_EM).toDp() } else 3.dp
    }
    val measurePolicy = remember(wordGap, lyricsAlignment, fade != null) {
        wordRowsMeasurePolicy(wordGap, lyricsAlignment, showsBothLooks = fade != null)
    }
    // The words follow the language of the lyrics, not the one of the interface.
    val direction = remember(clusters) { clusters.firstNotNullOfOrNull { readingDirection(it.text) } }
    // Words that wrap inside, by index, broken into rows where their bold text breaks.
    val wrappedClusters = remember(clusters, wrapsAsBold) { mutableStateMapOf<Int, LyricClusterText>() }
    val sharedRows = remember(clusters, style, fade?.waiting) {
        if (fade == null) null else clusters.map { SharedLyricRows(it.text) }
    }

    CompositionLocalProvider(LocalLayoutDirection provides (direction ?: LocalLayoutDirection.current)) {
        Layout(
            contents = listOf(
                {
                    clusters.forEachIndexed { index, cluster ->
                        key(index) {
                            val rows = sharedRows?.get(index)
                            val shownCluster = if (rows == null) {
                                wrappedClusters[index] ?: cluster
                            } else {
                                remember(cluster, rows.currentBreaks) {
                                    if (rows.currentBreaks.isEmpty()) cluster else cluster.brokenAt(rows.currentBreaks)
                                }
                            }
                            LyricWordCluster(
                                cluster = shownCluster,
                                sungLine = sungLine,
                                highlightAlpha = highlightAlpha,
                                nextClusterStartMs = clusters.getOrNull(index + 1)?.startTimeMs,
                                lineEndMs = rangeEndMs,
                                style = style,
                                fontWeight = fontWeight,
                                highlightedColor = highlightedColor,
                                unhighlightedColor = unhighlightedColor,
                                highlightStyle = highlightStyle,
                                motionEnabled = motionEnabled,
                                textAlign = textAlign,
                                onTextLayout = if (rows == null) null else rows::onCurrentLayout,
                                modifier = if (fade == null) Modifier else Modifier.sungLook(fade)
                            )
                        }
                    }
                },
                {
                    if (fade != null && sharedRows != null) {
                        val waitingColor = ColorProducer { unhighlightedColor }
                        clusters.forEachIndexed { index, cluster ->
                            key(index) {
                                val rows = sharedRows[index]
                                LyricText(
                                    text = remember(cluster, rows.waitingBreaks) {
                                        if (rows.waitingBreaks.isEmpty()) {
                                            cluster.text
                                        } else {
                                            WrappedLyricText(cluster.text, rows.waitingBreaks).text
                                        }
                                    },
                                    style = fade.waiting,
                                    color = waitingColor,
                                    textAlign = textAlign,
                                    onTextLayout = rows::onWaitingLayout,
                                    modifier = Modifier
                                        .waitingLook(fade)
                                        .clearAndSetSemantics { }
                                )
                            }
                        }
                    } else if (wrapsAsBold) {
                        clusters.forEachIndexed { index, cluster ->
                            Text(
                                text = cluster.text,
                                style = style,
                                color = Color.Transparent,
                                fontWeight = FontWeight.Bold,
                                textAlign = textAlign,
                                onTextLayout = { layout ->
                                    val wraps = layout.softWraps()
                                    if (wraps.isEmpty()) {
                                        wrappedClusters.remove(index)
                                    } else {
                                        wrappedClusters[index] = cluster.brokenAt(wraps)
                                    }
                                },
                                modifier = Modifier.clearAndSetSemantics { }
                            )
                        }
                    }
                }
            ),
            modifier = modifier.fillMaxWidth(),
            measurePolicy = measurePolicy
        )
    }
}

private val WordRowGap = 4.dp

/**
 * Sets the words of a line in rows. A line that turns bold while it is sung also passes its words in
 * bold; those are not drawn and only decide where a row ends. So no word changes its row with the
 * weight, and the spaces between the words are even in both.
 *
 * With [showsBothLooks] the second words are those of the waiting look. They are drawn as well, so a
 * row only takes the words that fit in both looks.
 */
private fun wordRowsMeasurePolicy(wordGap: Dp, lyricsAlignment: String, showsBothLooks: Boolean) =
    MultiContentMeasurePolicy { (words, boldWords), constraints ->
        val maxWidth = constraints.maxWidth
        val wordConstraints = Constraints(maxWidth = maxWidth)
        val placeables = words.map { it.measure(wordConstraints) }
        val rulers = if (boldWords.isEmpty()) placeables else boldWords.map { it.measure(wordConstraints) }
        val gapPx = wordGap.roundToPx()
        val rowGapPx = WordRowGap.roundToPx()
        val widthsPx = IntArray(rulers.size) {
            if (showsBothLooks) maxOf(rulers[it].width, placeables[it].width) else rulers[it].width
        }
        val rows = wrapWords(widthsPx, gapPx, maxWidth)
        val rowHeights = rows.map { row -> row.maxOf { maxOf(placeables[it].height, rulers[it].height) } }

        layout(maxWidth, rowHeights.sum() + rowGapPx * (rows.size - 1).coerceAtLeast(0)) {
            fun placeRow(shown: List<Placeable>, row: IntRange, y: Int, rowHeight: Int) {
                val freePx = maxWidth - row.sumOf { shown[it].width } - gapPx * (row.last - row.first)
                var x = when (lyricsAlignment) {
                    "center" -> freePx / 2
                    "right" -> freePx
                    else -> 0
                }
                for (index in if (layoutDirection == LayoutDirection.Rtl) row.reversed() else row) {
                    val word = shown[index]
                    word.place(x, if (showsBothLooks) y + (rowHeight - word.height) / 2 else y)
                    x += word.width + gapPx
                }
            }

            var y = 0
            rows.forEachIndexed { rowIndex, row ->
                placeRow(placeables, row, y, rowHeights[rowIndex])
                if (showsBothLooks) placeRow(rulers, row, y, rowHeights[rowIndex])
                y += rowHeights[rowIndex] + rowGapPx
            }
        }
    }

private class TextLayoutHolder {
    var layout: TextLayoutResult? = null
    private var cachedSpanLayout: TextLayoutResult? = null
    private var cachedSyllableStart: Int = -1
    private var cachedSyllableEnd: Int = -1
    private var cachedSpan: SyllableSpan? = null

    fun resolveSpan(layout: TextLayoutResult, syllableStart: Int, syllableEnd: Int): SyllableSpan {
        val existing = cachedSpan
        if (existing != null &&
            cachedSpanLayout === layout &&
            cachedSyllableStart == syllableStart &&
            cachedSyllableEnd == syllableEnd
        ) {
            return existing
        }
        return resolveSyllableSpan(layout, syllableStart, syllableEnd).also {
            cachedSpanLayout = layout
            cachedSyllableStart = syllableStart
            cachedSyllableEnd = syllableEnd
            cachedSpan = it
        }
    }
}

@Composable
private fun LyricWordCluster(
    cluster: LyricClusterText,
    sungLine: SungLine,
    highlightAlpha: State<Float>,
    nextClusterStartMs: Long?,
    lineEndMs: Long,
    style: TextStyle,
    fontWeight: FontWeight,
    highlightedColor: Color,
    unhighlightedColor: Color,
    highlightStyle: LyricsWordHighlightStyle,
    motionEnabled: Boolean,
    textAlign: TextAlign,
    onTextLayout: ((TextLayoutResult) -> Unit)?,
    modifier: Modifier
) {
    val density = LocalDensity.current
    val fontSizePx = remember(style.fontSize, density) {
        with(density) { if (style.fontSize.isSpecified) style.fontSize.toPx() else 16.dp.toPx() }
    }
    val featherPx = fontSizePx * SWEEP_FEATHER_EM
    val startMs = cluster.startTimeMs
    val endMs = remember(cluster, nextClusterStartMs, lineEndMs) {
        resolveSyllableEndMs(cluster.words, cluster.words.lastIndex, nextClusterStartMs, lineEndMs)
    }
    val canGlow = motionEnabled && highlightStyle == LyricsWordHighlightStyle.WIPE
    val held = remember(cluster, nextClusterStartMs, lineEndMs, canGlow) {
        if (canGlow) resolveHeldSyllables(cluster.words, nextClusterStartMs, lineEndMs) else emptyList()
    }
    val glowShadow = remember(highlightedColor, fontSizePx) {
        Shadow(
            color = highlightedColor.copy(alpha = highlightedColor.alpha * WORD_GLOW_ALPHA),
            offset = Offset.Zero,
            blurRadius = fontSizePx * WORD_GLOW_RADIUS_EM
        )
    }
    val highlightEndMs = if (held.isEmpty()) endMs else maxOf(endMs, held.last().endMs + GLOW_FADE_MS)
    val phase = remember(sungLine, startMs, highlightEndMs, motionEnabled) {
        val movesFromMs = if (motionEnabled) startMs - WORD_LIFT_LEAD_MS else startMs
        val settlesAtMs = if (motionEnabled) maxOf(movesFromMs + WORD_LIFT_MS, highlightEndMs) else highlightEndMs
        derivedStateOf {
            val positionMs = sungLine.positionMs()
            when {
                positionMs < movesFromMs -> LyricWordPhase.Pending
                positionMs < settlesAtMs -> LyricWordPhase.Moving
                else -> LyricWordPhase.Settled
            }
        }
    }
    val sweepColors = remember(highlightedColor) {
        listOf(highlightedColor, highlightedColor.copy(alpha = 0f))
    }
    val layoutHolder = remember { TextLayoutHolder() }

    val liftModifier = if (motionEnabled) {
        Modifier.graphicsLayer {
            // The word comes back down as the highlight of its line fades.
            val lineAlpha = highlightAlpha.value
            val lift = when {
                lineAlpha == 0f || phase.value == LyricWordPhase.Pending -> 0f
                phase.value == LyricWordPhase.Settled -> 1f
                else -> resolveWordLift(sungLine.positionMs(), startMs)
            }
            translationY = -fontSizePx * WORD_LIFT_EM * lift * lineAlpha
        }
    } else {
        Modifier
    }
    val outlineModifier = if (style.isOutlined) {
        val erasesLetters = remember(cluster) { !cluster.text.holdsEmoji() }
        Modifier.drawWithContent {
            drawContent()
            if (erasesLetters) layoutHolder.layout?.let { eraseLetters(it) }
        }
    } else {
        Modifier
    }
    val sweepModifier = Modifier.drawWithContent {
        drawContent()
        val lineAlpha = highlightAlpha.value
        if (lineAlpha == 0f || phase.value == LyricWordPhase.Pending) return@drawWithContent
        val layout = layoutHolder.layout ?: return@drawWithContent
        if (layout.layoutInput.text.text != cluster.text) return@drawWithContent
        if (phase.value == LyricWordPhase.Settled) {
            drawText(layout, color = highlightedColor, alpha = lineAlpha)
            return@drawWithContent
        }

        val positionMs = sungLine.positionMs()
        if (positionMs >= highlightEndMs) {
            drawText(layout, color = highlightedColor, alpha = lineAlpha)
            return@drawWithContent
        }
        drawSungPortion(
            layout = layout,
            layoutHolder = layoutHolder,
            cluster = cluster,
            frame = resolveClusterHighlightFrame(cluster.words, positionMs, nextClusterStartMs, lineEndMs),
            style = highlightStyle,
            color = highlightedColor,
            alpha = lineAlpha,
            sweepColors = sweepColors,
            featherPx = featherPx,
            held = held,
            positionMs = positionMs,
            glowShadow = glowShadow
        )
    }

    Text(
        text = cluster.text,
        style = style,
        color = unhighlightedColor,
        fontWeight = fontWeight,
        textAlign = textAlign,
        onTextLayout = {
            layoutHolder.layout = it
            onTextLayout?.invoke(it)
        },
        modifier = modifier
            .then(liftModifier)
            .then(outlineModifier)
            .then(sweepModifier)
    )
}

/**
 * Paints the sung part of a word over its dim base in [color], and the glow of its [held]
 * syllables. Visual lines before the syllable being sung are fully lit; the [style] decides how
 * the syllable itself lights up.
 */
private fun DrawScope.drawSungPortion(
    layout: TextLayoutResult,
    layoutHolder: TextLayoutHolder,
    cluster: LyricClusterText,
    frame: ClusterHighlightFrame,
    style: LyricsWordHighlightStyle,
    color: Color,
    alpha: Float,
    sweepColors: List<Color>,
    featherPx: Float,
    held: List<HeldSyllables>,
    positionMs: Long,
    glowShadow: Shadow
) {
    val syllable = frame.syllableIndex
    if (syllable < 0) return
    val syllableStart = cluster.syllableStarts[syllable]
    val syllableEnd = cluster.syllableEnd(syllable)
    if (syllableEnd <= syllableStart) return

    val span = layoutHolder.resolveSpan(layout, syllableStart, syllableEnd)
    if (style != LyricsWordHighlightStyle.WIPE) {
        // Instant and Fade light the whole syllable together, on every line it wraps over.
        val syllableAlpha = if (style == LyricsWordHighlightStyle.FADE) frame.fraction else 1f
        forEachLitPart(span, syllableAlpha) { line, left, right, partAlpha ->
            clipLine(layout, line) {
                clipBetween(left, right) { drawText(layout, color = color, alpha = partAlpha * alpha) }
            }
        }
        return
    }

    val edgeLine: Int
    val edgeX: Float
    if (span.startLine != span.endLine) {
        val position = syllableStart + frame.fraction * (syllableEnd - syllableStart)
        val charIndex = position.toInt().coerceIn(syllableStart, syllableEnd - 1)
        val box = layout.getBoundingBox(charIndex)
        val charFraction = position - charIndex
        edgeLine = layout.getLineForOffset(charIndex)
        edgeX = if (span.rtl) lerp(box.right, box.left, charFraction) else lerp(box.left, box.right, charFraction)
    } else {
        val outward = if (span.rtl) -featherPx / 2f else featherPx / 2f
        val sweepFromX = if (layout.startsLine(syllableStart)) span.fromX - outward else span.fromX
        val sweepToX = if (layout.endsLine(syllableEnd)) span.toX + outward else span.toX
        edgeLine = span.startLine
        edgeX = lerp(sweepFromX, sweepToX, frame.fraction)
    }

    for (line in 0 until edgeLine) {
        clipLine(layout, line) { drawText(layout, color = color, alpha = alpha) }
    }
    val litTowardsLeft = !span.rtl
    val half = featherPx / 2f
    val brush = Brush.horizontalGradient(
        colors = sweepColors,
        startX = if (litTowardsLeft) edgeX - half else edgeX + half,
        endX = if (litTowardsLeft) edgeX + half else edgeX - half
    )
    clipLine(layout, edgeLine) {
        // Without an explicit alpha the brush takes the dim base text's alpha.
        drawText(layout, brush = brush, alpha = alpha)
    }

    // Last, because the text's paint keeps the shadow until the next frame draws the dim base.
    for (index in held.indices) {
        val part = held[index]
        val glow = resolveWordGlow(positionMs, part.startMs, part.endMs)
        if (glow == 0f) continue
        drawGlow(
            layout = layout,
            start = cluster.syllableStarts[part.first],
            end = cluster.syllableEnd(part.last),
            isBeingSung = syllable <= part.last,
            edgeLine = edgeLine,
            edgeX = edgeX,
            shadow = glowShadow,
            alpha = alpha * glow,
            sweepColors = sweepColors,
            featherPx = featherPx
        )
    }
}

/**
 * Paints the glow of the held letters from [start] to [end]. It is masked by them, so the rest of
 * an unspaced line stays plain, and by the sweep at [edgeX], so unsung letters never light up early.
 */
private fun DrawScope.drawGlow(
    layout: TextLayoutResult,
    start: Int,
    end: Int,
    isBeingSung: Boolean,
    edgeLine: Int,
    edgeX: Float,
    shadow: Shadow,
    alpha: Float,
    sweepColors: List<Color>,
    featherPx: Float
) {
    val span = resolveSyllableSpan(layout, start, end)
    // Beyond the reach of the glow around the first and last letters of a visual line.
    val beforeLineX = if (span.rtl) size.width + 2f * featherPx else -2f * featherPx
    val afterLineX = if (span.rtl) -2f * featherPx else size.width + 2f * featherPx
    val half = featherPx / 2f
    for (line in span.startLine..(if (isBeingSung) edgeLine else span.endLine)) {
        val fromX = if (line == span.startLine && !layout.startsLine(start)) span.fromX else beforeLineX
        val toX = when {
            isBeingSung && line == edgeLine -> edgeX
            line == span.endLine && !layout.endsLine(end) -> span.toX
            else -> afterLineX
        }
        val left = minOf(fromX, toX)
        val right = maxOf(fromX, toX)
        // The soft edges of a strip narrower than them meet in its middle.
        val edge = (featherPx / (right - left + featherPx)).coerceAtMost(0.5f)
        val (lit, clear) = sweepColors
        val brush = Brush.horizontalGradient(
            0f to clear,
            edge to lit,
            1f - edge to lit,
            1f to clear,
            startX = left - half,
            endX = right + half
        )
        clipLine(layout, line) { drawText(layout, brush = brush, alpha = alpha, shadow = shadow) }
    }
}

private fun TextLayoutResult.startsLine(offset: Int): Boolean =
    offset == 0 || getLineForOffset(offset - 1) != getLineForOffset(offset)

private fun TextLayoutResult.endsLine(end: Int): Boolean =
    end >= layoutInput.text.length || getLineForOffset(end) != getLineForOffset(end - 1)

/** Where the syllable being sung sits in its word's text, which may wrap over several lines. */
internal class SyllableSpan(
    val startLine: Int,
    val endLine: Int,
    /** Leading edge of the syllable's first character, on [startLine]. */
    val fromX: Float,
    /** Trailing edge of the syllable's last character, on [endLine]. */
    val toX: Float,
    val rtl: Boolean
)

private fun resolveSyllableSpan(layout: TextLayoutResult, syllableStart: Int, syllableEnd: Int): SyllableSpan {
    val rtl = layout.getBidiRunDirection(syllableStart) == ResolvedTextDirection.Rtl
    val first = layout.getBoundingBox(syllableStart)
    val last = layout.getBoundingBox(syllableEnd - 1)
    return SyllableSpan(
        startLine = layout.getLineForOffset(syllableStart),
        endLine = layout.getLineForOffset(syllableEnd - 1),
        fromX = if (rtl) first.right else first.left,
        toX = if (rtl) last.left else last.right,
        rtl = rtl
    )
}

/**
 * The lit parts of a word for the Instant and Fade styles, one [part] per piece of a visual line
 * with its horizontal bounds (infinite where the piece runs to the line's edge) and alpha: what
 * was sung before the syllable at full strength, and the whole syllable, on every line it wraps
 * over, at [syllableAlpha].
 */
internal inline fun forEachLitPart(
    span: SyllableSpan,
    syllableAlpha: Float,
    part: (line: Int, left: Float, right: Float, alpha: Float) -> Unit
) {
    val open = Float.POSITIVE_INFINITY
    if (syllableAlpha >= 1f) {
        // A fully lit syllable joins what was sung before it: lit up to its last character.
        for (line in 0 until span.endLine) part(line, -open, open, 1f)
        if (span.rtl) part(span.endLine, span.toX, open, 1f) else part(span.endLine, -open, span.toX, 1f)
        return
    }

    for (line in 0 until span.startLine) part(line, -open, open, 1f)
    // Earlier syllables on the line where this one starts.
    if (span.rtl) part(span.startLine, span.fromX, open, 1f) else part(span.startLine, -open, span.fromX, 1f)
    if (span.startLine == span.endLine) {
        part(span.startLine, minOf(span.fromX, span.toX), maxOf(span.fromX, span.toX), syllableAlpha)
        return
    }
    if (span.rtl) {
        part(span.startLine, -open, span.fromX, syllableAlpha)
    } else {
        part(span.startLine, span.fromX, open, syllableAlpha)
    }
    for (line in span.startLine + 1 until span.endLine) part(line, -open, open, syllableAlpha)
    if (span.rtl) {
        part(span.endLine, span.toX, open, syllableAlpha)
    } else {
        part(span.endLine, -open, span.toX, syllableAlpha)
    }
}

/** Clips to one visual line; the first and last lines stay open so tall accents are not cut. */
private inline fun DrawScope.clipLine(layout: TextLayoutResult, line: Int, block: DrawScope.() -> Unit) {
    val overflow = size.height + size.width
    clipRect(
        left = -overflow,
        top = if (line == 0) -overflow else layout.getLineTop(line),
        right = size.width + overflow,
        bottom = if (line == layout.lineCount - 1) size.height + overflow else layout.getLineBottom(line),
        block = block
    )
}

/** Clips to the strip between [left] and [right]; infinite bounds stay open past the glyphs. */
private inline fun DrawScope.clipBetween(left: Float, right: Float, block: DrawScope.() -> Unit) {
    val overflow = size.height + size.width
    clipRect(
        left = left.coerceAtLeast(-overflow),
        top = -overflow,
        right = right.coerceAtMost(size.width + overflow),
        bottom = size.height + overflow,
        block = block
    )
}
