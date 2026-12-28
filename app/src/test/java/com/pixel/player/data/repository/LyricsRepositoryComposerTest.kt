package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.network.lyrics.LrcLibResponse
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/** Searching for the composer when LRCLIB has nothing under the artist. */
class LyricsRepositoryComposerTest {

    private val song = lyricsSong("301", "Ya Taiba", "Singer")

    /** LRCLIB listing [records], each found only when its artist is asked for. */
    private fun lrcLibWith(vararg records: LrcLibResponse) = FakeLrcLib { query ->
        records.filter { it.artistName in listOfNotNull(query.text, query.artist).joinToString(" ") }
    }

    /** The artists asked for, in order and without repeats. */
    private val FakeLrcLib.artists: List<String> get() = queries.mapNotNull { it.artist }.distinct()

    @Test
    fun `the composer is searched for once the artist had no match`() = runTest {
        val lrcLib = lrcLibWith(lrcLibRecord("Ya Taiba", "Poet"))
        val repository = lyricsRepository(lrcLib = lrcLib, composers = listOf("Poet"))

        assertThat(repository.lyricsFor(song).firstLine()).isEqualTo("First line")
        assertThat(lrcLib.artists).containsExactly("Singer", "Poet").inOrder()
        assertThat(repository.fetchFromRemote(song, replaced = null).isSuccess).isTrue()
        assertThat(repository.searchRemote(song).getOrThrow().second.map { it.record.artistName }).containsExactly("Poet")
    }

    @Test
    fun `a match under the artist reads no composer and sends no further request`() = runTest {
        val lrcLib = lrcLibWith(lrcLibRecord("Ya Taiba", "Singer"), lrcLibRecord("Ya Taiba", "Poet"))
        var composerReads = 0
        fun repository() = lyricsRepository(lrcLib = lrcLib).apply {
            composersReader = {
                composerReads++
                listOf("Poet")
            }
        }

        assertThat(repository().lyricsFor(song)).isNotNull()
        assertThat(repository().fetchFromRemote(song, replaced = null).isSuccess).isTrue()
        assertThat(repository().searchRemote(song).getOrThrow().second.map { it.record.artistName }).containsExactly("Singer")
        assertThat(composerReads).isEqualTo(0)
        assertThat(lrcLib.artists).containsExactly("Singer")
    }

    @Test
    fun `without another name in the composer tag nothing more is searched`() = runTest {
        for (composers in listOf(emptyList<String>(), listOf(" "), listOf("SINGER"), listOf("<unknown>"))) {
            val lrcLib = lrcLibWith()
            val repository = lyricsRepository(lrcLib = lrcLib, composers = composers)

            assertThat(repository.lyricsFor(song)).isNull()
            assertThat(repository.searchRemote(song).exceptionOrNull()).isInstanceOf(NoLyricsFoundException::class.java)
            assertThat(lrcLib.artists).containsExactly("Singer")
        }
    }

    @Test
    fun `several composers are tried one by one until one matches`() = runTest {
        val lrcLib = lrcLibWith(lrcLibRecord("Ya Taiba", "Second Poet"))
        val repository = lyricsRepository(lrcLib = lrcLib, composers = listOf("First Poet; Second Poet; Third Poet"))

        assertThat(repository.lyricsFor(song)).isNotNull()
        assertThat(lrcLib.artists).containsExactly("Singer", "First Poet", "Second Poet").inOrder()
    }

    @Test
    fun `lyrics by the composer still need the right title and length`() = runTest {
        val lrcLib = lrcLibWith(
            lrcLibRecord("Another Poem", "Poet"),
            lrcLibRecord("Ya Taiba", "Poet", duration = 260.0)
        )
        val repository = lyricsRepository(lrcLib = lrcLib, composers = listOf("Poet"))

        assertThat(repository.lyricsFor(song)).isNull()
        assertThat(repository.fetchFromRemote(song, replaced = null).exceptionOrNull())
            .isInstanceOf(NoLyricsFoundException::class.java)
    }

    @Test
    fun `an answer for the title alone is checked for the composer without asking again`() = runTest {
        // Only a search without any name returns the record.
        val lrcLib = FakeLrcLib { query ->
            if (query.artist == null && query.title != null) listOf(lrcLibRecord("Ya Taiba", "Poet")) else emptyList()
        }
        val repository = lyricsRepository(lrcLib = lrcLib, composers = listOf("Poet"))

        assertThat(repository.searchRemote(song).isSuccess).isTrue()
        assertThat(lrcLib.queries.count { it.artist == null && it.title != null }).isEqualTo(1)
    }

    @Test
    fun `a failed search is not repeated for the composer`() = runTest {
        val lrcLib = FakeLrcLib { throw IllegalStateException("Not the answer of LRCLIB") }
        val repository = lyricsRepository(lrcLib = lrcLib, composers = listOf("Poet"))

        assertThat(repository.lyricsFor(song)).isNull()
        assertThat(repository.searchRemote(song).exceptionOrNull()).isInstanceOf(LyricsException::class.java)
        assertThat(lrcLib.artists).containsExactly("Singer")
    }

    @Test
    fun `a streamed song has a composer only once it is downloaded`() = runTest {
        val streamed = song.copy(contentUriString = "navidrome://s1", navidromeId = "s1")
        val source = mockk<CloudSongLyricsSource>()
        val repository = lyricsRepository(cloudSongLyrics = source, composers = listOf("Poet"))

        coEvery { source.offlineCopy(streamed) } returns null
        assertThat(repository.composersOf(streamed)).isEmpty()

        coEvery { source.offlineCopy(streamed) } returns File("download.flac")
        assertThat(repository.composersOf(streamed)).containsExactly("Poet")
    }

    @Test
    fun `composer tags are split into people`() {
        val cases = mapOf(
            "John Lennon/Paul McCartney" to listOf("John Lennon", "Paul McCartney"),
            "John Lennon, Paul McCartney" to listOf("John Lennon", "Paul McCartney"),
            "Bach, Johann Sebastian" to listOf("Bach, Johann Sebastian"),
            "Rodgers & Hammerstein" to listOf("Rodgers", "Hammerstein"),
            "周杰伦、方文山" to listOf("周杰伦", "方文山"),
            " ; " to emptyList<String>()
        )
        for ((tag, people) in cases) {
            assertThat(tag to splitComposers(listOf(tag))).isEqualTo(tag to people)
        }
        assertThat(splitComposers(listOf("First Poet", "Second Poet"))).containsExactly("First Poet", "Second Poet").inOrder()
    }
}
