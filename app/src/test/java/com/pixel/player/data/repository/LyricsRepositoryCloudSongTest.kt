package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.utils.LyricsUtils
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class LyricsRepositoryCloudSongTest {

    private val dao = FakeLyricsDao()
    private val lrcLib = FakeLrcLib {
        listOf(lrcLibRecord("Cloud Song", "Cloud Artist", syncedLyrics = "[00:01.00]From LRCLIB"))
    }
    private val cloudLyrics = mockk<CloudSongLyricsSource>()
    private val downloads = Files.createTempDirectory("pixelplayer-cloud-lyrics").toFile()

    private fun repository() = lyricsRepository(dao, lrcLib, cloudSongLyrics = cloudLyrics).apply {
        lyricFieldsReader = { error("A streamed song is never read through the content resolver") }
    }

    private val song = Song(
        id = "-77",
        title = "Cloud Song",
        artist = "Cloud Artist",
        artistId = -1L,
        album = "Album",
        albumId = -1L,
        path = "Cloud Artist/Album/Cloud Song.flac",
        contentUriString = "navidrome://s1",
        albumArtUriString = null,
        duration = 180_000L,
        mimeType = "audio/flac",
        bitrate = null,
        sampleRate = null,
        navidromeId = "s1"
    )

    private val serverLyrics = Lyrics(
        plain = listOf("From the server"),
        synced = listOf(SyncedLine(time = 1_000, line = "From the server"))
    )

    @Test
    fun embeddedFirst_usesTheServersLyricsBeforeGoingOnline() = runTest {
        coEvery { cloudLyrics.offlineCopy(song) } returns null
        coEvery { cloudLyrics.serverLyrics(song) } returns serverLyrics

        val result = repository().resolveLyrics(
            song, LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(result.lyrics).isEqualTo(serverLyrics)
        assertThat(lrcLib.queries).isEmpty()
    }

    @Test
    fun apiFirst_stillAsksTheOnlineProviderFirst() = runTest {
        coEvery { cloudLyrics.offlineCopy(song) } returns null
        coEvery { cloudLyrics.serverLyrics(song) } returns serverLyrics

        val result = repository().resolveLyrics(
            song, LyricsSourcePreference.API_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(result.lyrics.synced!!.single().line).isEqualTo("From LRCLIB")
        coVerify(exactly = 0) { cloudLyrics.serverLyrics(any()) }
    }

    @Test
    fun serverLyricsAreKeptForTheSong() = runTest {
        coEvery { cloudLyrics.offlineCopy(song) } returns null
        coEvery { cloudLyrics.serverLyrics(song) } returns serverLyrics
        repository().resolveLyrics(song, LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK)

        val again = repository().resolveLyrics(
            song, LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(again.lyrics.synced!!.single().line).isEqualTo("From the server")
        coVerify(exactly = 1) { cloudLyrics.serverLyrics(song) }
    }

    @Test
    fun savedServerLyrics_keepSingersBackingVocalsAndTranslations() = runTest {
        coEvery { cloudLyrics.offlineCopy(song) } returns null
        coEvery { cloudLyrics.serverLyrics(song) } returns LyricsUtils.parseLyrics(
            """
                [00:02.00]v1:<00:02.00>There's <00:02.60>a <00:03.00>whis<00:03.40>per<00:04.00>
                [bg:<00:04.20>(whis<00:04.60>per)]
                [00:07.00]v2:<00:07.00>Kee<00:07.40>ping <00:07.90>me
                [00:10.00]v2:
                [bg:<00:10.00>(Ooh <00:10.50>ooh)]
                [tr:(Uh uh)]
                [00:10.00]v2:<00:10.00>Sung <00:10.50>line
            """.trimIndent()
        )
        repository().lyricsFor(song)

        // A new repository only has the saved text to go by.
        val lines = repository().lyricsFor(song)!!.synced!!

        assertThat(lines.map { it.line }.drop(2)).containsExactly("", "Sung line").inOrder()
        assertThat(lines.map { it.voice }.take(2)).containsExactly(1, 2).inOrder()
        assertThat(lines.first().words!!.map { it.word }).containsExactly("There's", "a", "whis", "per").inOrder()
        assertThat(lines.first().words!!.last().endTime).isEqualTo(4_000)
        assertThat(lines[1].words!!.map { it.startsNewWord }).containsExactly(true, false, true).inOrder()
        assertThat(lines.map { it.background?.text }).containsExactly("(whisper)", null, "(Ooh ooh)", null).inOrder()
        assertThat(lines.map { it.translation }).containsExactly(null, null, "(Uh uh)", null).inOrder()
        coVerify(exactly = 1) { cloudLyrics.serverLyrics(song) }
    }

    @Test
    fun switchingToEmbeddedFirst_asksTheServerDespiteASavedOnlineCopy() = runTest {
        coEvery { cloudLyrics.offlineCopy(song) } returns null
        coEvery { cloudLyrics.serverLyrics(song) } returns serverLyrics
        val repository = repository()

        assertThat(repository.lyricsFor(song, LyricsSourcePreference.API_FIRST).firstLine()).isEqualTo("From LRCLIB")
        assertThat(repository.lyricsFor(song).firstLine()).isEqualTo("From the server")
    }

    @Test
    fun offlineCopy_readsTheDownloadedFilesTags() = runTest {
        val download = File(downloads, "download.flac").apply { writeText("audio") }
        coEvery { cloudLyrics.offlineCopy(song) } returns download
        val repository = repository().apply {
            offlineCopyFieldsReader = { file ->
                if (file == download) mapOf("LYRICS" to arrayOf("[00:02.00]From the download")) else null
            }
        }

        val result = repository.resolveLyrics(
            song, LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(result.lyrics.synced!!.single().line).isEqualTo("From the download")
        coVerify(exactly = 0) { cloudLyrics.serverLyrics(any()) }
    }

    @Test
    fun offlineCopyWithoutLyrics_asksTheServer() = runTest {
        val download = File(downloads, "download.flac").apply { writeText("audio") }
        coEvery { cloudLyrics.offlineCopy(song) } returns download
        coEvery { cloudLyrics.serverLyrics(song) } returns serverLyrics
        val repository = repository().apply { offlineCopyFieldsReader = { mapOf("TITLE" to arrayOf("Cloud Song")) } }

        val result = repository.resolveLyrics(
            song, LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(result.lyrics).isEqualTo(serverLyrics)
    }

    @Test
    fun unreadableTagInTheOfflineCopy_followsTheEmbeddedLyricsPolicy() = runTest {
        val download = File(downloads, "download.flac").apply { writeText("audio") }
        coEvery { cloudLyrics.offlineCopy(song) } returns download
        val repository = repository().apply {
            offlineCopyFieldsReader = { mapOf("LYRICS" to arrayOf("""{"lines": ["json, not lyrics"]}""")) }
        }

        val result = repository.resolveLyrics(
            song, LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        )

        assertThat(result).isInstanceOf(LyricsResolution.EmbeddedUnusable::class.java)
        coVerify(exactly = 0) { cloudLyrics.serverLyrics(any()) }
    }
}
