package com.pixel.player.utils

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TtmlWhitespaceRegressionTest {

    private fun parse(body: String) = requireNotNull(
        LyricsUtils.parseLyrics(
            """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s">$body</p></div></body></tt>"""
        ).synced
    ).single()

    @Test
    fun whitespaceOnlyTimedSpan_separatesWordsWithoutAddingATimedWord() {
        val line = parse("""<span begin="1s">Hello</span><span begin="1.2s"> </span><span begin="1.5s">world</span>""")

        assertEquals("Hello world", line.line)
        assertEquals(listOf("Hello", "world"), line.words!!.map { it.word })
        assertEquals(listOf(1000, 1500), line.words!!.map { it.time })
        assertEquals(listOf(true, true), line.words!!.map { it.startsNewWord })
    }

    @Test
    fun xmlWhitespaceBetweenSpans_isNotLost() {
        val line = parse("<span begin=\"1s\">Hello</span>\n\t<span begin=\"1.5s\">world</span>")

        assertEquals("Hello world", line.line)
        assertEquals(listOf(true, true), line.words!!.map { it.startsNewWord })
    }

    @Test
    fun adjoiningSyllablesAndCjk_doNotGainSpaces() {
        val line = parse("""<span begin="1s">to</span><span begin="1.2s">gether </span><span begin="1.5s">世界</span>""")

        assertEquals("together 世界", line.line)
        assertEquals(listOf(true, false, true), line.words!!.map { it.startsNewWord })
        assertEquals("世界", parse("""<span begin="1s">世</span><span begin="1.5s">界</span>""").line)
    }

    @Test
    fun nestedWhitespaceAndNonBreakingSpaces_survive() {
        val line = parse("""<span><span begin="1s">Hello</span><span> </span><span begin="1.5s">world&#160;!</span></span>""")

        assertEquals("Hello world\u00a0!", line.line)
    }

    @Test
    fun prettyPrintedSpansWithTrailingSpaces_doNotDoubleTheSeparator() {
        val line = parse(
            """
            
                <span begin="1s" end="1.3s">When </span>
                <span begin="1.3s" end="1.5s">I </span>
                <span begin="1.6s" end="2s">talk</span>
            
            """.trimIndent()
        )

        assertEquals("When I talk", line.line)
        assertEquals(listOf("When", "I", "talk"), line.words!!.map { it.word })
        assertEquals(listOf(true, true, true), line.words!!.map { it.startsNewWord })
        // "When" ends exactly where "I" starts, so its closing tag is folded away as redundant.
        assertEquals(listOf(null, 1500, 2000), line.words!!.map { it.endTime })
    }

    @Test
    fun oversizedAndDeeplyNestedTtml_areSafelyBounded() {
        val oversized = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1s\">" +
            "a".repeat(LyricsImportSecurity.MAX_TTML_FILE_BYTES) + "</p></div></body></tt>"
        assertEquals(null, TtmlLyricsParser.parseToEnhancedLrc(oversized))

        val depth = 100
        val nested = buildString {
            append("<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1s\">")
            repeat(depth) { append("<span>") }
            append("deep")
            repeat(depth) { append("</span>") }
            append("<span begin=\"1s\">top</span></p></div></body></tt>")
        }
        val parsed = TtmlLyricsParser.parseToEnhancedLrc(nested)
        assertEquals("[00:01.00]<00:01.00>top", parsed)
    }
}
