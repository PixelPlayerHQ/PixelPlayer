package com.pixel.player.presentation.components.player

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.model.SyncedWord
import com.pixel.player.presentation.components.resolveLineEndTimesMs
import com.pixel.player.presentation.components.resolvePauseGaps
import org.junit.jupiter.api.Test

class PlayerLyricsLineTest {

    private fun line(startMs: Int, text: String = "Line") = SyncedLine(time = startMs, line = text)

    private fun timedLine(startMs: Int, endMs: Int) = SyncedLine(
        time = startMs,
        line = "Word",
        words = listOf(SyncedWord(startMs, "Word", endTime = endMs))
    )

    private fun lineAt(lines: List<SyncedLine>, positionMs: Long) = resolvePlayerLyricsLine(
        lines = lines,
        lineEndTimesMs = resolveLineEndTimesMs(lines),
        pauseGaps = resolvePauseGaps(lines, showBackgroundVocals = true),
        showBackgroundVocals = true,
        position = positionMs
    )

    private fun sung(index: Int) = PlayerLyricsLineState(index, isPause = false)

    private fun pause(index: Int) = PlayerLyricsLineState(index, isPause = true)

    @Test
    fun `the song info is shown until the first line`() {
        assertThat(lineAt(listOf(line(5_000)), 4_999)).isNull()
        assertThat(lineAt(listOf(line(5_000)), 5_000)).isEqualTo(sung(0))
        assertThat(lineAt(listOf(line(0, text = ""), line(9_000)), 1_000)).isNull()
    }

    @Test
    fun `a line without word timings stays until the next one starts`() {
        val lines = listOf(line(0), line(3_000), line(30_000))
        assertThat(lineAt(lines, 29_999)).isEqualTo(sung(1))
        assertThat(lineAt(lines, 39_999)).isEqualTo(sung(2))
        assertThat(lineAt(lines, 40_000)).isNull()
    }

    @Test
    fun `a long silence between two lines is a pause`() {
        val lines = listOf(0, 3_000, 6_000, 30_000).map { timedLine(it, it + 2_500) }
        assertThat(lineAt(lines, 8_499)).isEqualTo(sung(2))
        assertThat(lineAt(lines, 8_500)).isEqualTo(pause(2))
        assertThat(lineAt(lines, 30_000)).isEqualTo(sung(3))
    }

    @Test
    fun `a short silence keeps the last line`() {
        val lines = listOf(line(0), line(3_000, text = ""), line(5_000), line(9_000, text = ""), line(20_000))
        assertThat(lineAt(lines, 4_000)).isEqualTo(sung(0))
        assertThat(lineAt(lines, 10_000)).isEqualTo(pause(3))
    }

    @Test
    fun `the song info is back after the last line`() {
        val lines = listOf(0, 3_000).map { timedLine(it, it + 2_500) }
        assertThat(lineAt(lines, 8_499)).isEqualTo(sung(1))
        assertThat(lineAt(lines, 8_500)).isNull()
        assertThat(lineAt(listOf(line(0), line(3_000, text = "")), 4_000)).isNull()
    }

    @Test
    fun `of lines that start together the first one is shown until all of them are over`() {
        val lines = listOf(
            timedLine(0, 2_500), timedLine(3_000, 4_000), timedLine(3_000, 5_500), timedLine(6_000, 8_500), timedLine(30_000, 32_000)
        )
        assertThat(lineAt(lines, 3_000)).isEqualTo(sung(1))
        assertThat(lineAt(lines, 6_000)).isEqualTo(sung(3))

        val endingTogether = listOf(timedLine(0, 2_500), timedLine(3_000, 4_000), timedLine(3_000, 5_500))
        assertThat(lineAt(endingTogether, 8_499)).isNotNull()
        assertThat(lineAt(endingTogether, 8_500)).isNull()
    }
}
