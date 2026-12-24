package com.pixel.player.presentation.viewmodel

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.OfflineLyrics
import com.pixel.player.data.model.Song
import com.pixel.player.data.network.lyrics.LrcLibResponse
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.LyricsSearchResult
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsStateHolderTest {

    @Test
    fun withPersistedLyrics_replacesAlbumArtUriWhenMetadataWriteRefreshesArtworkPath() {
        val originalSong = testSong(albumArtUriString = "file:///cache/song_art_1_old.jpg")

        val updatedSong = originalSong.withPersistedLyrics(
            rawLyrics = "New lyrics",
            refreshedAlbumArtUri = "file:///cache/song_art_1_new.jpg"
        )

        assertThat(updatedSong.lyrics).isEqualTo("New lyrics")
        assertThat(updatedSong.albumArtUriString).isEqualTo("file:///cache/song_art_1_new.jpg")
    }

    @Test
    fun withPersistedLyrics_keepsExistingAlbumArtUriWhenMetadataWriteDoesNotReturnOne() {
        val originalSong = testSong(albumArtUriString = "content://art/song_art_1.jpg")

        val updatedSong = originalSong.withPersistedLyrics(
            rawLyrics = "Imported lyrics",
            refreshedAlbumArtUri = null
        )

        assertThat(updatedSong.lyrics).isEqualTo("Imported lyrics")
        assertThat(updatedSong.albumArtUriString).isEqualTo("content://art/song_art_1.jpg")
    }

    @Test
    fun fetchLyricsForSong_usesStoredLyricsWithoutRemoteFetch() = runTest {
        val musicRepository = mockk<MusicRepository>(relaxed = true)
        val userPreferencesRepository = mockk<UserPreferencesRepository>(relaxed = true)
        val songMetadataEditor = mockk<SongMetadataEditor>(relaxed = true)
        val holder = LyricsStateHolder(
            musicRepository = musicRepository,
            userPreferencesRepository = userPreferencesRepository,
            songMetadataEditor = songMetadataEditor,
            context = mockk(relaxed = true)
        )
        val callback = RecordingLyricsLoadCallback()
        val state = MutableStateFlow(StablePlayerState())
        val song = testSong(albumArtUriString = "content://art/song_art_1.jpg").copy(
            lyrics = "Stored lyrics"
        )
        val storedLyrics = Lyrics(plain = listOf("Stored lyrics"), areFromRemote = false)

        holder.initialize(backgroundScope, callback, state)
        coEvery { musicRepository.findOfflineLyrics(song, LyricsSourcePreference.API_FIRST) } returns
            OfflineLyrics.Found(storedLyrics, OfflineLyrics.Origin.SAVED)

        holder.searchUiState.test {
            assertThat(awaitItem()).isEqualTo(LyricsSearchUiState.Idle)

            holder.fetchLyricsForSong(
                song = song,
                forcePickResults = false,
                sourcePreference = LyricsSourcePreference.API_FIRST
            ) { "Lyrics already available" }

            assertThat(awaitItem()).isEqualTo(LyricsSearchUiState.Loading)
            assertThat(awaitItem()).isEqualTo(LyricsSearchUiState.Success(storedLyrics))
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(holder.searchUiState.value).isEqualTo(LyricsSearchUiState.Success(storedLyrics))
        // Finding them again is no choice of the user's, so nothing is saved as one.
        coVerify(exactly = 0) { musicRepository.updateLyrics(any(), any()) }
        coVerify(exactly = 0) { musicRepository.getLyricsFromRemote(any()) }
        coVerify(exactly = 0) { musicRepository.searchRemoteLyrics(any()) }
    }

    @Test
    fun pickingLyricsWhileTheAutomaticLookupRuns_dropsItsResult() = runTest {
        val automaticResult = CompletableDeferred<LyricsResolution>()
        val musicRepository = mockk<MusicRepository>(relaxed = true) {
            coEvery { resolveLyrics(any(), any(), any()) } coAnswers { automaticResult.await() }
        }
        val holder = LyricsStateHolder(
            musicRepository = musicRepository,
            userPreferencesRepository = mockk(relaxed = true),
            songMetadataEditor = mockk(relaxed = true),
            context = mockk(relaxed = true)
        )
        val callback = RecordingLyricsLoadCallback()
        val song = testSong(albumArtUriString = null)
        val picked = LyricsSearchResult(
            record = LrcLibResponse(1, song.title, song.artist, song.album, 295.0, "Picked lyrics", null),
            lyrics = Lyrics(plain = listOf("Picked lyrics"), areFromRemote = true),
            rawLyrics = "Picked lyrics"
        )
        holder.initialize(backgroundScope, callback, MutableStateFlow(StablePlayerState()))
        holder.loadLyricsForSong(song, LyricsSourcePreference.EMBEDDED_FIRST)
        testScheduler.runCurrent()

        holder.songUpdates.test {
            holder.acceptLyricsSearchResult(picked, song)
            automaticResult.complete(LyricsResolution.Found(Lyrics(plain = listOf("Automatic lyrics"))))

            assertThat(awaitItem().second).isEqualTo(picked.lyrics)
            cancelAndIgnoreRemainingEvents()
        }
        testScheduler.advanceUntilIdle()

        // Only the end of the loading state is reported, never the automatic lyrics.
        assertThat(callback.loaded).isEqualTo(listOf<Lyrics?>(null))
        coVerify(exactly = 1) { musicRepository.savePickedLyrics(1L, "Picked lyrics") }
    }

    @Test
    fun askingForLyricOptions_goesOnlineEvenWhenTheSongHasLocalLyrics() = runTest {
        val song = testSong(albumArtUriString = null)
        val musicRepository = mockk<MusicRepository>(relaxed = true) {
            coEvery { findOfflineLyrics(any(), any()) } returns
                OfflineLyrics.Found(Lyrics(plain = listOf("Tag lyrics")), OfflineLyrics.Origin.EMBEDDED)
            coEvery { searchRemoteLyrics(song) } returns Result.success("query" to emptyList())
        }
        val holder = LyricsStateHolder(
            musicRepository = musicRepository,
            userPreferencesRepository = mockk(relaxed = true),
            songMetadataEditor = mockk(relaxed = true),
            context = mockk(relaxed = true)
        )
        holder.initialize(backgroundScope, RecordingLyricsLoadCallback(), MutableStateFlow(StablePlayerState()))

        holder.fetchLyricsForSong(song, forcePickResults = true, LyricsSourcePreference.EMBEDDED_FIRST) { "" }

        holder.searchUiState.first { it is LyricsSearchUiState.PickResult }
        coVerify(exactly = 0) { musicRepository.findOfflineLyrics(any(), any()) }
    }

    private fun testSong(albumArtUriString: String?): Song {
        return Song(
            id = "1",
            title = "Indian Summer",
            artist = "Blood Cultures",
            album = "Happy Birthday",
            path = "/music/indian-summer.mp3",
            contentUriString = "content://media/external/audio/media/1",
            albumArtUriString = albumArtUriString,
            duration = 295_000L,
            mimeType = "audio/mpeg",
            bitrate = 320_000,
            sampleRate = 44_100,
            artistId = 1L,
            albumId = 1L
        )
    }

    private class RecordingLyricsLoadCallback : LyricsLoadCallback {
        val loaded = mutableListOf<Lyrics?>()

        override fun onLoadingStarted(songId: String) = Unit

        override fun onLyricsLoaded(songId: String, lyrics: Lyrics?) {
            loaded += lyrics
        }
    }
}
