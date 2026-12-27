package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection

// The sides of lyrics are absolute: "left" is the left edge in every interface language, for short
// lines, wrapped ones and words alike.

/** The side for lyrics whose alignment the user has not chosen: where the interface starts. */
@Composable
internal fun defaultLyricsAlignment(): String =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) "right" else "left"

internal fun lyricsHorizontalAlignment(lyricsAlignment: String): Alignment.Horizontal = when (lyricsAlignment) {
    "center" -> Alignment.CenterHorizontally
    "right" -> AbsoluteAlignment.Right
    else -> AbsoluteAlignment.Left
}

internal fun lyricsBoxAlignment(lyricsAlignment: String): Alignment = when (lyricsAlignment) {
    "center" -> Alignment.TopCenter
    "right" -> AbsoluteAlignment.TopRight
    else -> AbsoluteAlignment.TopLeft
}

internal fun lyricsTextAlign(lyricsAlignment: String): TextAlign = when (lyricsAlignment) {
    "center" -> TextAlign.Center
    "right" -> TextAlign.Right
    else -> TextAlign.Left
}

/** The direction [text] is read in, taken from its first letter that has one; null without any. */
internal fun readingDirection(text: String): LayoutDirection? {
    var index = 0
    while (index < text.length) {
        val codePoint = text.codePointAt(index)
        when (Character.getDirectionality(codePoint)) {
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return LayoutDirection.Ltr
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return LayoutDirection.Rtl
        }
        index += Character.charCount(codePoint)
    }
    return null
}

/** The rows that words of [widthsPx] fill when they are set [gapPx] apart in [maxWidthPx]. */
internal fun wrapWords(widthsPx: IntArray, gapPx: Int, maxWidthPx: Int): List<IntRange> {
    if (widthsPx.isEmpty()) return emptyList()
    val rows = mutableListOf<IntRange>()
    var first = 0
    var rowWidthPx = widthsPx[0]
    for (index in 1 until widthsPx.size) {
        val withWordPx = rowWidthPx + gapPx + widthsPx[index]
        if (withWordPx <= maxWidthPx) {
            rowWidthPx = withWordPx
        } else {
            rows += first until index
            first = index
            rowWidthPx = widthsPx[index]
        }
    }
    rows += first..widthsPx.lastIndex
    return rows
}

/** The offsets where this layout starts a new row that its text does not start itself. */
internal fun TextLayoutResult.softWraps(): IntArray {
    if (lineCount < 2) return IntArray(0)
    val text = layoutInput.text.text
    return (1 until lineCount).map(::getLineStart).filter { text[it - 1] != '\n' }.toIntArray()
}

/**
 * [source] with a line break written out at each of [wraps], in place of the spaces there. Every
 * such row starts with [directionMark], if any: without it a row would take its direction from its
 * own first letter instead of the paragraph it belongs to.
 */
internal class WrappedLyricText(source: String, private val wraps: IntArray, directionMark: Char? = null) {
    private val shifts = IntArray(wraps.size)

    val text: String = buildString(source.length + 2 * wraps.size) {
        var from = 0
        wraps.forEachIndexed { index, wrap ->
            append(source, from, wrap)
            while (isNotEmpty() && last() == ' ') setLength(length - 1)
            append('\n')
            directionMark?.let(::append)
            shifts[index] = length - wrap
            from = wrap
        }
        append(source, from, source.length)
    }

    /** Where the character at [sourceOffset] of the source is in [text]. */
    fun offsetOf(sourceOffset: Int): Int {
        val wrap = wraps.indexOfLast { it <= sourceOffset }
        return if (wrap < 0) sourceOffset else sourceOffset + shifts[wrap]
    }
}

internal const val LEFT_TO_RIGHT_MARK = '\u200E'
internal const val RIGHT_TO_LEFT_MARK = '\u200F'

/**
 * A line of lyrics without word timings. With [wrapsAsBold] it breaks into rows where its bold text
 * does, so that no word moves to another row when the line turns bold to be sung.
 */
@Composable
internal fun LyricLineText(
    line: String,
    style: TextStyle,
    color: ColorProducer,
    fontWeight: FontWeight,
    lyricsAlignment: String,
    wrapsAsBold: Boolean
) {
    val textAlign = lyricsTextAlign(lyricsAlignment)
    var wrappedLine by remember(line, wrapsAsBold) { mutableStateOf<String?>(null) }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = lyricsBoxAlignment(lyricsAlignment)) {
        if (wrapsAsBold) {
            Text(
                text = line,
                style = style,
                color = Color.Transparent,
                fontWeight = FontWeight.Bold,
                textAlign = textAlign,
                onTextLayout = { layout ->
                    val wraps = layout.softWraps()
                    wrappedLine = if (wraps.isEmpty()) {
                        null
                    } else {
                        val isRtl = layout.getParagraphDirection(0) == ResolvedTextDirection.Rtl
                        WrappedLyricText(line, wraps, if (isRtl) RIGHT_TO_LEFT_MARK else LEFT_TO_RIGHT_MARK).text
                    }
                },
                modifier = Modifier.clearAndSetSemantics { }
            )
        }
        Text(
            text = wrappedLine ?: line,
            style = style,
            color = color,
            fontWeight = fontWeight,
            textAlign = textAlign,
            modifier = if (wrappedLine == null) {
                Modifier
            } else {
                Modifier.clearAndSetSemantics { text = AnnotatedString(line) }
            }
        )
    }
}
