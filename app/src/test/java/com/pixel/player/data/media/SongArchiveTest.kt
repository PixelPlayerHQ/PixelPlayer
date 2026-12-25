package com.pixel.player.data.media

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

class SongArchiveTest {

    @TempDir
    lateinit var folder: File

    private val archive get() = File(folder, "songs.zip")

    private fun song(id: String, title: String) = Song.emptySong().copy(id = id, title = title)

    @Test
    fun `songs that can't be read are left out and not counted`() = runTest {
        val songs = listOf(song("1", "Same"), song("2", "On a server"), song("3", "Deleted"), song("4", "same"))

        val written = writeSongArchive(archive, songs) { song ->
            when (song.id) {
                "2" -> null
                "3" -> throw FileNotFoundException()
                else -> shareFileName(song.title, "mp3") to "audio ${song.id}".byteInputStream()
            }
        }

        assertThat(written).isEqualTo(2)
        ZipFile(archive).use { zip ->
            val content = zip.entries().asSequence().associate { it.name to zip.getInputStream(it).reader().readText() }
            assertThat(content).containsExactly("Same.mp3", "audio 1", "same_1.mp3", "audio 4")
        }
    }

    @Test
    fun `no archive is left behind when nothing could be read`() = runTest {
        assertThat(writeSongArchive(archive, listOf(song("1", "A"))) { null }).isEqualTo(0)
        assertThat(archive.exists()).isFalse()
    }

    @Test
    fun `a file that breaks off ends the archive instead of being shared cut off`() = runTest {
        val brokenFile = object : InputStream() {
            override fun read(): Int = throw IOException("gone")
        }

        assertThrows<IOException> {
            writeSongArchive(archive, listOf(song("1", "A"))) { "A.mp3" to brokenFile }
        }
        assertThat(archive.exists()).isFalse()
    }

    @Test
    fun `file names keep the title readable`() {
        assertThat(shareFileName("AC/DC: Live?", "flac")).isEqualTo("AC_DC_ Live_.flac")
        assertThat(shareFileName("  ", "mp3")).isEqualTo("audio.mp3")
    }
}
