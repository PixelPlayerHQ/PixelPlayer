package com.pixel.player.data.database

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The columns lists are sorted and searched by, as Room reads them from an entity it writes. */
class FoldedNameColumnsTest {

    private val song = SongEntity(
        id = 1L,
        title = "Çiçek",
        artistName = "Şebnem Ferah",
        artistId = 1L,
        albumName = "Kadın",
        albumId = 1L,
        contentUriString = "content://media/external/audio/media/1",
        albumArtUriString = null,
        duration = 1_000L,
        genre = null,
        filePath = "/music/a.opus",
        parentDirectoryPath = "/music"
    )

    @Test
    fun `renaming a stored song folds the new name`() {
        val stored = song.copy().apply { titleFolded = "cicek" }

        assertEquals("istanbul", stored.copy(title = "İstanbul").titleFolded)
    }

    @Test
    fun `renaming a stored song changes what its copies are found by`() {
        val stored = song.copy(title = "Çiçek (Remastered 2011)").apply { titleKey = "other" }

        assertEquals("cicek", stored.copy(title = "Çiçek (Official Video)").titleKey)
    }

    @Test
    fun `an album without an album artist is sorted under its artist`() {
        val album = AlbumEntity(1L, "Kadın", "Şebnem Ferah", 1L, null, 1, 0L, 1996)

        assertEquals("sebnem ferah", album.albumArtistFolded)
        assertEquals("sebnem ferah", album.copy(albumArtist = " ").albumArtistFolded)
        assertEquals("cesitli", album.copy(albumArtist = "Çeşitli").albumArtistFolded)
    }
}
