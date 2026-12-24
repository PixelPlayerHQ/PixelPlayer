package com.pixel.player.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.AudioBookmarkEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.AudioBookmarkRepository
import com.pixel.player.presentation.components.player.BookmarkDraft
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioBookmarksViewModelTest {

    private val repository = mockk<AudioBookmarkRepository>(relaxed = true)

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a bookmark is saved for the song its dialog was opened on`() = runTest {
        val saved = CompletableDeferred<AudioBookmarkEntity>()
        coEvery { repository.insertBookmark(any()) } answers { saved.complete(firstArg()) }
        val viewModel = AudioBookmarksViewModel(repository, mockk(relaxed = true))
        var playing = Song.emptySong().copy(id = "1", title = "First", artist = "A", albumArtUriString = "art://1")

        val draft = BookmarkDraft.of(playing, timestampMs = 225_000L, lyricLine = "Last line")
        playing = playing.copy(id = "2", title = "Second")
        viewModel.addBookmark(draft, "Outro")

        val bookmark = saved.await()
        assertThat(playing.id).isEqualTo("2")
        assertThat(bookmark.songId).isEqualTo("1")
        assertThat(bookmark.songTitle).isEqualTo("First")
        assertThat(bookmark.albumArtUri).isEqualTo("art://1")
        assertThat(bookmark.timestampMs).isEqualTo(225_000L)
        assertThat(bookmark.title).isEqualTo("Outro")
    }
}
