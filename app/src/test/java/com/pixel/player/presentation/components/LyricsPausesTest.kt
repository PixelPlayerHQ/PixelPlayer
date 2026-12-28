package com.pixel.player.presentation.components

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.BackgroundVocals
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.model.SyncedWord
import org.junit.jupiter.api.Test

class LyricsPausesTest {

    private fun line(startMs: Int, text: String = "Line") = SyncedLine(time = startMs, line = text)

    private fun timedLine(startMs: Int, endMs: Int?) = SyncedLine(
        time = startMs,
        line = "Two words",
        words = listOf(
            SyncedWord(startMs, "Two", endTime = startMs + 200),
            SyncedWord(startMs + 300, "words", endTime = endMs)
        )
    )

    private fun gaps(lines: List<SyncedLine>, showBackgroundVocals: Boolean = true): List<Int> =
        resolvePauseGaps(lines, showBackgroundVocals).withIndex().filter { it.value }.map { it.index }

    @Test
    fun `an unusually distant next line starts a paragraph`() {
        assertThat(gaps(listOf(0, 3_000, 6_000, 9_000, 17_000, 20_000, 23_000).map { line(it) })).containsExactly(3)
    }

    @Test
    fun `slow songs do not get space after every line`() {
        assertThat(gaps(List(8) { line(it * 9_000) })).isEmpty()
        assertThat(gaps(listOf(0, 9_000, 18_000, 27_000, 41_000, 50_000).map { line(it) })).isEmpty()
        assertThat(gaps(listOf(0, 9_000, 18_000, 27_000, 46_000, 55_000).map { line(it) })).containsExactly(3)
    }

    @Test
    fun `a fast song needs a real pause and not just twice its short distance`() {
        assertThat(gaps(listOf(0, 1_000, 2_000, 3_000, 5_500, 6_500).map { line(it) })).isEmpty()
    }

    @Test
    fun `too few lines without word timings tell nothing about pauses`() {
        assertThat(gaps(emptyList())).isEmpty()
        assertThat(gaps(listOf(line(0)))).isEmpty()
        assertThat(gaps(listOf(line(0), line(20_000), line(22_000)))).isEmpty()
    }

    @Test
    fun `word timings tell a pause from a long line`() {
        val lines = listOf(
            timedLine(0, 1_900),
            timedLine(2_000, 3_900),
            // Held until the next line starts.
            timedLine(4_000, 11_900),
            timedLine(12_000, 13_000),
            timedLine(17_000, 18_900),
            timedLine(19_000, 20_900)
        )

        assertThat(gaps(lines)).containsExactly(3)
    }

    @Test
    fun `silence after every timed line is the pace of the song`() {
        assertThat(gaps(List(6) { timedLine(it * 6_000, it * 6_000 + 2_000) })).isEmpty()
    }

    @Test
    fun `a last word without an end is judged by the distance between lines`() {
        val starts = listOf(0, 3_000, 6_000, 9_000, 17_000, 20_000)

        assertThat(gaps(starts.map { timedLine(it, endMs = null) })).containsExactly(3)
        // Its last word starts right before the next line, so there is no pause.
        val sungThrough = starts.map { start ->
            if (start != 9_000) return@map timedLine(start, endMs = null)
            SyncedLine(start, "Long line", listOf(SyncedWord(start, "Long"), SyncedWord(16_000, "line")))
        }
        assertThat(gaps(sungThrough)).isEmpty()
    }

    @Test
    fun `lines around an instrumental break get no extra space`() {
        val lines = listOf(line(0), line(3_000), line(6_000), line(9_000), line(12_000, text = ""), line(30_000), line(33_000))

        assertThat(gaps(lines)).isEmpty()
    }

    @Test
    fun `backing vocals fill a pause only while they are shown`() {
        val backed = timedLine(4_000, 5_900).copy(
            background = BackgroundVocals("(ooh)", listOf(SyncedWord(6_000, "(ooh)", endTime = 11_500)))
        )
        val lines = listOf(timedLine(0, 1_900), timedLine(2_000, 3_900), backed, timedLine(12_000, 13_900), timedLine(14_000, 15_900))

        assertThat(gaps(lines, showBackgroundVocals = true)).isEmpty()
        assertThat(gaps(lines, showBackgroundVocals = false)).containsExactly(2)
    }

    @Test
    fun `an instrumental line with hidden backing vocals shows the bubbles`() {
        val backingOnly = line(12_000, text = "").copy(background = BackgroundVocals("(ooh)"))
        val lines = listOf(line(0), line(3_000), line(6_000), line(9_000), backingOnly, line(30_000), line(33_000))

        assertThat(gaps(lines, showBackgroundVocals = true)).containsExactly(4)
        assertThat(gaps(lines, showBackgroundVocals = false)).isEmpty()
    }

    @Test
    fun `a duet pauses once both singers are done`() {
        val lines = listOf(
            timedLine(0, 1_900),
            timedLine(2_000, 9_500),
            timedLine(2_000, 3_000),
            timedLine(10_000, 11_000),
            timedLine(15_000, 16_900),
            timedLine(17_000, 18_900)
        )

        assertThat(gaps(lines)).containsExactly(3)
    }
}
