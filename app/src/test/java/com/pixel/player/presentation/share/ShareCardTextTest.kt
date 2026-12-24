package com.pixel.player.presentation.share

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ShareCardTextTest {

    @Test
    fun `cardLines drops blank lines, collapses whitespace and caps the count`() {
        val lines = listOf("  first   line ", "", "   ", "second\tline") + List(10) { "extra $it" }

        val result = ShareCardText.cardLines(lines)

        assertThat(result).hasSize(MAX_SHARE_LYRIC_LINES)
        assertThat(result.take(2)).containsExactly("first line", "second line").inOrder()
    }

    @Test
    fun `truncateAtWord keeps short text and cuts long text at a word`() {
        assertThat(ShareCardText.truncateAtWord("short", 10)).isEqualTo("short")

        assertThat(ShareCardText.truncateAtWord("the quick brown fox jumps over", 16)).isEqualTo("the quick brown…")
        assertThat(ShareCardText.truncateAtWord("the quick brown fox jumps over", 14)).isEqualTo("the quick…")
    }

    @Test
    fun `truncateAtWord cuts mid-word when the last space would waste the room`() {
        val cut = ShareCardText.truncateAtWord("a supercalifragilistic", 12)

        assertThat(cut).isEqualTo("a supercali…")
    }

    @Test
    fun `truncation never splits a surrogate pair`() {
        // The emoji takes two chars; a naive cut at 3 would keep only its high surrogate.
        val cut = ShareCardText.truncateAtWord("ab\uD83C\uDFB5cdef", 4)

        assertThat(cut).isEqualTo("ab…")
    }

    @Test
    fun `receipt value stays whole and the label gives way to it`() {
        // Korean and Chinese text is wider per character than the receipt's own font; only the
        // measured widths say what fits.
        val widths = receiptRowWidths(label = 900, value = 200)

        assertThat(widths.value).isEqualTo(200)
        assertThat(widths.label).isEqualTo(800 - 200 - GAP)
        assertThat(widths.leader).isEqualTo(0)
    }

    @Test
    fun `rows stop before the first one that would be cut`() {
        val heights = listOf(10, 10, 10, 10)

        assertThat(wholeRowCount(heights, maxHeight = 40)).isEqualTo(4)
        assertThat(wholeRowCount(heights, maxHeight = 39)).isEqualTo(3)
        assertThat(wholeRowCount(heights, maxHeight = 9)).isEqualTo(0)
    }

    @Test
    fun `heading is left out when no row under it fits`() {
        // Heading, two songs, a space, the next heading, one artist.
        val heights = listOf(10, 10, 10, 4, 10, 10)

        assertThat(wholeRowCount(heights, headings = setOf(0, 3, 4), maxHeight = 54)).isEqualTo(6)
        assertThat(wholeRowCount(heights, headings = setOf(0, 3, 4), maxHeight = 53)).isEqualTo(3)
    }

    @Test
    fun `barcode is deterministic per seed`() {
        val first = ShareCardText.barcodeWidths("Song", 20)

        assertThat(ShareCardText.barcodeWidths("Song", 20)).isEqualTo(first)
        assertThat(ShareCardText.barcodeWidths("Other", 20)).isNotEqualTo(first)
        assertThat(first.all { it in 1..3 }).isTrue()
    }

    private fun receiptRowWidths(label: Int, value: Int) =
        ShareCardText.receiptRowWidths(width = 800, label = label, value = value, gap = GAP, minLeader = 25)

    private fun wholeRowCount(heights: List<Int>, headings: Set<Int> = emptySet(), maxHeight: Int) =
        ShareCardText.wholeRowCount(heights, heights.indices.map { it in headings }, maxHeight)

    private companion object {
        const val GAP = 18
    }
}
