package com.pixel.player.data.backup.module

import com.pixel.player.data.backup.module.BackupSongResolver.Library
import com.pixel.player.data.cue.cueTrackId
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongSummary
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BackupSongResolverTest {

    private fun song(
        id: Long,
        title: String,
        album: String = "Album",
        duration: Long = 200_000,
        path: String = "/music/$title.mp3"
    ) = SongSummary(id, title, "Artist", album, duration, path)

    private fun meta(
        title: String,
        album: String = "Album",
        duration: Long = 200_000,
        path: String? = null
    ) = BackupSongMetadata(title, "Artist", album, duration, path)

    private fun library(vararg songs: SongSummary) = Library(songs.toList())

    @Test
    fun `a song keeps its id when only its tags were edited since the backup`() {
        val library = library(song(1, "New title", path = "/music/a.mp3"), song(2, "Old title", path = "/music/b.mp3"))

        assertEquals("1", library.resolve("1", meta("Old title", path = "/music/a.mp3")))
    }

    @Test
    fun `another song that took over the id or the path is not the backup's song`() {
        val library = library(song(1, "Other", duration = 90_000, path = "/music/01.mp3"))

        assertNull(library.resolve("1", meta("One")))
        assertNull(library.resolve("5", meta("One", path = "/music/01.mp3")))
    }

    @Test
    fun `the only song with the title and artist is refused when it is another recording`() {
        val library = library(song(7, "Intro", album = "Second album", duration = 40_000))

        assertNull(library.resolve("1", meta("Intro", album = "First album", duration = 95_000)))
        assertEquals("7", library.resolve("1", meta("Intro", album = "First album", duration = 41_000)))
        assertEquals("7", library.resolve("1", meta("Intro", album = "Second album", duration = 95_000)))
        assertEquals("7", library.resolve("1", meta("Intro", album = "", duration = 0)))
    }

    @Test
    fun `copies of a song are told apart by their file`() {
        val library = library(
            song(7, "One", path = "/storage/emulated/0/Music/one.flac"),
            song(8, "One", path = "/storage/emulated/0/Music/one.mp3")
        )

        assertEquals("8", library.resolve("1", meta("One", path = "/storage/ABCD-1234/Music/one.mp3")))
        assertNull(library.resolve("1", meta("One")))
    }

    @Test
    fun `the tracks of an album image are told apart although they share its path`() {
        val image = "/music/album.flac"
        val library = library(
            song(7, "One", duration = 100_000, path = image),
            song(8, "Two", duration = 120_000, path = image),
            song(9, "Three", duration = 120_000, path = image)
        )

        assertEquals("7", library.resolve("1", meta("One", duration = 100_000, path = image)))
        assertEquals("8", library.resolve("2", meta("Two", duration = 120_000, path = image)))
        assertEquals("7", library.resolve("3", meta("Renamed since", duration = 100_000, path = image)))
        assertNull(library.resolve("4", meta("Renamed since", duration = 120_000, path = image)))
    }

    @Test
    fun `songs that left the library but keep their records are described too`() = runTest {
        val musicDao = mockk<MusicDao>()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(song(1, "One"))
        coEvery { musicDao.getRemovedSongSummaries() } returns listOf(song(2, "On the SD card"))

        val metadata = BackupSongResolver(musicDao).metadataFor(listOf("1", "2", "3", "-5"))

        assertEquals(mapOf("1" to "One", "2" to "On the SD card"), metadata.mapValues { it.value.title })
        assertEquals("/music/One.mp3", metadata.getValue("1").path)
    }

    @Test
    fun `a track id that a renumbered sheet gave to another track is not trusted`() {
        val image = "/music/album.flac"
        val first = cueTrackId("sheet|image|1")
        val second = cueTrackId("sheet|image|2")
        val library = library(
            song(first, "New first", duration = 90_000, path = image),
            song(second, "One", duration = 100_000, path = image)
        )

        assertEquals("$second", library.resolve("$first", meta("One", duration = 100_000, path = image)))
        assertNull(library.resolve("$first", meta("Gone", duration = 150_000, path = image)))
        // Also when it is the only track left of its image.
        assertNull(library(song(first, "New first", duration = 90_000, path = image))
            .resolve("$first", meta("One", duration = 100_000, path = image)))
        // Its title was edited since, its length is the same.
        assertEquals("$first", library.resolve("$first", meta("Old name", duration = 90_000, path = image)))
    }
}
