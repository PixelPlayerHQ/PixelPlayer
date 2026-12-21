package com.lostf1sh.pixelplayeross.presentation.share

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
        val cut = ShareCardText.truncateChars("ab\uD83C\uDFB5cdef", 4)

        assertThat(cut).isEqualTo("ab…")
    }

    @Test
    fun `receiptRow is exactly as wide as the receipt`() {
        val rows = listOf(
            ShareCardText.receiptRow("01 Song", "12 plays", 28),
            ShareCardText.receiptRow("01 A very long song title that overflows", "12 plays", 28),
            ShareCardText.receiptRow("TOTAL", "", 28),
            ShareCardText.receiptRow("X", "a value far wider than the receipt", 28),
        )

        rows.forEach { assertThat(it).hasLength(28) }
    }

    @Test
    fun `receiptRow keeps the value whole and shortens the label`() {
        val row = ShareCardText.receiptRow("01 A very long song title that overflows", "12 plays", 28)

        assertThat(row).endsWith(" 12 plays")
        assertThat(row).startsWith("01 A very long so")
        assertThat(row).contains("…")
    }

    @Test
    fun `receiptRow fills the gap with dot leaders`() {
        assertThat(ShareCardText.receiptRow("DATE", "21/12", 16)).isEqualTo("DATE ..... 21/12")
        // Too narrow a gap for leaders stays plain spaces.
        assertThat(ShareCardText.receiptRow("DATE", "21/12", 11)).isEqualTo("DATE  21/12")
    }

    @Test
    fun `receiptCentered pads both sides`() {
        val row = ShareCardText.receiptCentered("HI", 6)

        assertThat(row).isEqualTo("  HI  ")
    }

    @Test
    fun `barcode is deterministic per seed`() {
        val first = ShareCardText.barcodeWidths("Song", 20)

        assertThat(ShareCardText.barcodeWidths("Song", 20)).isEqualTo(first)
        assertThat(ShareCardText.barcodeWidths("Other", 20)).isNotEqualTo(first)
        assertThat(first.all { it in 1..3 }).isTrue()
    }
}
