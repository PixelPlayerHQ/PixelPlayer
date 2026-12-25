package com.pixel.player.utils

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Lyrics
import org.junit.jupiter.api.Test

class LyricsFileFormatTest {

    private val source = """
        [00:02.00]v1:<00:02.00>There's <00:02.60>a <00:03.00>whis<00:03.40>per<00:03.80>
        [bg:<00:04.00>(whis<00:04.40>per)<00:05.00>]
        [00:02.00]Hay un susurro
        [00:07.00]
        [00:09.00]v2:<00:09.00>Left <00:09.40>behind
        an untimed row
    """.trimIndent()

    private val lyrics = LyricsUtils.parseLyrics(source)

    /** What the app shows after [lyrics] are saved in [format] and the file is imported again. */
    private fun savedAndImported(format: LyricsFileFormat): Lyrics {
        val file = LyricsUtils.toLrcString(lyrics, format)
        val result = LyricsImportSecurity.validateImportedLyricsFile("song.lrc", "text/plain", file.byteInputStream())
        return (result as LyricsImportValidationResult.Valid).value.parsedLyrics
    }

    @Test
    fun `word by word lyrics read back with every word time`() {
        assertThat(LyricsUtils.hasWordTimings(lyrics)).isTrue()
        assertThat(savedAndImported(LyricsFileFormat.WORD_SYNCED)).isEqualTo(lyrics)
    }

    @Test
    fun `word times keep their milliseconds`() {
        val lines = LyricsUtils.parseLyrics("[00:01.001]<00:01.001>Hey<00:01.009> <00:01.250>you").synced!!

        val saved = LyricsUtils.toLrcString(Lyrics(synced = lines), LyricsFileFormat.WORD_SYNCED)

        assertThat(saved).isEqualTo("[00:01.001]<00:01.001>Hey<00:01.009> <00:01.25>you")
        assertThat(LyricsUtils.parseLyrics(saved).synced).isEqualTo(lines)
    }

    @Test
    fun `lines an offset moves before the start are read back as lines of their own`() {
        val shifted = LyricsUtils.parseLyrics(
            "[offset:5000]\n[00:01.00]<00:01.00>One <00:01.50>more\n[00:02.00]<00:02.00>Two <00:06.00>late\n[00:05.00]Three\n[00:07.00]Four"
        )
        val lines = shifted.synced!!
        assertThat(lines.map { it.time }).isInStrictOrder()
        assertThat(lines[1].words!!.last().time).isEqualTo(1_000)
        assertThat(lines.last().time).isEqualTo(2_000)

        for (format in listOf(LyricsFileFormat.WORD_SYNCED, LyricsFileFormat.LINE_SYNCED)) {
            val readBack = LyricsUtils.parseLyrics(LyricsUtils.toLrcString(shifted, format)).synced!!
            assertThat(readBack.map { it.line to it.translation })
                .containsExactly("One more" to null, "Two late" to null, "Three" to null, "Four" to null).inOrder()
        }
        assertThat(LyricsUtils.parseLyrics(LyricsUtils.toLrcString(shifted, LyricsFileFormat.WORD_SYNCED)).synced)
            .isEqualTo(lines)
    }

    @Test
    fun `line by line lyrics have no word tags and keep everything else`() {
        assertThat(LyricsUtils.toLrcString(lyrics, LyricsFileFormat.LINE_SYNCED)).doesNotContain("<")

        val readBack = savedAndImported(LyricsFileFormat.LINE_SYNCED)
        assertThat(LyricsUtils.hasWordTimings(readBack)).isFalse()
        assertThat(readBack.synced!!.map { listOf(it.time, it.line, it.translation, it.voice, it.background?.text) })
            .isEqualTo(lyrics.synced!!.map { listOf(it.time, it.line, it.translation, it.voice, it.background?.text) })
    }

    @Test
    fun `plain text keeps every sung row and leaves translations out`() {
        assertThat(LyricsUtils.toLrcString(lyrics, LyricsFileFormat.PLAIN))
            .isEqualTo("There's a whisper\n\nLeft behind\nan untimed row")
    }
}
