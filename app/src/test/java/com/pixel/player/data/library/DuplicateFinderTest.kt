package com.pixel.player.data.library

import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DuplicateFinderTest {

    private fun song(id: String, title: String, artist: String, duration: Long, album: String = "Album") = Song(
        id = id,
        title = title,
        artist = artist,
        artistId = 0L,
        album = album,
        albumId = 0L,
        path = "/music/$id.mp3",
        contentUriString = "content://$id",
        albumArtUriString = null,
        duration = duration,
        mimeType = null,
        bitrate = null,
        sampleRate = null,
    )

    private fun findDuplicates(songs: List<Song>, fileSizes: Map<String, Long> = emptyMap()) =
        DuplicateFinder.findDuplicates(songs, fileSize = { fileSizes[it.id] ?: 0L })

    @Test
    fun `untagged tracks of different albums are not duplicates of each other`() {
        val songs = listOf(
            song("1", "Track 01", "<unknown>", 201_000, album = "CD 1"),
            song("2", "Track 01", "Unknown Artist", 201_500, album = "CD 2"),
            song("3", "Track 01", "<unknown>", 202_000, album = "Unknown Album"),
            song("4", "Track 01", "<unknown>", 202_000, album = "Unknown Album"),
        )
        assertTrue(findDuplicates(songs, mapOf("3" to 5_000L, "4" to 5_001L)).isEmpty())
    }

    @Test
    fun `untagged tracks are duplicates in the same album or as identical files`() {
        val songs = listOf(
            song("mp3", "Track 01", "<unknown>", 201_000, album = "CD 1"),
            song("flac", "Track 01", "<unknown>", 201_400, album = "CD 1"),
            song("original", "Track 02", "<unknown>", 180_000, album = "CD 1"),
            song("copy", "Track 02", "<unknown>", 180_000, album = "Backup"),
        )
        val groups = findDuplicates(songs, mapOf("original" to 7_000L, "copy" to 7_000L))
        assertEquals(
            setOf(setOf("mp3", "flac"), setOf("original", "copy")),
            groups.map { group -> group.songs.map { it.id }.toSet() }.toSet()
        )
    }

    @Test
    fun `composed and decomposed accents are the same name`() {
        val songs = listOf(
            song("nfc", "D\u00E9j\u00E0 Vu", "Beyonc\u00E9", 240_000),
            song("nfd", "De\u0301ja\u0300 Vu", "Beyonce\u0301", 240_000),
        )
        assertEquals(1, findDuplicates(songs).size)
    }

    @Test
    fun `no duplicates returns empty`() {
        val songs = listOf(
            song("1", "Alpha", "A", 100_000),
            song("2", "Beta", "B", 100_000),
        )
        assertTrue(findDuplicates(songs).isEmpty())
    }

    @Test
    fun `same title and artist within tolerance are grouped ignoring case and whitespace`() {
        val songs = listOf(
            song("1", "Bohemian Rhapsody", "Queen", 354_000),
            song("2", "bohemian  rhapsody", "queen", 355_000),
            song("3", "Something Else", "Queen", 200_000),
        )
        val groups = findDuplicates(songs)
        assertEquals(1, groups.size)
        assertEquals(setOf("1", "2"), groups.first().songs.map { it.id }.toSet())
    }

    @Test
    fun `same name but durations beyond tolerance are not merged`() {
        val songs = listOf(
            song("studio", "Live Wire", "AC/DC", 300_000),
            song("live", "Live Wire", "AC/DC", 360_000),
        )
        assertTrue(findDuplicates(songs).isEmpty())
    }

    @Test
    fun `groups are ordered by size descending`() {
        val songs = listOf(
            song("a1", "Pair", "X", 100_000),
            song("a2", "Pair", "X", 100_000),
            song("b1", "Trio", "Y", 200_000),
            song("b2", "Trio", "Y", 200_000),
            song("b3", "Trio", "Y", 201_000),
        )
        val groups = findDuplicates(songs)
        assertEquals(2, groups.size)
        assertEquals(3, groups[0].songs.size)
        assertEquals(2, groups[1].songs.size)
    }
}
