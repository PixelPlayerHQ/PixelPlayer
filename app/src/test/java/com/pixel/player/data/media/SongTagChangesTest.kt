package com.pixel.player.data.media

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SongTagChangesTest {

    /** What [changes] leave of [tags] in TagLib's property map. */
    private fun apply(changes: SongTagChanges, vararg tags: Pair<String, List<String>>): Map<String, List<String>> {
        val fields = PropertyMapFields(tags.associateTo(mutableMapOf()) { (name, values) -> name to values.toTypedArray() })
        fields.applyText(changes.validated().getOrThrow())
        return fields.properties.mapValues { it.value.toList() }
    }

    @Test
    fun `null fields keep every value a file has`() {
        val tags = arrayOf(
            "ARTIST" to listOf("One", "Two"),
            "COMPOSER" to listOf("Composer"),
            "TRACKNUMBER" to listOf("03/12"),
            "LYRICS:ENG" to listOf("Words"),
            "R128_TRACK_GAIN" to listOf("-1234")
        )

        assertEquals(mapOf(*tags, "GENRE" to listOf("Rock")), apply(SongTagChanges(genre = "Rock"), *tags))
    }

    @Test
    fun `clearing a field also removes the names it is read from as a fallback`() {
        val left = apply(
            SongTagChanges(albumArtist = "", lyrics = " ", trackNumber = 0, discNumber = 0, replayGainTrackGainDb = ""),
            "ALBUM ARTIST" to listOf("Old"),
            "BAND" to listOf("Older"),
            "LYRICS:ENG" to listOf("Words"),
            "UNSYNCEDLYRICS" to listOf("Words"),
            "TRACK" to listOf("3/12"),
            "DISCNUMBER" to listOf("1"),
            "REPLAYGAIN_TRACK_GAIN" to listOf("-1 dB"),
            "R128_TRACK_GAIN" to listOf("0"),
            "TITLE" to listOf("Title")
        )

        assertEquals(mapOf("TITLE" to listOf("Title")), left)
    }

    @Test
    fun `a new number keeps a total and never adds one`() {
        assertEquals(mapOf("TRACKNUMBER" to listOf("5/12")), apply(SongTagChanges(trackNumber = 5), "TRACKNUMBER" to listOf("3/12")))
        assertEquals(mapOf("TRACKNUMBER" to listOf("5/12")), apply(SongTagChanges(trackNumber = 5), "TRACK" to listOf("3/12")))
        assertEquals(mapOf("DISCNUMBER" to listOf("2")), apply(SongTagChanges(discNumber = 2), "DISCNUMBER" to listOf("1")))
        assertEquals(mapOf("DISCNUMBER" to listOf("2")), apply(SongTagChanges(discNumber = 2)))
    }

    @Test
    fun `invalid values are refused by name and valid ones are trimmed`() {
        fun error(changes: SongTagChanges) = changes.validated().exceptionOrNull()?.message.orEmpty()

        assertTrue("Title" in error(SongTagChanges(title = " ")))
        assertTrue("Lyrics" in error(SongTagChanges(lyrics = "x".repeat(50_001))))
        assertTrue("Album ReplayGain" in error(SongTagChanges(replayGainAlbumGainDb = "-1234")))
        assertEquals(
            SongTagChanges(title = "New", composer = "", replayGainTrackGainDb = "-6.50 dB"),
            SongTagChanges(title = " New ", composer = " ", replayGainTrackGainDb = "-6,5 db").validated().getOrThrow()
        )
    }
}
