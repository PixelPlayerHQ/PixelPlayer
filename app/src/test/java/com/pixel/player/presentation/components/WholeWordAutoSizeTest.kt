package com.pixel.player.presentation.components

import com.google.common.truth.Truth.assertThat
import java.text.BreakIterator
import org.junit.jupiter.api.Test

class WholeWordAutoSizeTest {

    // A title box that fits one line at or below [singleLineUpTo], two lines at or below
    // [wrappedUpTo] when wrapping is possible, and two lines with a split word at or below
    // [splitUpTo].
    private class FakeTitle(
        private val singleLineUpTo: Float,
        private val wrappedUpTo: Float? = null,
        private val splitUpTo: Float? = null
    ) {
        val laidOutAt = mutableListOf<Float>()

        fun fitAt(fontSizeSp: Float): WholeWordFit {
            laidOutAt += fontSizeSp
            return when {
                fontSizeSp <= singleLineUpTo -> WholeWordFit.SingleLine
                wrappedUpTo != null && fontSizeSp <= wrappedUpTo -> WholeWordFit.Wrapped
                splitUpTo != null && fontSizeSp <= splitUpTo -> WholeWordFit.SplitWord
                else -> WholeWordFit.Overflow
            }
        }
    }

    private fun choose(title: FakeTitle, wholeWordMinFontSizeSp: Float = 16.5f) = chooseWholeWordFontSize(
        maxFontSizeSp = 28f,
        minFontSizeSp = 16.5f,
        singleLineMinFontSizeSp = 22.5f,
        wholeWordMinFontSizeSp = wholeWordMinFontSizeSp,
        stepSp = 0.5f,
        fitAt = title::fitAt
    )

    @Test
    fun `name that fits keeps the display size after one layout`() {
        val title = FakeTitle(singleLineUpTo = 30f)

        assertThat(choose(title)).isEqualTo(28f)
        assertThat(title.laidOutAt).containsExactly(28f)
    }

    @Test
    fun `slightly too wide name shrinks onto one line instead of wrapping`() {
        // "Indie Rock" could wrap at full size, but a small shrink keeps it on one line.
        val title = FakeTitle(singleLineUpTo = 25.2f, wrappedUpTo = 40f)

        assertThat(choose(title)).isEqualTo(25f)
    }

    @Test
    fun `name that needs a large shrink wraps at the display size instead`() {
        val title = FakeTitle(singleLineUpTo = 19f, wrappedUpTo = 40f)

        assertThat(choose(title)).isEqualTo(28f)
    }

    @Test
    fun `single long word shrinks below the single line floor until it fits whole`() {
        // "Alternative" at a large font scale: it cannot wrap, so only shrinking helps.
        val title = FakeTitle(singleLineUpTo = 18.7f, splitUpTo = 40f)

        assertThat(choose(title)).isEqualTo(18.5f)
    }

    @Test
    fun `word too wide even at the smallest size is split at the largest size that fits`() {
        val title = FakeTitle(singleLineUpTo = 10f, splitUpTo = 24.2f)

        assertThat(choose(title)).isEqualTo(24f)
    }

    @Test
    fun `word is only kept whole down to its own limit`() {
        val title = FakeTitle(singleLineUpTo = 17f, splitUpTo = 24.2f)

        assertThat(choose(title, wholeWordMinFontSizeSp = 20f)).isEqualTo(24f)
    }

    @Test
    fun `wrapped name shrinks until both lines fit`() {
        val title = FakeTitle(singleLineUpTo = 12f, wrappedUpTo = 21.3f)

        assertThat(choose(title)).isEqualTo(21f)
    }

    @Test
    fun `name that never fits falls back to the minimum size to ellipsize`() {
        val title = FakeTitle(singleLineUpTo = 10f, wrappedUpTo = 12f)

        assertThat(choose(title)).isEqualTo(16.5f)
    }

    @Test
    fun `search lays out each size at most once`() {
        val title = FakeTitle(singleLineUpTo = 10f, wrappedUpTo = 20.2f)

        choose(title)

        assertThat(title.laidOutAt).containsNoDuplicates()
        assertThat(title.laidOutAt.size).isAtMost(12)
    }

    @Test
    fun `minimum above the maximum keeps the maximum`() {
        val size = chooseWholeWordFontSize(
            maxFontSizeSp = 14f,
            minFontSizeSp = 18f,
            singleLineMinFontSizeSp = 16f,
            wholeWordMinFontSizeSp = 18f,
            stepSp = 0.5f
        ) { WholeWordFit.Overflow }

        assertThat(size).isEqualTo(14f)
    }

    @Test
    fun `line break inside a word splits it`() {
        // "Alternativ" / "e": the line breaker's last resort for a word wider than the line.
        val fit = fitOf("Alternative", lineEnds = listOf(10, 11))

        assertThat(fit).isEqualTo(WholeWordFit.SplitWord)
    }

    @Test
    fun `cjk text may break between any two characters`() {
        // Before a small kana, where a strict line breaker would not break.
        assertThat(isBesideCjkCharacter("チャンス", 1)).isTrue()
        assertThat(isBesideCjkCharacter("사랑해", 2)).isTrue()
        assertThat(isBesideCjkCharacter("Alternative", 10)).isFalse()
        assertThat(isBesideCjkCharacter("Müzik", 5)).isFalse()
    }

    @Test
    fun `line breaks between words or after a hyphen wrap`() {
        assertThat(fitOf("Indie Rock", lineEnds = listOf(6, 10))).isEqualTo(WholeWordFit.Wrapped)
        assertThat(fitOf("Hip-Hop", lineEnds = listOf(4, 7))).isEqualTo(WholeWordFit.Wrapped)
        assertThat(fitOf("Rhythm and Blues", lineEnds = listOf(11, 16)))
            .isEqualTo(WholeWordFit.Wrapped)
    }

    @Test
    fun `one line that is not cut off fits on a single line`() {
        assertThat(fitOf("Alternative", lineEnds = listOf(11))).isEqualTo(WholeWordFit.SingleLine)
    }

    @Test
    fun `cut off or ellipsized titles overflow`() {
        assertThat(fitOf("Indie Rock", lineEnds = listOf(10), didOverflow = true))
            .isEqualTo(WholeWordFit.Overflow)
        assertThat(fitOf("Indie Rock", lineEnds = listOf(10), isLastLineEllipsized = true))
            .isEqualTo(WholeWordFit.Overflow)
        assertThat(fitOf("Rhythm and Blues", lineEnds = listOf(11, 16), isLastLineEllipsized = true))
            .isEqualTo(WholeWordFit.Overflow)
    }

    private fun fitOf(
        text: String,
        lineEnds: List<Int>,
        didOverflow: Boolean = false,
        isLastLineEllipsized: Boolean = false
    ): WholeWordFit {
        val lineBreaks = BreakIterator.getLineInstance().apply { setText(text) }
        return wholeWordFit(
            lineCount = lineEnds.size,
            didOverflow = didOverflow,
            isLastLineEllipsized = isLastLineEllipsized,
            lineEnd = lineEnds::get,
            isBreakAllowed = lineBreaks::isBoundary
        )
    }
}
