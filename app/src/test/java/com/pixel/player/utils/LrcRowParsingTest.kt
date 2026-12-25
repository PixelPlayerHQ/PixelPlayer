package com.pixel.player.utils

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.SyncedLine
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

class LrcRowParsingTest {

    private fun synced(lrc: String): List<SyncedLine> = requireNotNull(LyricsUtils.parseLyrics(lrc).synced)

    private fun timedText(lrc: String): List<Pair<Int, String>> = synced(lrc).map { it.time to it.line }

    @ParameterizedTest
    @CsvSource(
        "[00:12], 12000",
        "[0:12], 12000",
        "[0:12.50], 12500",
        "[00:12.5], 12500",
        "[00:12.50], 12500",
        "[00:12.500], 12500",
        "[00:12:50], 12500",
        "[99:15.10], 5955100",
        "[100:15.10], 6015100",
        "[100:15], 6015000"
    )
    fun `every form of a time tag is read`(tag: String, expectedMs: Int) {
        assertThat(timedText("${tag}Hello\n[120:00.00]World"))
            .containsExactly(expectedMs to "Hello", 7_200_000 to "World").inOrder()
    }

    @Test
    fun `the app reads back the times it writes for a mix longer than 100 minutes`() {
        val lines = listOf(
            SyncedLine(time = 5_955_100, line = "Before"),
            SyncedLine(time = 6_015_100, line = "After"),
            SyncedLine(time = 6_075_100, line = "Later")
        )

        assertThat(synced(LyricsUtils.toEnhancedLrc(lines))).isEqualTo(lines)
    }

    @Test
    fun `one short time tag in plain lyrics is part of the text`() {
        val lyrics = LyricsUtils.parseLyrics("John [3:16]\nand the choir\n[4:12]")

        assertThat(lyrics.synced).isNull()
        assertThat(lyrics.plain).containsExactly("John [3:16]", "and the choir", "[4:12]").inOrder()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "I love you [x2]",
            "(yeah) [Chorus]",
            "[Chorus: Rihanna]",
            "Hello there [Chorus: all]",
            "[Verse 1]"
        ]
    )
    fun `text around brackets that are no LRC tag is kept`(row: String) {
        assertThat(LyricsUtils.parseLyrics("First line\n$row").plain).containsExactly("First line", row).inOrder()
        assertThat(synced("[00:01.00]First line\n$row").single().line).isEqualTo("First line\n$row")
    }

    @Test
    fun `known headers are never shown whatever their case`() {
        val headers = "[ti:Title]\n[AR: Artist]\n[Length: 03:20]\n[id:\$00000000]\n[#: a comment]\n"

        assertThat(LyricsUtils.parseLyrics(headers + "Sung").plain).containsExactly("Sung")
        assertThat(timedText(headers + "[00:01.00]Sung")).containsExactly(1_000 to "Sung")
    }

    @Test
    fun `unknown headers before the first timed line are not shown`() {
        assertThat(timedText("[x-source: somewhere]\n[00:01.00]Sung")).containsExactly(1_000 to "Sung")
    }

    @ParameterizedTest
    @CsvSource(
        "[offset:+1000], 9000, 9500, 10000",
        "[offset:1000], 9000, 9500, 10000",
        "[OFFSET: -500 ], 10500, 11000, 11500",
        "[offset:0], 10000, 10500, 11000",
        "[offset:abc], 10000, 10500, 11000",
        "[offset:60000], 0, 0, 0"
    )
    fun `a positive offset shows lines, words and backing vocals sooner`(
        header: String,
        expectedLineMs: Int,
        expectedWordMs: Int,
        expectedBackingMs: Int
    ) {
        val lrc = synced("$header\n[00:10.00]<00:10.00>To <00:10.50>fall\n[bg:<00:11.00>(fall)]").single()
        assertThat(lrc.time).isEqualTo(expectedLineMs)
        assertThat(lrc.words!!.last().time).isEqualTo(expectedWordMs)
        assertThat(lrc.background!!.words!!.single().time).isEqualTo(expectedBackingMs)

        val kugou = synced("$header\n[10000,2000]<0,500,0>To <500,500,0>fall").single()
        assertThat(kugou.time).isEqualTo(expectedLineMs)
        assertThat(kugou.words!!.last().time).isEqualTo(expectedWordMs)
    }

    @Test
    fun `lines an offset moves before the start do not become translations`() {
        val lines = synced("[offset:5000]\n[00:01.00]One\n[00:02.00]Two\n[00:06.00]Three")

        assertThat(lines.map { it.line }).containsExactly("One", "Two", "Three").inOrder()
        assertThat(lines.mapNotNull { it.translation }).isEmpty()
    }

    @Test
    fun `a row with several time tags is sung at each of them`() {
        assertThat(timedText("[00:10.00][00:40.00]Chorus\n[00:20.00]Verse\n[01:10.00] [00:55.50]Bridge"))
            .containsExactly(
                10_000 to "Chorus",
                20_000 to "Verse",
                40_000 to "Chorus",
                55_500 to "Bridge",
                70_000 to "Bridge"
            ).inOrder()
    }

    @Test
    fun `what follows a repeated row belongs to every repeat`() {
        val lines = synced(
            """
            [00:10.00][00:40.00]<00:10.00>Sing <00:10.50>along<00:11.00>
            [bg:<00:11.00>(oh)]
            [00:10.00][00:40.00]Canta conmigo
            [00:50.00][01:20.00]
            [bg:<00:50.50>(ooh)]
            [tr:(uh)]
            [00:55.00][01:25.00]First row
            second row
            """.trimIndent()
        )

        val sung = lines.filter { it.line == "Sing along" }
        assertThat(sung.map { it.time }).containsExactly(10_000, 40_000).inOrder()
        assertThat(sung.map { it.words!!.last().time }).containsExactly(10_500, 40_500).inOrder()
        assertThat(sung.map { it.words!!.last().endTime }).containsExactly(11_000, 41_000).inOrder()
        assertThat(sung.map { it.background!!.words!!.single().time }).containsExactly(11_000, 41_000).inOrder()
        assertThat(sung.map { it.translation }).containsExactly("Canta conmigo", "Canta conmigo")

        val breaks = lines.filter { it.line.isEmpty() }
        assertThat(breaks.map { it.background!!.words!!.single().time }).containsExactly(50_500, 80_500).inOrder()
        assertThat(breaks.map { it.translation }).containsExactly("(uh)", "(uh)")
        assertThat(lines.count { it.line == "First row\nsecond row" }).isEqualTo(2)
    }

    @Test
    fun `short repeat tags after a full one are read`() {
        assertThat(timedText("[00:01.00][0:05]Hook [3:16]\n[00:03.00]Verse"))
            .containsExactly(1_000 to "Hook [3:16]", 3_000 to "Verse", 5_000 to "Hook [3:16]").inOrder()
    }

    @Test
    fun `a small file cannot unfold into millions of words`() {
        val tags = (0 until 10_000).joinToString("") { "[%02d:%02d.%02d]".format(it / 6_000, it / 100 % 60, it % 100) }
        val words = "<00:00.00>la ".repeat(6_000)
        val file = "$tags$words\n[bg:$words]\n[05:00.00][06:00.00]<05:00.00>Chorus"
        assertThat(file.length).isLessThan(LyricsImportSecurity.MAX_LYRICS_FILE_BYTES)

        val lines = synced(file)

        assertThat(lines.sumOf { it.words.orEmpty().size + it.background?.words.orEmpty().size }).isEqualTo(12_002)
        assertThat(lines.map { it.time }).containsExactly(0, 300_000, 360_000).inOrder()
    }

    @Test
    fun `bracketed word times do not repeat the line`() {
        assertThat(timedText("[00:10.00][00:10.20]Hello [00:10.80]world")).containsExactly(10_000 to "Hello world")
    }

    @Test
    fun `an untimed row with word times carries on the line`() {
        val line = synced("[00:06.00]<00:06.00>Hello\n<00:07.00>World<00:08.00>").single()

        assertThat(line.line).isEqualTo("Hello World")
        assertThat(line.words!!.map { it.word to it.time }).containsExactly("Hello" to 6_000, "World" to 7_000).inOrder()
        assertThat(line.words!!.last().endTime).isEqualTo(8_000)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "می\u200Cخواهم تو را",
            "ශ්\u200Dරී ලංකා",
            "family \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        ]
    )
    fun `joiners that spell words and emoji survive every format and import`(text: String) {
        assertThat(synced("[00:01.00]$text").single().line).isEqualTo(text)
        assertThat(synced("[00:01.00]<00:01.00>$text").single().words!!.single().word).isEqualTo(text)
        assertThat(LyricsUtils.parseLyrics(text).plain).containsExactly(text)

        val ttml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s">$text</p></div></body></tt>"""
        assertThat(synced(ttml).single().line).isEqualTo(text)

        for ((name, content) in listOf("song.lrc" to "\uFEFF[00:01.00]\u202E$text", "song.ttml" to ttml)) {
            val result = LyricsImportSecurity.validateImportedLyricsFile(name, null, content.byteInputStream())
            assertThat((result as LyricsImportValidationResult.Valid).value.sanitizedContent)
                .isEqualTo("[00:01.00]$text")
        }
    }

    @Test
    fun `plain lyrics keep one empty line between stanzas`() {
        assertThat(LyricsUtils.parseLyrics("\n[by: someone]\n\nOne\nTwo\n\n \n\nThree\n\n").plain)
            .containsExactly("One", "Two", "", "Three").inOrder()
    }

    @Test
    fun `a Kugou line that starts in the first second is enough to tell the format`() {
        assertThat(timedText("[500,2000]<0,300,0>Intro")).containsExactly(500 to "Intro")
        assertThat(LyricsUtils.parseLyrics("[500,2000]").plain).containsExactly("[500,2000]")
    }

    @Test
    fun `Kugou text in front of the first timed word is kept`() {
        val line = synced("[1500,2000]Intro <500,500,0>word<1000,500,0>two").single()

        assertThat(line.line).isEqualTo("Intro word two")
        assertThat(line.words!!.map { it.word to it.time })
            .containsExactly("Intro" to 1_500, "word" to 2_000, "two" to 2_500).inOrder()
    }

    @Test
    fun `Kugou text has the spaces its words are drawn with`() {
        val lyrics = LyricsUtils.parseLyrics(
            "[1000,3000]<0,500,0>Never<500,500,0>gonna<1000,500,0>give\n[5000,1000]<0,500,0>你<500,500,0>好"
        )

        assertThat(lyrics.synced!!.map { it.line }).containsExactly("Never gonna give", "你好").inOrder()
        assertThat(lyrics.plain).containsExactly("Never gonna give", "你好").inOrder()
    }
}
