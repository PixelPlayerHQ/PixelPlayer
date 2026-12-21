package com.lostf1sh.pixelplayeross.utils

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.utils.EmbeddedLyricsInspector.Result
import org.junit.jupiter.api.Test

class EmbeddedLyricsInspectorTest {

    private fun fields(vararg pairs: Pair<String, String>): Map<String, Array<String>> =
        pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.toTypedArray() }

    // ── Absent: never an accusation ────────────────────────────────────────────────────────

    @Test
    fun noTagData_isAbsent() {
        assertThat(EmbeddedLyricsInspector.inspect(null)).isEqualTo(Result.Absent)
        assertThat(EmbeddedLyricsInspector.inspect(emptyMap())).isEqualTo(Result.Absent)
        assertThat(EmbeddedLyricsInspector.inspect(fields("TITLE" to "Song", "ARTIST" to "Band")))
            .isEqualTo(Result.Absent)
    }

    @Test
    fun blankOrInvisibleField_isAbsent() {
        assertThat(EmbeddedLyricsInspector.inspect(fields("LYRICS" to "   \n  "))).isEqualTo(Result.Absent)
        assertThat(EmbeddedLyricsInspector.inspect(fields("LYRICS" to "\uFEFF\u200B"))).isEqualTo(Result.Absent)
    }

    @Test
    fun lrcHeaderLinesOnly_isAbsent() {
        val headerOnly = "[ti:Some Song]\n[ar:Some Band]\n[offset:0]\n[by:someone]"

        assertThat(EmbeddedLyricsInspector.inspect(fields("LYRICS" to headerOnly))).isEqualTo(Result.Absent)
    }

    @Test
    fun timestampsWithoutAnyText_isAbsent() {
        val emptyLines = "[00:01.00]\n[00:05.00]\n[00:09.00]"

        assertThat(EmbeddedLyricsInspector.inspect(fields("LYRICS" to emptyLines))).isEqualTo(Result.Absent)
    }

    // ── Usable ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun plainLyrics_areUsable() {
        val result = EmbeddedLyricsInspector.inspect(fields("LYRICS" to "line one\nline two"))

        assertThat(result).isInstanceOf(Result.Usable::class.java)
        val usable = result as Result.Usable
        assertThat(usable.lyrics.plain).containsExactly("line one", "line two").inOrder()
        assertThat(usable.lyrics.areFromRemote).isFalse()
        assertThat(usable.rawText).isEqualTo("line one\nline two")
    }

    @Test
    fun syncedLyricsInAnotherField_beatPlainOnes() {
        val result = EmbeddedLyricsInspector.inspect(
            fields(
                "LYRICS" to "plain only",
                "SYNCEDLYRICS" to "[00:01.00]Synced"
            )
        ) as Result.Usable

        assertThat(result.tagKey).isEqualTo("SYNCEDLYRICS")
        assertThat(result.lyrics.synced!!.first().line).isEqualTo("Synced")
    }

    @Test
    fun describedUslTagKeys_areRecognised() {
        // ID3v2 USLT with a description (Picard, Mp3tag) surfaces as LYRICS:<DESC>.
        val result = EmbeddedLyricsInspector.inspect(fields("LYRICS:ENG" to "[00:02.00]Hello")) as Result.Usable

        assertThat(result.tagKey).isEqualTo("LYRICS:ENG")
        assertThat(result.lyrics.synced).isNotEmpty()
    }

    @Test
    fun canonicalKeys_outrankDescribedOnesForEqualContent() {
        val result = EmbeddedLyricsInspector.inspect(
            fields("LYRICS:ENG" to "described words", "LYRICS" to "canonical words")
        ) as Result.Usable

        assertThat(result.tagKey).isEqualTo("LYRICS")
    }

    @Test
    fun secondValueOfMultiValueField_isConsidered() {
        val result = EmbeddedLyricsInspector.inspect(
            fields("LYRICS" to "", "LYRICS" to "second value has the words")
        )

        assertThat(result).isInstanceOf(Result.Usable::class.java)
    }

    @Test
    fun validTtml_isUsable() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
            <p begin="00:00:01.000" end="00:00:03.000">First line</p>
            <p begin="00:00:04.000" end="00:00:06.000">Second line</p>
            </div></body></tt>
        """.trimIndent()

        val result = EmbeddedLyricsInspector.inspect(fields("TTML" to ttml)) as Result.Usable

        assertThat(result.lyrics.synced!!.map { it.line }).containsExactly("First line", "Second line").inOrder()
    }

    @Test
    fun usableField_winsOverABrokenOne() {
        val brokenTtml = """<tt xmlns="http://www.w3.org/ns/ttml"><body></body></tt>"""

        val result = EmbeddedLyricsInspector.inspect(
            fields("TTML" to brokenTtml, "UNSYNCEDLYRICS" to "real words here")
        )

        assertThat(result).isInstanceOf(Result.Usable::class.java)
    }

    // ── No false positives on ordinary lyrics ──────────────────────────────────────────────

    @Test
    fun lyricsStartingWithASectionMarker_areNotMistakenForStructuredData() {
        val result = EmbeddedLyricsInspector.inspect(
            fields("LYRICS" to "[Verse 1]\nWalking down the road\n[Chorus]\nSing it loud")
        )

        assertThat(result).isInstanceOf(Result.Usable::class.java)
    }

    @Test
    fun lyricsContainingAStrayReplacementCharacter_areStillUsable() {
        val result = EmbeddedLyricsInspector.inspect(
            fields("LYRICS" to "Caf\uFFFD au lait tonight\nand we dance until the morning light")
        )

        assertThat(result).isInstanceOf(Result.Usable::class.java)
    }

    @Test
    fun lyricsWrappedInItalicTags_areNotTreatedAsXmlDocuments() {
        val result = EmbeddedLyricsInspector.inspect(fields("LYRICS" to "<i>la la la\nla la la</i>"))

        assertThat(result).isInstanceOf(Result.Usable::class.java)
    }

    @Test
    fun cjkLyrics_areUsable() {
        val result = EmbeddedLyricsInspector.inspect(fields("LYRICS" to "[00:01.00]夜に駆ける"))

        assertThat(result).isInstanceOf(Result.Usable::class.java)
    }

    // ── Unusable: present and demonstrably broken ──────────────────────────────────────────

    @Test
    fun ttmlThatCannotBeParsed_isAParseError() {
        val ttml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div></div></body></tt>"""

        val result = EmbeddedLyricsInspector.inspect(fields("TTML" to ttml)) as Result.Unusable

        assertThat(result.kind).isEqualTo(EmbeddedLyricsIssueKind.PARSE_ERROR)
        assertThat(result.formatLabel).isEqualTo("TTML")
        assertThat(result.tagKey).isEqualTo("TTML")
    }

    @Test
    fun jsonPayload_isAnUnsupportedFormat() {
        val json = """{"lyrics":{"lines":[{"startTimeMs":"1000","words":"hello"}]}}"""

        val result = EmbeddedLyricsInspector.inspect(fields("LYRICS" to json)) as Result.Unusable

        assertThat(result.kind).isEqualTo(EmbeddedLyricsIssueKind.UNSUPPORTED_FORMAT)
        assertThat(result.formatLabel).isEqualTo("JSON")
    }

    @Test
    fun nonTtmlXmlDocument_isAnUnsupportedFormat() {
        val xml = """<?xml version="1.0"?><lyrics><line t="1">hello</line></lyrics>"""

        val result = EmbeddedLyricsInspector.inspect(fields("LYRICS" to xml)) as Result.Unusable

        assertThat(result.kind).isEqualTo(EmbeddedLyricsIssueKind.UNSUPPORTED_FORMAT)
        assertThat(result.formatLabel).isEqualTo("XML")
    }

    @Test
    fun mostlyUndecodableBytes_areCorrupted() {
        val garbage = "\uFFFD\uFFFD\u0000\uFFFD\uFFFD\u0001\uFFFD\uFFFD\uFFFD\u0002ab\uFFFD\uFFFD"

        val result = EmbeddedLyricsInspector.inspect(fields("LYRICS" to garbage)) as Result.Unusable

        assertThat(result.kind).isEqualTo(EmbeddedLyricsIssueKind.CORRUPTED)
        assertThat(result.snippet).doesNotContain("\u0000")
        assertThat(result.snippet).contains("\\u0000")
    }

    @Test
    fun snippet_isCappedAndKeepsPrintableText() {
        val json = """{"lyrics":"${"x".repeat(1_000)}"}"""

        val result = EmbeddedLyricsInspector.inspect(fields("LYRICS" to json)) as Result.Unusable

        assertThat(result.snippet.length).isAtMost(200)
        assertThat(result.contentLength).isEqualTo(json.length)
        assertThat(result.snippet).startsWith("{\"lyrics\"")
    }

    // ── Key matching ───────────────────────────────────────────────────────────────────────

    @Test
    fun isLyricsKey_acceptsLyricsVariantsOnly() {
        listOf(
            "LYRICS", "lyrics", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "UNSYNCED LYRICS",
            "LYRICS:ENG", "LYRICS-ENG", "LYRICS_SYNCED", "TTML"
        ).forEach { assertThat(EmbeddedLyricsInspector.isLyricsKey(it)).isTrue() }

        listOf("TITLE", "LYRICIST", "LYRICSTEXT", "COMMENT", "ARTIST", "ALBUM")
            .forEach { assertThat(EmbeddedLyricsInspector.isLyricsKey(it)).isFalse() }
    }

    @Test
    fun pickRawField_prefersATimestampedFieldWithoutParsing() {
        val picked = EmbeddedLyricsInspector.pickRawField(
            fields(
                "LYRICS" to "plain text",
                "SYNCEDLYRICS" to "[00:03.00]synced text"
            )
        )

        assertThat(picked).isEqualTo("[00:03.00]synced text")
    }

    @Test
    fun pickRawField_fallsBackToFirstNonBlankValue() {
        val picked = EmbeddedLyricsInspector.pickRawField(
            fields("LYRICS" to " ", "UNSYNCEDLYRICS" to "just words")
        )

        assertThat(picked).isEqualTo("just words")
        assertThat(EmbeddedLyricsInspector.pickRawField(fields("TITLE" to "x"))).isNull()
    }

    @Test
    fun pickRawField_skipsPayloadsThatAreNotLyrics() {
        val json = """{"lyrics":{"lines":[{"startTimeMs":"1000","words":"hello"}]}}"""

        assertThat(
            EmbeddedLyricsInspector.pickRawField(fields("LYRICS" to json, "UNSYNCEDLYRICS" to "real words"))
        ).isEqualTo("real words")
        assertThat(EmbeddedLyricsInspector.pickRawField(fields("LYRICS" to json))).isNull()
    }
}
