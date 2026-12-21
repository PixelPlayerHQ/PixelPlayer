package com.lostf1sh.pixelplayeross.data.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SongArtistCreditTest {
    @Test
    fun `partial name matches do not hide a guest credit`() {
        assertEquals("Anna, Ann", Song.emptySong().copy(artist = "Anna", artists = listOf(ArtistRef(1, "Anna", true), ArtistRef(2, "Ann"))).displayArtist)
    }

    @Test
    fun `escaped separators do not appear in the subtitle`() {
        assertEquals("Artist & Band", Song.emptySong().copy(artist = "Artist \\\\& Band", artists = listOf(ArtistRef(1, "Artist & Band", true))).displayArtist)
    }
    @Test
    fun `song subtitles preserve original collaboration punctuation`() {
        val song = Song.emptySong().copy(
            artist = "Artist A & Artist B",
            artists = listOf(ArtistRef(1, "Artist A", true), ArtistRef(2, "Artist B"))
        )
        assertEquals("Artist A & Artist B", song.displayArtist)
        assertEquals(1L, song.primaryArtist.id)
    }

    @Test
    fun `title guests and legacy primary-only credits are included in subtitles`() {
        val song = Song.emptySong().copy(
            artist = "Drake",
            artists = listOf(ArtistRef(2, "Rihanna"), ArtistRef(1, "Drake", true))
        )
        assertEquals("Drake, Rihanna", song.displayArtist)
    }

    @Test
    fun `unknown raw credit gives way to real performers`() {
        assertEquals("Guest", Song.emptySong().copy(artist = "Unknown Artist", artists = listOf(ArtistRef(1, "Guest"))).displayArtist)
    }
}
