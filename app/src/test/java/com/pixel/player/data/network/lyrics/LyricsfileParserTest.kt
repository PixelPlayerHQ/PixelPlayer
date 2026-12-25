package com.pixel.player.data.network.lyrics

import com.google.common.truth.Truth.assertThat
import com.pixel.player.utils.LyricsUtils
import org.junit.jupiter.api.Test

class LyricsfileParserTest {

    @Test
    fun `word synced lyricsfile becomes enhanced lrc without losing text`() {
        val lyricsfile = """
            version: '1.0'
            metadata:
              title: 'Test song'
            lines:
              - text: 'Hello: world #1'
                start_ms: 1000
                end_ms: 2400
                words:
                  - text: 'Hel'
                    start_ms: 1000
                    end_ms: 1200
                  - text: 'lo '
                    start_ms: 1200
                    end_ms: 1500
                  - text: 'world #1'
                    start_ms: 1500
                    end_ms: 2400
        """.trimIndent()

        val enhancedLrc = LyricsfileParser.toEnhancedLrc(lyricsfile)
        val parsed = LyricsUtils.parseLyrics(enhancedLrc)

        assertThat(enhancedLrc).isNotNull()
        assertThat(parsed.synced).hasSize(1)
        assertThat(parsed.synced!!.single().line).isEqualTo("Hello: world #1")
        assertThat(parsed.synced!!.single().words!!.map { it.time })
            .containsExactly(1000, 1200, 1500).inOrder()
    }

    @Test
    fun `line synced lyricsfile remains usable when words are absent`() {
        val lyricsfile = """
            version: '1.0'
            lines:
              - text: "It's only a line"
                start_ms: 2500
                end_ms: 4000
        """.trimIndent()

        val enhancedLrc = LyricsfileParser.toEnhancedLrc(lyricsfile)
        val parsed = LyricsUtils.parseLyrics(enhancedLrc)

        assertThat(parsed.synced!!.single().time).isEqualTo(2500)
        assertThat(parsed.synced!!.single().line).isEqualTo("It's only a line")
        assertThat(parsed.synced!!.single().words).isNull()
    }

    @Test
    fun `malformed or empty lyricsfile is ignored`() {
        assertThat(LyricsfileParser.toEnhancedLrc("not: [valid")).isNull()
        assertThat(LyricsfileParser.toEnhancedLrc("version: '1.0'\nlines: []")).isNull()
        assertThat(
            LyricsfileParser.toEnhancedLrc(
                "version: '2.0'\nlines:\n  - text: future\n    start_ms: 0",
            ),
        ).isNull()
        assertThat(
            LyricsfileParser.toEnhancedLrc(
                "version: '1.0'\nversion: '1.0'\nlines:\n  - text: dup\n    start_ms: 0",
            ),
        ).isNull()
    }

    @Test
    fun `double quoted escapes and inline comments parse accurately`() {
        val lyricsfile = """
            version: "1.0" # schema version
            lines:
              - text: "Don't stop: \"music\" #1" # trailing comment
                start_ms: 1200
                words:
                  - text: "Don't "
                    start_ms: 1200
                  - text: "stop: \"music\" #1"
                    start_ms: 1800
        """.trimIndent()

        val enhancedLrc = LyricsfileParser.toEnhancedLrc(lyricsfile)
        val parsed = LyricsUtils.parseLyrics(enhancedLrc)

        assertThat(enhancedLrc).isNotNull()
        assertThat(parsed.synced!!.single().line).isEqualTo("Don't stop: \"music\" #1")
        assertThat(parsed.synced!!.single().words!!.map { it.time })
            .containsExactly(1200, 1800).inOrder()
    }

    @Test
    fun `lyricsfile laid out like LRCLIB's with a plain text block is parsed`() {
        val lyricsfile = """
            version: '1.0'
            metadata:
              title: Test song
              artist: Tester
              duration_ms: 9000
              instrumental: false
            lines:
            - text: First line
              start_ms: 1330
              end_ms: 4270
            - text: ''
              start_ms: 4270
            - text: 'Second: line'
              start_ms: 5480
              words:
              - text: 'Second: '
                start_ms: 5480
              - text: line
                start_ms: 6000
            plain: |-
              First line

              Second: line
              # not a comment
              ---
                indented "quoted" back\slash
        """.trimIndent() + "\n"

        assertThat(LyricsfileParser.toEnhancedLrc(lyricsfile))
            .isEqualTo("[00:01.33]First line\n[00:04.27]\n[00:05.48]<00:05.48>Second: <00:06.00>line")
    }

    @Test
    fun `lyricsfile with nothing but breaks counts as not synced`() {
        val breaksOnly = "version: '1.0'\nlines:\n  - text: ''\n    start_ms: 0\n  - text: ' '\n    start_ms: 9000"
        val response = LrcLibResponse(
            id = 1,
            name = "Song",
            artistName = "Artist",
            albumName = "Album",
            duration = 180.0,
            plainLyrics = "Plain words",
            syncedLyrics = null,
            lyricsfile = breaksOnly
        )

        assertThat(LyricsfileParser.toEnhancedLrc(breaksOnly)).isNull()
        assertThat(response.preferredLyricsContent()).isEqualTo("Plain words")
        assertThat(response.hasSyncedContent).isFalse()
        assertThat(response.copy(lyricsfile = breaksOnly.replace("' '", "Sung")).hasSyncedContent).isTrue()
        assertThat(response.copy(syncedLyrics = "[00:01.00]Sung").hasSyncedContent).isTrue()
    }

    @Test
    fun `block text values keep their content and end with their indentation`() {
        val lyricsfile = """
            plain: |
              ignored
            version: "1.0"
            lines:
              - text: |-
                  It's "one" \ # two
                start_ms: 1000
              - text: >-
                  folded
                  line
                start_ms: 2000
              - start_ms: 3000
                text: |2-
                    deep
        """.trimIndent()

        assertThat(LyricsfileParser.toEnhancedLrc(lyricsfile)).isEqualTo(
            "[00:01.00]It's \"one\" \\ # two\n[00:02.00]folded line\n[00:03.00]  deep"
        )
    }
}
