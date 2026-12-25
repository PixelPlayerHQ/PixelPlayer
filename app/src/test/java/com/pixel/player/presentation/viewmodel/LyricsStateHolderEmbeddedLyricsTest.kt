package com.pixel.player.presentation.viewmodel

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.OfflineLyrics
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.repository.NoLyricsFoundException
import com.pixel.player.utils.EmbeddedLyricsIssueKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class LyricsStateHolderEmbeddedLyricsTest {

    private val musicRepository = mockk<MusicRepository>(relaxed = true)
    private val holder = LyricsStateHolder(
        musicRepository = musicRepository,
        userPreferencesRepository = mockk<UserPreferencesRepository>(relaxed = true),
        songMetadataEditor = mockk<SongMetadataEditor>(relaxed = true),
        context = mockk(relaxed = true)
    )

    private val song = Song(
        id = "9",
        title = "Track",
        artist = "Artist",
        album = "Album",
        path = "/nonexistent/music/track.m4a",
        contentUriString = "content://media/external/audio/media/9",
        albumArtUriString = null,
        duration = 200_000L,
        mimeType = "audio/mp4",
        bitrate = 256_000,
        sampleRate = 44_100,
        artistId = 1L,
        albumId = 1L
    )

    private val message: (Int) -> String = { resId -> "message:$resId" }

    @Test
    fun unreadableEmbeddedTag_isReportedAndSkippedInFavourOfTheOnlineSearch() = runTest {
        coEvery { musicRepository.findOfflineLyrics(song, any()) } returns
            OfflineLyrics.Missing(EmbeddedLyricsIssueKind.UNSUPPORTED_FORMAT)
        coEvery { musicRepository.getLyricsFromRemote(song, null) } returns Result.failure(NoLyricsFoundException())
        coEvery { musicRepository.searchRemoteLyrics(song) } returns Result.failure(NoLyricsFoundException())
        holder.initialize(backgroundScope, NoOpCallback, MutableStateFlow(StablePlayerState()))

        holder.messageEvents.test {
            holder.fetchLyricsForSong(song, false, LyricsSourcePreference.EMBEDDED_FIRST, message)

            assertThat(awaitItem()).isEqualTo(message(R.string.lyrics_embedded_unreadable_format))
            cancelAndIgnoreRemainingEvents()
        }
        holder.searchUiState.first { it is LyricsSearchUiState.NotFound }

        coVerify(exactly = 1) { musicRepository.getLyricsFromRemote(song, null) }
        coVerify(exactly = 0) { musicRepository.updateLyrics(any(), any(), any()) }
    }

    @Test
    fun readableEmbeddedTag_isUsedWithoutGoingOnlineOrBecomingTheUsersChoice() = runTest {
        val embedded = Lyrics(plain = listOf("first line", "second line"))
        coEvery { musicRepository.findOfflineLyrics(song, any()) } returns
            OfflineLyrics.Found(embedded, OfflineLyrics.Origin.EMBEDDED)
        holder.initialize(backgroundScope, NoOpCallback, MutableStateFlow(StablePlayerState()))

        holder.messageEvents.test {
            holder.fetchLyricsForSong(song, false, LyricsSourcePreference.EMBEDDED_FIRST, message)

            assertThat(awaitItem()).isEqualTo(message(R.string.lyrics_embedded_already_available))
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(holder.searchUiState.value).isEqualTo(LyricsSearchUiState.Success(embedded))
        coVerify(exactly = 0) { musicRepository.updateLyrics(any(), any(), any()) }
        coVerify(exactly = 0) { musicRepository.searchRemoteLyrics(any()) }
        coVerify(exactly = 0) { musicRepository.getLyricsFromRemote(any(), any()) }
    }

    private object NoOpCallback : LyricsLoadCallback {
        override fun onLoadingStarted(songId: String) = Unit

        override fun onLyricsLoaded(songId: String, lyrics: Lyrics?) = Unit
    }
}
