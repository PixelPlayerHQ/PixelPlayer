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
    fun `folders full of songs are not searched, but box sets with an image per disc are`() {
        val song = 4 * 60_000L
        val image = 50 * 60_000L

        assertTrue(mayHoldCueImage(listOf(image)))
        assertTrue(mayHoldCueImage(List(4) { song }))
        assertFalse(mayHoldCueImage(List(12) { song }))
        assertTrue(mayHoldCueImage(List(10) { image }))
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

    @Test
    fun `a file named in another folder is only looked for there`() {
        val own = "/Music/Album/image.flac"
        val named = "/Music/Album/Disc2/image.flac"

        assertEquals(named, resolveCueImagePath("Disc2/image.flac", "/Music/Album", listOf(own, named)))
        assertEquals(named, resolveCueImagePath("disc2\\image.wav", "/Music/Album", listOf(own, named)))
        assertNull(resolveCueImagePath("Disc2/image.flac", "/Music/Album", listOf(own)))
        assertNull(resolveCueImagePath("Disc2/image.wav", "/Music/Album", listOf(own)))
        assertNull(resolveCueImagePath("image.flac", "/Music/Album", listOf(named)))
    }

    @Test
    fun `a full path from another computer names the file next to the sheet`() {
        val paths = listOf("/Music/Album/Album.flac")

        assertEquals(paths.single(), resolveCueImagePath("C:\\Rips\\Album.wav", "/Music/Album", paths))
        assertEquals(paths.single(), resolveCueImagePath("/home/me/Album.flac", "/Music/Album", paths))
    }
}
