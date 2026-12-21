package com.lostf1sh.pixelplayeross.presentation.viewmodel

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.media.SongMetadataEditor
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.LyricsSourcePreference
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.data.repository.NoLyricsFoundException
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
        songMetadataEditor = mockk<SongMetadataEditor>(relaxed = true)
    )

    private fun song(lyrics: String) = Song(
        id = "9",
        title = "Track",
        artist = "Artist",
        album = "Album",
        // Never exists, so only the lyrics stored from the tag are inspected.
        path = "/nonexistent/music/track.m4a",
        contentUriString = "content://media/external/audio/media/9",
        albumArtUriString = null,
        duration = 200_000L,
        mimeType = "audio/mp4",
        bitrate = 256_000,
        sampleRate = 44_100,
        artistId = 1L,
        albumId = 1L,
        lyrics = lyrics
    )

    private val message: (Int) -> String = { resId -> "message:$resId" }

    @Test
    fun unreadableEmbeddedTag_isReportedAndSkippedInFavourOfTheOnlineSearch() = runTest {
        val song = song(lyrics = """{"lyrics":{"lines":[{"startTimeMs":"1000","words":"hello"}]}}""")
        coEvery { musicRepository.searchRemoteLyrics(song) } returns Result.failure(NoLyricsFoundException())
        holder.initialize(backgroundScope, NoOpCallback, MutableStateFlow(StablePlayerState()))

        holder.messageEvents.test {
            holder.fetchLyricsForSong(
                song = song,
                forcePickResults = true,
                sourcePreference = LyricsSourcePreference.EMBEDDED_FIRST,
                contextHelper = message
            )

            assertThat(awaitItem()).isEqualTo(message(R.string.lyrics_embedded_unreadable_format))
            cancelAndIgnoreRemainingEvents()
        }
        holder.searchUiState.first { it is LyricsSearchUiState.NotFound }

        coVerify(exactly = 1) { musicRepository.searchRemoteLyrics(song) }
        coVerify(exactly = 0) { musicRepository.updateLyrics(any(), any()) }
    }

    @Test
    fun readableEmbeddedTag_isStillUsedWithoutGoingOnline() = runTest {
        val song = song(lyrics = "  first line\nsecond line  ")
        holder.initialize(backgroundScope, NoOpCallback, MutableStateFlow(StablePlayerState()))

        holder.messageEvents.test {
            holder.fetchLyricsForSong(
                song = song,
                forcePickResults = true,
                sourcePreference = LyricsSourcePreference.EMBEDDED_FIRST,
                contextHelper = message
            )

            assertThat(awaitItem()).isEqualTo(message(R.string.lyrics_embedded_already_available))
            cancelAndIgnoreRemainingEvents()
        }

        val state = holder.searchUiState.value as LyricsSearchUiState.Success
        assertThat(state.lyrics.plain).containsExactly("first line", "second line").inOrder()
        coVerify(exactly = 1) { musicRepository.updateLyrics(9L, "first line\nsecond line") }
        coVerify(exactly = 0) { musicRepository.searchRemoteLyrics(any()) }
        coVerify(exactly = 0) { musicRepository.getLyricsFromRemote(any()) }
    }

    private object NoOpCallback : LyricsLoadCallback {
        override fun onLoadingStarted(songId: String) = Unit

        override fun onLyricsLoaded(songId: String, lyrics: Lyrics?) = Unit
    }
}
