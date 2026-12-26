package com.pixel.player.data.worker

import com.pixel.player.data.database.SongEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ScannedSongTest {

    private fun song(trackNumber: Int, discNumber: Int?, title: String = "Title", lyrics: String? = null) = SongEntity(
        id = 1L,
        title = title,
        artistName = "Artist",
        artistId = 1L,
        albumName = "Album",
        albumId = 7L,
        contentUriString = "content://media/external/audio/media/1",
        albumArtUriString = null,
        duration = 1_000L,
        genre = null,
        filePath = "/music/a.mp3",
        parentDirectoryPath = "/music",
        lyrics = lyrics,
        trackNumber = trackNumber,
        discNumber = discNumber
    )

    private fun scanned(entity: SongEntity, readEmbeddedTags: Boolean) = ScannedSong(
        entity = entity,
        artistValues = listOf(entity.artistName),
        readEmbeddedTags = readEmbeddedTags,
        mediaStoreAlbum = entity.albumName
    )

    private fun numbers(scan: ScannedSong, stored: SongEntity): Pair<Int, Int?> =
        scan.mergedWithStored(stored, keepStoredAlbumTags = false).entity.let { it.trackNumber to it.discNumber }

    @Test
    fun `numbers corrected in another tag editor replace the stored ones`() {
        val stored = song(trackNumber = 3, discNumber = 1)

        assertEquals(5 to 2, numbers(scanned(song(5, 2), readEmbeddedTags = true), stored))
        // Not read from the tags, but MediaStore knows them.
        assertEquals(5 to 2, numbers(scanned(song(5, 2), readEmbeddedTags = false), stored))
    }

    @Test
    fun `numbers removed from the tags are removed, but not when the tags weren't read`() {
        val stored = song(trackNumber = 3, discNumber = 1)

        assertEquals(0 to null, numbers(scanned(song(0, null), readEmbeddedTags = true), stored))
        assertEquals(3 to 1, numbers(scanned(song(0, null), readEmbeddedTags = false), stored))
    }

    @Test
    fun `the explicit mark follows the file, but stays when the file wasn't looked through for it`() {
        val stored = song(3, 1).copy(isExplicit = true)
        val unmarked = scanned(song(3, 1), readEmbeddedTags = false)

        fun ScannedSong.isExplicitAfterMerge() =
            mergedWithStored(stored, keepStoredAlbumTags = false).entity.isExplicit

        assertEquals(true, unmarked.isExplicitAfterMerge())
        assertEquals(false, unmarked.copy(readExplicitTag = true).isExplicitAfterMerge())
        assertEquals(false, scanned(song(3, 1), readEmbeddedTags = true).isExplicitAfterMerge())
    }

    @Test
    fun `user edits and unread lyrics survive a scan`() {
        val stored = song(3, 1, title = "My title", lyrics = "Stored lyrics")
            .copy(titleUserEdited = true, artistName = "My artist", artistUserEdited = true)

        val merged = scanned(song(3, 1, title = "File title"), readEmbeddedTags = false)
            .mergedWithStored(stored, keepStoredAlbumTags = false)

        assertEquals("My title", merged.entity.title)
        assertEquals(listOf("My artist"), merged.artistValues)
        assertEquals("Stored lyrics", merged.entity.lyrics)
        assertEquals(7L, merged.previousAlbumId)
    }
}
