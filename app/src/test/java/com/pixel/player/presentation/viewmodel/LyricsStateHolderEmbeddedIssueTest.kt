package com.pixel.player.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.EmbeddedLyricsIssue
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.EmbeddedLyricsIssueKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsStateHolderEmbeddedIssueTest {

    private val musicRepository = mockk<MusicRepository>(relaxed = true)
    private val preferences = mockk<UserPreferencesRepository>(relaxed = true)
    private val holder = LyricsStateHolder(
        musicRepository = musicRepository,
        userPreferencesRepository = preferences,
        songMetadataEditor = mockk<SongMetadataEditor>(relaxed = true),
        context = mockk(relaxed = true)
    )
    private val scope = TestScope(StandardTestDispatcher())
    private val callback = RecordingCallback()

    private val song = Song(
        id = "9",
        title = "Track",
        artist = "Artist",
        album = "Album",
        path = "/music/track.m4a",
        contentUriString = "content://media/external/audio/media/9",
        albumArtUriString = null,
        duration = 200_000L,
        mimeType = "audio/mp4",
        bitrate = 256_000,
        sampleRate = 44_100,
        artistId = 1L,
        albumId = 1L
    )

    private val issue = EmbeddedLyricsIssue(
        songId = "9",
        kind = EmbeddedLyricsIssueKind.PARSE_ERROR,
        tagKey = "TTML",
        formatLabel = "TTML",
        fileExtension = "m4a"
    )

    private fun start() {
        holder.initialize(scope, callback, MutableStateFlow(StablePlayerState()))
    }

    /** The holder hops to Dispatchers.IO, so test-scheduler idleness alone is not enough. */
    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000
        while (!condition()) {
            scope.advanceUntilIdle()
            check(System.currentTimeMillis() < deadline) { "condition not reached in time" }
            Thread.sleep(5)
        }
    }

    @Test
    fun undecidedUser_isAskedOnceAndSongShowsNoLyricsMeanwhile() {
        coEvery { preferences.getEmbeddedLyricsFallbackPolicy() } returns EmbeddedLyricsFallbackPolicy.ASK
        coEvery { musicRepository.resolveLyrics(any(), any(), any()) } returns
            LyricsResolution.EmbeddedUnusable(issue)
        start()

        holder.loadLyricsForSong(song, LyricsSourcePreference.EMBEDDED_FIRST)
        awaitUntil { holder.embeddedLyricsIssue.value != null }

        assertThat(holder.embeddedLyricsIssue.value).isEqualTo(issue)
        assertThat(callback.lastLoaded).isEqualTo("9" to null)
        coVerify { musicRepository.resolveLyrics(song, LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK) }
    }

    @Test
    fun choosingOnline_remembersTheChoiceAndReloadsTheSong() {
        coEvery { preferences.getEmbeddedLyricsFallbackPolicy() } returns EmbeddedLyricsFallbackPolicy.ASK
        val online = Lyrics(plain = listOf("from online"), areFromRemote = true)
        coEvery { musicRepository.resolveLyrics(any(), any(), EmbeddedLyricsFallbackPolicy.ASK) } returns
            LyricsResolution.EmbeddedUnusable(issue)
        coEvery { musicRepository.resolveLyrics(any(), any(), EmbeddedLyricsFallbackPolicy.GO_ONLINE) } returns
            LyricsResolution.Found(online)
        start()
        holder.loadLyricsForSong(song, LyricsSourcePreference.EMBEDDED_FIRST)
        awaitUntil { holder.embeddedLyricsIssue.value != null }

        // The stored policy is what the next load reads; mirror what the real setter persists.
        coEvery { preferences.getEmbeddedLyricsFallbackPolicy() } returns EmbeddedLyricsFallbackPolicy.GO_ONLINE
        holder.answerEmbeddedLyricsIssue(EmbeddedLyricsFallbackPolicy.GO_ONLINE)

        // Already loading once the question is gone, or the screen would offer a search meanwhile.
        assertThat(holder.embeddedLyricsIssue.value).isNull()
        assertThat(callback.isLoading).isTrue()
        awaitUntil { callback.lastLoaded?.second != null }

        assertThat(callback.lastLoaded).isEqualTo("9" to online)
        coVerify { preferences.setEmbeddedLyricsFallbackPolicy(EmbeddedLyricsFallbackPolicy.GO_ONLINE) }
    }

    @Test
    fun dismissingWithoutAnswering_doesNotStoreAChoiceAndStopsNaggingThisSession() {
        coEvery { preferences.getEmbeddedLyricsFallbackPolicy() } returns EmbeddedLyricsFallbackPolicy.ASK
        coEvery { musicRepository.resolveLyrics(any(), any(), EmbeddedLyricsFallbackPolicy.ASK) } returns
            LyricsResolution.EmbeddedUnusable(issue)
        coEvery { musicRepository.resolveLyrics(any(), any(), EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED) } returns
            LyricsResolution.NotFound
        start()
        holder.loadLyricsForSong(song, LyricsSourcePreference.EMBEDDED_FIRST)
        awaitUntil { holder.embeddedLyricsIssue.value != null }

        holder.dismissEmbeddedLyricsIssue()
        holder.loadLyricsForSong(song, LyricsSourcePreference.EMBEDDED_FIRST)
        awaitUntil { callback.loadCount >= 2 }

        assertThat(holder.embeddedLyricsIssue.value).isNull()
        coVerify(exactly = 0) { preferences.setEmbeddedLyricsFallbackPolicy(any()) }
        coVerify {
            musicRepository.resolveLyrics(any(), any(), EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED)
        }
    }

    @Test
    fun rememberedChoice_isPassedStraightThroughWithoutPrompting() {
        coEvery { preferences.getEmbeddedLyricsFallbackPolicy() } returns EmbeddedLyricsFallbackPolicy.GO_ONLINE
        val online = Lyrics(plain = listOf("from online"), areFromRemote = true)
        coEvery { musicRepository.resolveLyrics(any(), any(), any()) } returns LyricsResolution.Found(online)
        start()

        holder.loadLyricsForSong(song, LyricsSourcePreference.EMBEDDED_FIRST)
        awaitUntil { callback.lastLoaded?.second != null }

        assertThat(holder.embeddedLyricsIssue.value).isNull()
        coVerify {
            musicRepository.resolveLyrics(song, LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.GO_ONLINE)
        }
    }

    @Test
    fun choosingKeepEmbedded_remembersChoiceWithoutReReadingFile() {
        coEvery { preferences.getEmbeddedLyricsFallbackPolicy() } returns EmbeddedLyricsFallbackPolicy.ASK
        coEvery { musicRepository.resolveLyrics(any(), any(), EmbeddedLyricsFallbackPolicy.ASK) } returns
            LyricsResolution.EmbeddedUnusable(issue)
        start()
        holder.loadLyricsForSong(song, LyricsSourcePreference.EMBEDDED_FIRST)
        awaitUntil { holder.embeddedLyricsIssue.value != null }

        holder.answerEmbeddedLyricsIssue(EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED)
        scope.advanceUntilIdle()

        assertThat(holder.embeddedLyricsIssue.value).isNull()
        coVerify(exactly = 1) { preferences.setEmbeddedLyricsFallbackPolicy(EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED) }
        coVerify(exactly = 1) { musicRepository.resolveLyrics(any(), any(), any()) }
    }

    @Test
    fun loadingDifferentSong_clearsStaleEmbeddedIssue() {
        coEvery { preferences.getEmbeddedLyricsFallbackPolicy() } returns EmbeddedLyricsFallbackPolicy.ASK
        coEvery { musicRepository.resolveLyrics(song, any(), any()) } returns
            LyricsResolution.EmbeddedUnusable(issue)
        val otherSong = song.copy(id = "10", title = "Next")
        coEvery { musicRepository.resolveLyrics(otherSong, any(), any()) } returns LyricsResolution.NotFound
        start()

        holder.loadLyricsForSong(song, LyricsSourcePreference.EMBEDDED_FIRST)
        awaitUntil { holder.embeddedLyricsIssue.value != null }

        holder.loadLyricsForSong(otherSong, LyricsSourcePreference.EMBEDDED_FIRST)
        assertThat(holder.embeddedLyricsIssue.value).isNull()
    }

    private class RecordingCallback : LyricsLoadCallback {
        @Volatile var lastLoaded: Pair<String, Lyrics?>? = null
        @Volatile var loadCount = 0
        @Volatile var isLoading = false

        override fun onLoadingStarted(songId: String) {
            isLoading = true
        }

        override fun onLyricsLoaded(songId: String, lyrics: Lyrics?) {
            isLoading = false
            lastLoaded = songId to lyrics
            loadCount++
        }
    }
}
