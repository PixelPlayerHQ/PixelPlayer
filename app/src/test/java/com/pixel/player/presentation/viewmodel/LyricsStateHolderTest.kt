package com.pixel.player.presentation.viewmodel

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.OfflineLyrics
import com.pixel.player.data.model.Song
import com.pixel.player.data.network.lyrics.LrcLibResponse
import com.pixel.player.data.repository.LyricsSearchResult
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.repository.NoLyricsFoundException
import com.pixel.player.utils.ValidatedLyricsImport
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsStateHolderTest {

    private val musicRepository = mockk<MusicRepository>(relaxed = true)
    private val holder = LyricsStateHolder(
        musicRepository = musicRepository,
        userPreferencesRepository = mockk(relaxed = true),
        songMetadataEditor = mockk(relaxed = true),
        context = mockk(relaxed = true)
    )
    private val callback = RecordingLyricsLoadCallback()

    @Test
    fun fetchLyricsForSong_usesStoredLyricsWithoutRemoteFetch() = runTest {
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
        coVerify(exactly = 0) { musicRepository.updateLyrics(any(), any(), any()) }
        coVerify(exactly = 0) { musicRepository.getLyricsFromRemote(any(), any()) }
        coVerify(exactly = 0) { musicRepository.searchRemoteLyrics(any()) }
    }

    @Test
    fun pickingLyricsWhileTheAutomaticLookupRuns_dropsItsResult() = runTest {
        val automaticResult = CompletableDeferred<LyricsResolution>()
        coEvery { musicRepository.resolveLyrics(any(), any(), any()) } coAnswers { automaticResult.await() }
        val song = testSong(albumArtUriString = null)
        val picked = pickedLyrics(song)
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
        coVerify(exactly = 1) { musicRepository.savePickedLyrics("1", "Picked lyrics", null) }
    }

    @Test
    fun searchingWhileTheAutomaticLookupRuns_endsItsLoadingState() = runTest {
        coEvery { musicRepository.resolveLyrics(any(), any(), any()) } coAnswers { awaitCancellation() }
        coEvery { musicRepository.searchRemoteLyricsByQuery(any(), any()) } returns
            Result.failure(NoLyricsFoundException())
        holder.initialize(backgroundScope, callback, MutableStateFlow(StablePlayerState()))
        holder.loadLyricsForSong(testSong(albumArtUriString = null), LyricsSourcePreference.EMBEDDED_FIRST)
        testScheduler.runCurrent()

        holder.searchLyricsManually("Indian Summer", artist = null)
        testScheduler.runCurrent()

        assertThat(callback.loaded).isEqualTo(listOf<Lyrics?>(null))
        assertThat(holder.searchUiState.value).isInstanceOf(LyricsSearchUiState.NotFound::class.java)
    }

    @Test
    fun aManualSearchWithoutResults_offersTheComposersOfTheCurrentSong() = runTest {
        val song = testSong(albumArtUriString = null)
        coEvery { musicRepository.searchRemoteLyricsByQuery(any(), any()) } returns
            Result.failure(NoLyricsFoundException())
        coEvery { musicRepository.composersOf(song) } returns listOf("First Poet", "Second Poet")
        holder.initialize(backgroundScope, callback, MutableStateFlow(StablePlayerState(currentSong = song)))

        holder.searchLyricsManually("Indian Summer", artist = null)

        val state = holder.searchUiState.first { it is LyricsSearchUiState.NotFound } as LyricsSearchUiState.NotFound
        assertThat(state.composers).containsExactly("First Poet", "Second Poet").inOrder()
    }

    /** The lyrics screen opens on success or right after an import, and searches if there are none yet. */
    @Test
    fun pickedAndImportedLyrics_reachThePlayerBeforeTheyAreSaved() = runTest {
        coEvery { musicRepository.savePickedLyrics(any(), any(), any()) } coAnswers { awaitCancellation() }
        coEvery { musicRepository.updateLyrics(any(), any(), any()) } coAnswers { awaitCancellation() }
        val opened = testSong(albumArtUriString = null).copy(id = "external:content://chat.provider/5")
        val lyrics = Lyrics(plain = listOf("Line"))
        val picked = pickedLyrics(opened)
        holder.initialize(backgroundScope, callback, MutableStateFlow(StablePlayerState(currentSong = opened)))

        holder.songUpdates.test {
            holder.acceptLyricsSearchResult(picked, opened)
            assertThat(awaitItem().second).isEqualTo(picked.lyrics)

            holder.importLyricsFromFile(opened.id, ValidatedLyricsImport("Line", lyrics), opened)
            assertThat(awaitItem().second).isEqualTo(lyrics)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify { musicRepository.updateLyrics(opened.id, "Line", any()) }
    }

    @Test
    fun askingForLyricOptions_goesOnlineEvenWhenTheSongHasLocalLyrics() = runTest {
        val song = testSong(albumArtUriString = null)
        coEvery { musicRepository.findOfflineLyrics(any(), any()) } returns
            OfflineLyrics.Found(Lyrics(plain = listOf("Tag lyrics")), OfflineLyrics.Origin.EMBEDDED)
        coEvery { musicRepository.searchRemoteLyrics(song) } returns Result.success("query" to emptyList())
        holder.initialize(backgroundScope, callback, MutableStateFlow(StablePlayerState()))

        holder.fetchLyricsForSong(song, forcePickResults = true, LyricsSourcePreference.EMBEDDED_FIRST) { "" }

        holder.searchUiState.first { it is LyricsSearchUiState.PickResult }
        coVerify(exactly = 0) { musicRepository.findOfflineLyrics(any(), any()) }
    }

    @Test
    fun resettingLyrics_showsTheSongsOwnLyricsRightAway() = runTest {
        val pickedLyrics = Lyrics(plain = listOf("Picked lyrics"), areFromRemote = true)
        val tagLyrics = Lyrics(plain = listOf("Tag lyrics"))
        var savedLyrics: Lyrics? = pickedLyrics
        coEvery { musicRepository.resolveLyrics(any(), any(), any()) } answers {
            LyricsResolution.Found(savedLyrics ?: tagLyrics)
        }
        coEvery { musicRepository.resetLyrics("1") } answers { savedLyrics = null }
        coEvery { musicRepository.resetAllLyrics() } answers { savedLyrics = null }
        val loaded = Channel<Lyrics?>(Channel.UNLIMITED)
        val callback = object : LyricsLoadCallback {
            override fun onLoadingStarted(songId: String) = Unit
            override fun onLyricsLoaded(songId: String, lyrics: Lyrics?) {
                loaded.trySend(lyrics)
            }
        }
        val song = testSong(albumArtUriString = null)
        holder.initialize(backgroundScope, callback, MutableStateFlow(StablePlayerState(currentSong = song)))

        listOf({ holder.resetLyrics("1") }, { holder.resetAllLyrics() }).forEach { reset ->
            savedLyrics = pickedLyrics
            holder.loadLyricsForSong(song, LyricsSourcePreference.API_FIRST)
            assertThat(loaded.receive()).isEqualTo(pickedLyrics)

            holder.songUpdates.test {
                reset()
                // The text of the deleted lyrics must not stay with the song either.
                assertThat(awaitItem().first.lyrics.isNullOrEmpty()).isTrue()
                cancelAndIgnoreRemainingEvents()
            }
            assertThat(loaded.receive()).isEqualTo(tagLyrics)
        }
    }

    private fun pickedLyrics(song: Song) = LyricsSearchResult(
        record = LrcLibResponse(1, song.title, song.artist, song.album, 295.0, "Picked lyrics", null),
        lyrics = Lyrics(plain = listOf("Picked lyrics"), areFromRemote = true),
        rawLyrics = "Picked lyrics"
    )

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
