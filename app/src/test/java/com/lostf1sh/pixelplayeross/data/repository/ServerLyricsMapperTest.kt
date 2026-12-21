package com.lostf1sh.pixelplayeross.data.repository

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.network.jellyfin.JellyfinResponseParser
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLyricAgent
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLyricCue
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLyricCueLine
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLyricLine
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicStructuredLyrics
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test

class ServerLyricsMapperTest {

    @Test
    fun `synced subsonic lyrics keep line timing with the offset applied`() {
        val sooner = SubsonicStructuredLyrics(
            lang = "eng",
            synced = true,
            offsetMs = 100,
            lines = listOf(
                SubsonicLyricLine("It's bugging me", startMs = 1_000),
                SubsonicLyricLine("Grating me", startMs = 2_500)
            )
        )
        val later = sooner.copy(offsetMs = -250)

        val lyrics = sooner.toAppLyrics()!!

        assertThat(lyrics.synced!!.map { it.time }).containsExactly(900, 2_400).inOrder()
        assertThat(lyrics.synced!!.map { it.line }).containsExactly("It's bugging me", "Grating me").inOrder()
        assertThat(later.toAppLyrics()!!.synced!!.map { it.time }).containsExactly(1_250, 2_750).inOrder()
    }

    @Test
    fun `unsynced subsonic lyrics become plain lines`() {
        val lyrics = SubsonicStructuredLyrics(
            lang = "xxx",
            synced = false,
            lines = listOf(SubsonicLyricLine("Verse one"), SubsonicLyricLine("Verse two"))
        ).toAppLyrics()!!

        assertThat(lyrics.synced).isNull()
        assertThat(lyrics.plain).containsExactly("Verse one", "Verse two").inOrder()
    }

    @Test
    fun `blank or non-lyric server text gives no lyrics`() {
        val blank = SubsonicStructuredLyrics(lang = null, synced = false, lines = listOf(SubsonicLyricLine(" ")))
        val json = blank.copy(lines = listOf(SubsonicLyricLine("""{"lyrics": "not shown"}""")))

        assertThat(blank.toAppLyrics()).isNull()
        assertThat(json.toAppLyrics()).isNull()
    }

    @Test
    fun `enhanced cue lines give word timing, word breaks and singer numbers`() {
        val lyrics = SubsonicStructuredLyrics(
            lang = "eng",
            synced = true,
            offsetMs = 200,
            lines = listOf(
                SubsonicLyricLine("You and I", startMs = 1_000),
                SubsonicLyricLine("Under this sky", startMs = 4_000)
            ),
            agents = listOf(SubsonicLyricAgent("lead", role = "main"), SubsonicLyricAgent("guest", role = "voice")),
            cueLines = listOf(
                // Whole words without their spaces: the byte offsets show the breaks.
                SubsonicLyricCueLine(
                    index = 0, value = "You and I", agentId = "lead",
                    cues = listOf(
                        SubsonicLyricCue("You", startMs = 1_000, endMs = 1_800, byteStart = 0, byteEnd = 3),
                        SubsonicLyricCue("and", startMs = 1_800, endMs = 2_400, byteStart = 4, byteEnd = 7),
                        SubsonicLyricCue("I", startMs = 2_400, endMs = 3_200, byteStart = 8, byteEnd = 8)
                    )
                ),
                // Syllables, with the space carried at the end of a cue.
                SubsonicLyricCueLine(
                    index = 1, value = "Under this sky", agentId = "guest",
                    cues = listOf(
                        SubsonicLyricCue("Un", startMs = 4_000, endMs = 4_800, byteStart = 0, byteEnd = 1),
                        SubsonicLyricCue("der ", startMs = 4_800, endMs = 5_400, byteStart = 2, byteEnd = 5),
                        SubsonicLyricCue("this ", startMs = 5_400, endMs = 5_900, byteStart = 6, byteEnd = 10),
                        SubsonicLyricCue("sky", startMs = 5_900, endMs = 7_000, byteStart = 11, byteEnd = 13)
                    )
                )
            )
        ).toAppLyrics()!!

        val (first, second) = lyrics.synced!!
        assertThat(first.line).isEqualTo("You and I")
        assertThat(first.voice).isEqualTo(1)
        assertThat(first.words!!.map { it.word }).containsExactly("You", "and", "I").inOrder()
        assertThat(first.words!!.map { it.time }).containsExactly(800, 1_600, 2_200).inOrder()
        assertThat(first.words!!.all { it.startsNewWord }).isTrue()
        assertThat(second.line).isEqualTo("Under this sky")
        assertThat(second.voice).isEqualTo(2)
        assertThat(second.words!!.map { it.word }).containsExactly("Un", "der", "this", "sky").inOrder()
        assertThat(second.words!!.map { it.startsNewWord }).containsExactly(true, false, true, true).inOrder()
    }

    @Test
    fun `separate whitespace cues split words in scripts without spaces in cues`() {
        val lyrics = SubsonicStructuredLyrics(
            lang = "ko",
            synced = true,
            lines = listOf(SubsonicLyricLine("눈을 뜬", startMs = 2_740)),
            cueLines = listOf(
                SubsonicLyricCueLine(
                    index = 0, value = "눈을 뜬",
                    cues = listOf(
                        SubsonicLyricCue("눈", startMs = 2_740, endMs = 3_010, byteStart = 0, byteEnd = 2),
                        SubsonicLyricCue("을", startMs = 3_010, endMs = 3_170, byteStart = 3, byteEnd = 5),
                        SubsonicLyricCue(" ", startMs = 3_170, endMs = 3_580, byteStart = 6, byteEnd = 6),
                        SubsonicLyricCue("뜬", startMs = 3_580, endMs = 4_100, byteStart = 7, byteEnd = 9)
                    )
                )
            )
        ).toAppLyrics()!!

        val line = lyrics.synced!!.single()
        assertThat(line.line).isEqualTo("눈을 뜬")
        assertThat(line.words!!.map { it.word to it.startsNewWord })
            .containsExactly("눈" to true, "을" to false, "뜬" to true).inOrder()
    }

    @Test
    fun `jellyfin lyrics are parsed from ticks with offset and word cues`() {
        val json = JSONObject()
            .put("Metadata", JSONObject().put("Offset", 1_000_000L).put("IsSynced", true))
            .put(
                "Lyrics",
                JSONArray()
                    .put(
                        JSONObject().put("Text", "Hello world").put("Start", 10_000_000L).put(
                            "Cues",
                            JSONArray()
                                .put(cue(position = 0, end = 6, startTicks = 10_000_000L, endTicks = 15_000_000L))
                                .put(cue(position = 6, end = 11, startTicks = 15_000_000L, endTicks = 20_000_000L))
                        )
                    )
                    .put(
                        // A line without word tags: Jellyfin times it as one cue over the whole line.
                        JSONObject().put("Text", "Second line").put("Start", 30_000_000L).put(
                            "Cues",
                            JSONArray().put(cue(position = 0, end = 11, startTicks = 30_000_000L, endTicks = null))
                        )
                    )
            )

        val parsed = JellyfinResponseParser.parseLyrics(json)
        val lyrics = parsed.toAppLyrics()!!

        assertThat(parsed.offsetMs).isEqualTo(100L)
        assertThat(parsed.lines.map { it.startMs }).containsExactly(1_000L, 3_000L).inOrder()
        val (first, second) = lyrics.synced!!
        assertThat(first.time).isEqualTo(900)
        assertThat(first.line).isEqualTo("Hello world")
        assertThat(first.words!!.map { Triple(it.word, it.time, it.startsNewWord) })
            .containsExactly(Triple("Hello", 900, true), Triple("world", 1_400, true)).inOrder()
        assertThat(second.time).isEqualTo(2_900)
        assertThat(second.words).isNull()
    }

    @Test
    fun `jellyfin lyrics without start times are plain`() {
        val json = JSONObject().put(
            "Lyrics",
            JSONArray().put(JSONObject().put("Text", "First")).put(JSONObject().put("Text", "Second"))
        )

        val lyrics = JellyfinResponseParser.parseLyrics(json).toAppLyrics()!!

        assertThat(lyrics.synced).isNull()
        assertThat(lyrics.plain).containsExactly("First", "Second").inOrder()
    }

    private fun cue(position: Int, end: Int, startTicks: Long, endTicks: Long?) = JSONObject()
        .put("Position", position)
        .put("EndPosition", end)
        .put("Start", startTicks)
        .apply { if (endTicks != null) put("End", endTicks) else put("End", JSONObject.NULL) }
}
