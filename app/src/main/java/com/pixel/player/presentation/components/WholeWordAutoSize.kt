package com.pixel.player.presentation.components

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.BreakIterator
import kotlin.math.floor

/** How a text lays out at one font size. */
internal enum class WholeWordFit {
    /** The whole text fits on one line. */
    SingleLine,

    /** The text fits within the allowed lines, breaking only where a line may break. */
    Wrapped,

    /** The text fits, but a word wider than the line is split over two lines. */
    SplitWord,

    /** The text is cut off or ellipsized. */
    Overflow
}

/**
 * Fits display text by shrinking its style within bounds, wrapping only between words (or after
 * a hyphen), never inside one.
 *
 * [TextAutoSize.StepBased] accepts any layout that is not cut off, and the line breaker splits a
 * word that is too wide for the line ("Alternativ" / "e"), so it would keep a size that breaks a
 * name apart. This strategy rejects those layouts, prefers a single line while the text needs at
 * most a small shrink down to [singleLineMinFontSizeSp], and then takes the largest size that
 * fits within the Text's maxLines and height. A word too wide even at [wholeWordMinFontSizeSp]
 * is split after all, at the largest size that shows the whole text. When nothing fits, the Text
 * is cut off at [minFontSizeSp].
 *
 * A Text that allows three lines or more only uses them at sizes up to [thirdLineMaxFontSizeSp].
 *
 * [reservedEndWidth] keeps every line but the first clear of something drawn over the end of the
 * text, such as a button in the corner below the first line.
 *
 * The style's line height and letter spacing should be in em, so that they follow the size.
 *
 * Every candidate size reuses the Text's one typeface, so the search costs a few text layouts in
 * the layout phase and no font loads.
 */
data class WholeWordAutoSize(
    val maxFontSizeSp: Float,
    val minFontSizeSp: Float,
    val singleLineMinFontSizeSp: Float = maxFontSizeSp,
    val wholeWordMinFontSizeSp: Float = minFontSizeSp,
    val thirdLineMaxFontSizeSp: Float = maxFontSizeSp,
    val stepSp: Float = DEFAULT_STEP_SP,
    val reservedEndWidth: Dp = 0.dp
) : TextAutoSize {

    override fun TextAutoSizeLayoutScope.getFontSize(
        constraints: Constraints,
        text: AnnotatedString
    ): TextUnit {
        var lineBreaks: BreakIterator? = null
        val isBreakAllowed = { offset: Int ->
            val breaks = lineBreaks ?: BreakIterator.getLineInstance().also {
                it.setText(text.text)
                lineBreaks = it
            }
            breaks.isBoundary(offset) || isBesideCjkCharacter(text.text, offset)
        }
        return chooseWholeWordFontSize(
            maxFontSizeSp = maxFontSizeSp,
            minFontSizeSp = minFontSizeSp,
            singleLineMinFontSizeSp = singleLineMinFontSizeSp,
            wholeWordMinFontSizeSp = wholeWordMinFontSizeSp,
            stepSp = stepSp
        ) { fontSizeSp ->
            val layout = performLayout(constraints, text, fontSizeSp.sp)
            val fit = layout.wholeWordFit(isBreakAllowed)
            // No better than a split word: only taken when no smaller size keeps to the limit.
            if (fit == WholeWordFit.Wrapped &&
                (layout.lineCount > 2 && fontSizeSp > thirdLineMaxFontSizeSp ||
                    layout.reachesReservedEnd(constraints.maxWidth - reservedEndWidth.toPx()))
            ) {
                WholeWordFit.SplitWord
            } else {
                fit
            }
        }.sp
    }

    companion object {
        const val DEFAULT_STEP_SP = 0.5f
    }
}

/**
 * Picks the font size for a text, stepping down from [maxFontSizeSp] by [stepSp]: the largest
 * single-line size no smaller than [singleLineMinFontSizeSp], else the largest size no smaller
 * than [wholeWordMinFontSizeSp] that keeps every word whole, else the largest size that fits at
 * all, else [minFontSizeSp]. [fitAt] lays the text out at a size; a smaller size never fits
 * worse, so each search is a binary search.
 */
internal fun chooseWholeWordFontSize(
    maxFontSizeSp: Float,
    minFontSizeSp: Float,
    singleLineMinFontSizeSp: Float,
    wholeWordMinFontSizeSp: Float,
    stepSp: Float,
    fitAt: (fontSizeSp: Float) -> WholeWordFit
): Float {
    require(stepSp > 0f) { "stepSp must be positive" }
    val lowest = minFontSizeSp.coerceAtMost(maxFontSizeSp)
    fun stepsDownTo(sizeSp: Float) =
        stepsBetween(maxFontSizeSp, sizeSp.coerceIn(lowest, maxFontSizeSp), stepSp)
    val totalSteps = stepsDownTo(lowest)
    val fits = arrayOfNulls<WholeWordFit>(totalSteps + 1)
    fun fitAtStep(step: Int): WholeWordFit =
        fits[step] ?: fitAt(maxFontSizeSp - step * stepSp).also { fits[step] = it }

    val atMax = fitAtStep(0)
    if (atMax == WholeWordFit.SingleLine) return maxFontSizeSp

    val singleLineStep = firstStepThatFits(1, stepsDownTo(singleLineMinFontSizeSp)) {
        fitAtStep(it) == WholeWordFit.SingleLine
    }
    if (singleLineStep != null) return maxFontSizeSp - singleLineStep * stepSp
    if (atMax == WholeWordFit.Wrapped) return maxFontSizeSp

    val fittingStep = firstStepThatFits(1, stepsDownTo(wholeWordMinFontSizeSp)) {
        fitAtStep(it) <= WholeWordFit.Wrapped
    } ?: firstStepThatFits(0, totalSteps) {
        fitAtStep(it) != WholeWordFit.Overflow
    } ?: totalSteps
    return maxFontSizeSp - fittingStep * stepSp
}

/**
 * Classifies a laid-out text. [lineEnd] gives the end offset of a line and [isBreakAllowed]
 * says whether a line may break at an offset of the text.
 */
internal fun wholeWordFit(
    lineCount: Int,
    didOverflow: Boolean,
    isLastLineEllipsized: Boolean,
    lineEnd: (line: Int) -> Int,
    isBreakAllowed: (offset: Int) -> Boolean
): WholeWordFit {
    if (didOverflow || isLastLineEllipsized) return WholeWordFit.Overflow
    for (line in 0 until lineCount - 1) {
        if (!isBreakAllowed(lineEnd(line))) return WholeWordFit.SplitWord
    }
    return if (lineCount <= 1) WholeWordFit.SingleLine else WholeWordFit.Wrapped
}

/**
 * Whether [offset] of [text] touches a Chinese, Japanese or Korean character. Those scripts wrap
 * between characters, and the text layout allows a few such breaks (before a small kana, for
 * one) that [BreakIterator]'s stricter rules do not.
 */
internal fun isBesideCjkCharacter(text: String, offset: Int): Boolean =
    (offset > 0 && isCjk(text.codePointBefore(offset))) ||
        (offset < text.length && isCjk(text.codePointAt(offset)))

private fun isCjk(codePoint: Int): Boolean = when (Character.UnicodeScript.of(codePoint)) {
    Character.UnicodeScript.HAN,
    Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.HANGUL -> true
    else -> false
}

private fun TextLayoutResult.wholeWordFit(isBreakAllowed: (Int) -> Boolean): WholeWordFit =
    wholeWordFit(
        lineCount = lineCount,
        didOverflow = didOverflowWidth || didOverflowHeight,
        isLastLineEllipsized = lineCount > 0 && isLineEllipsized(lineCount - 1),
        lineEnd = { line -> getLineEnd(line) },
        isBreakAllowed = isBreakAllowed
    )

private fun TextLayoutResult.reachesReservedEnd(availableWidth: Float): Boolean =
    (1 until lineCount).any { getLineRight(it) - getLineLeft(it) > availableWidth }

private fun stepsBetween(from: Float, to: Float, step: Float): Int =
    floor((from - to) / step + STEP_TOLERANCE).toInt().coerceAtLeast(0)

/** The smallest step in [from]..[to] that [fits], given that every larger step fits too. */
private inline fun firstStepThatFits(from: Int, to: Int, fits: (Int) -> Boolean): Int? {
    var low = from
    var high = to
    var found: Int? = null
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (fits(mid)) {
            found = mid
            high = mid - 1
        } else {
            low = mid + 1
        }
    }
    return found
}

private const val STEP_TOLERANCE = 1e-3f
