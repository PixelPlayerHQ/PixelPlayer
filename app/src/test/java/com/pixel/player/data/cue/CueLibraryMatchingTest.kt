package com.pixel.player.data.cue

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CueLibraryMatchingTest {

    @Test
    fun `an exact file name wins over another extension`() {
        val paths = listOf("/Music/Album/Album.flac", "/Music/Album/Album.wav")

        assertEquals(
            "/Music/Album/Album.wav",
            resolveCueImagePath("Album.wav", "/Music/Album", paths),
        )
    }

    @Test
    fun `a stale extension falls back to a single file with the same name`() {
        val paths = listOf("/Music/Album/Album.flac", "/Music/Album/cover.jpg")

        assertEquals(
            "/Music/Album/Album.flac",
            resolveCueImagePath("Album.wav", "/Music/Album", paths),
        )
        assertEquals(
            "/Music/Album/Album.flac",
            resolveCueImagePath("sub/../Album.wav", "/Music/Album", paths),
        )
    }

    @Test
    fun `several files with the same name are not guessed`() {
        val paths = listOf("/Music/Album/Album.flac", "/Music/Album/Album.mp3")

        assertNull(resolveCueImagePath("Album.wav", "/Music/Album", paths))
    }

    @Test
    fun `only files split into several tracks are claimed`() {
        val single = CueParser.parse(
            """
            FILE "01.flac" WAVE
              TRACK 01 AUDIO
                INDEX 01 00:00:00
            """.trimIndent()
        )!!
        val multi = CueParser.parse(
            """
            FILE "album.flac" WAVE
              TRACK 01 AUDIO
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                INDEX 01 03:00:00
            """.trimIndent()
        )!!

        assertFalse(shouldClaimCueFile(single.files.single()))
        assertTrue(shouldClaimCueFile(multi.files.single()))
    }
}
