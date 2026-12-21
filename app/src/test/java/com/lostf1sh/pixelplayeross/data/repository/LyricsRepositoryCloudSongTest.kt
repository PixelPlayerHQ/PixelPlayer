package com.lostf1sh.pixelplayeross.data.repository

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.LyricsDao
import com.lostf1sh.pixelplayeross.data.model.EmbeddedLyricsFallbackPolicy
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.LyricsResolution
import com.lostf1sh.pixelplayeross.data.model.LyricsSourcePreference
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import com.lostf1sh.pixelplayeross.data.network.lyrics.LrcLibApiService
import com.lostf1sh.pixelplayeross.data.network.lyrics.LrcLibResponse
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test

class LyricsRepositoryCloudSongTest {

    private val lrcLib = mockk<LrcLibApiService>(relaxed = true) {
        coEvery { getLyrics(any(), any(), any(), any()) } returns null
        coEvery { searchLyrics(any(), any(), any(), any()) } returns arrayOf(
            LrcLibResponse(
                id = 1,
                name = "Cloud Song",
                artistName = "Cloud Artist",
                albumName = "Album",
                duration = 180.0,
                plainLyrics = null,
                syncedLyrics = "[00:01.00]From LRCLIB"
            )
        )
    }
    private val cloudLyrics = mockk<CloudSongLyricsSource>()
    private val filesDir = Files.createTempDirectory("pixelplayer-cloud-lyrics").toFile()

    private fun repository() = LyricsRepositoryImpl(
        context = mockk<Context>(relaxed = true) { every { filesDir } returns this@LyricsRepositoryCloudSongTest.filesDir },
        lrcLibApiService = lrcLib,
        lyricsDao = mockk<LyricsDao>(relaxed = true) { coEvery { getLyrics(any()) } returns null },
        okHttpClient = mockk<OkHttpClient>(relaxed = true),
        userPreferencesRepository = mockk<UserPreferencesRepository> {
            every { externalLyricsEnabledFlow } returns flowOf(true)
        },
        cloudSongLyrics = cloudLyrics
    ).apply {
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
        coVerify(exactly = 0) { lrcLib.searchLyrics(any(), any(), any(), any()) }
        coVerify(exactly = 0) { lrcLib.getLyrics(any(), any(), any(), any()) }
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
    fun offlineCopy_readsTheDownloadedFilesTags() = runTest {
        val download = File(filesDir, "download.flac").apply { writeText("audio") }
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
        val download = File(filesDir, "download.flac").apply { writeText("audio") }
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
        val download = File(filesDir, "download.flac").apply { writeText("audio") }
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
