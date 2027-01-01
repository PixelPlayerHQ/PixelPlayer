package com.pixel.player.presentation.youtube

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrackPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeCollectionViewModelTest {

    private val catalog = mockk<YouTubeMusicCatalog>()
    private val library = mockk<YouTubeLibrary>()
    private val isOn = MutableStateFlow(true)
    private val prefersOwnFiles = MutableStateFlow(false)
    private val preferences = mockk<YouTubeMusicPreferences> {
        every { enabled } returns isOn
        every { preferOwnFiles } returns prefersOwnFiles
    }

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { library.observeSavedIds() } returns flowOf(emptySet())
        coEvery { library.playable(any()) } coAnswers {
            firstArg<List<YouTubeTrack>>().map { track ->
                Song.emptySong().copy(
                    id = track.videoId,
                    contentUriString = if (prefersOwnFiles.value) "content://own" else YouTubeIds.songUri(track.videoId)
                )
            }
        }
        coEvery { catalog.collection(PLAYLIST) } returns YouTubeCollectionPage(
            header = YouTubePlaylist(PLAYLIST, "Mix"),
            tracks = tracks("a", "b"),
            continuation = "page2"
        )
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a track that is in a playlist twice keeps both places`() = runTest {
        coEvery { catalog.collectionMore("page2") } returns YouTubeTrackPage(tracks("a", "b"), "page3")
        coEvery { catalog.collectionMore("page3") } returns YouTubeTrackPage(tracks("c"))

        assertThat(viewModel().allSongIds()).containsExactly("a", "b", "a", "b", "c").inOrder()
    }

    @Test
    fun `a page that leads back to itself ends the list`() = runTest {
        coEvery { catalog.collectionMore("page2") } returns YouTubeTrackPage(tracks("c"), "page2")

        assertThat(viewModel().allSongIds()).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `a page that fails leaves the list unfinished until everything is asked for again`() = runTest {
        var isOffline = true
        coEvery { catalog.collectionMore("page2") } coAnswers {
            if (isOffline) throw YouTubeException(YouTubeProblem.OFFLINE, "offline")
            YouTubeTrackPage(tracks("c"))
        }
        val viewModel = viewModel()

        assertThat(viewModel.shown().isComplete).isFalse()
        assertThat(viewModel.shown().moreProblem).isEqualTo(YouTubeProblem.OFFLINE)
        assertThat(viewModel.allSongs()).isEqualTo(YouTubeLoad.Failed(YouTubeProblem.OFFLINE))

        isOffline = false
        assertThat(viewModel.allSongIds()).containsExactly("a", "b", "c").inOrder()
        assertThat(viewModel.shown().moreProblem).isNull()
    }

    @Test
    fun `rows follow the choice of own files without asking YouTube again`() = runTest {
        coEvery { catalog.collectionMore("page2") } returns YouTubeTrackPage(tracks("c"))
        val viewModel = viewModel()
        assertThat(viewModel.shown().ownFileCount).isEqualTo(0)

        prefersOwnFiles.value = true

        assertThat(viewModel.shown().ownFileCount).isEqualTo(3)
        coVerify(exactly = 1) { catalog.collection(PLAYLIST) }
        coVerify(exactly = 1) { catalog.collectionMore(any()) }
    }

    @Test
    fun `turning YouTube Music off ends a load that is under way`() = runTest {
        var isCancelled = false
        coEvery { catalog.collectionMore("page2") } coAnswers {
            try {
                awaitCancellation()
            } finally {
                isCancelled = true
            }
        }
        val viewModel = viewModel()

        isOn.value = false

        assertThat(isCancelled).isTrue()
        assertThat(viewModel.shown().isComplete).isFalse()
        assertThat(viewModel.shown().moreProblem).isEqualTo(YouTubeProblem.UNAVAILABLE)
    }

    private fun viewModel() =
        YouTubeCollectionViewModel(SavedStateHandle(mapOf("browseId" to PLAYLIST)), { catalog }, { library }, preferences)

    private fun YouTubeCollectionViewModel.shown() = (state.value as YouTubeLoad.Ready).value

    private suspend fun YouTubeCollectionViewModel.allSongIds() =
        (allSongs() as YouTubeLoad.Ready).value.map { it.id }

    private fun tracks(vararg ids: String) =
        ids.map { YouTubeTrack(videoId = it, title = it, artists = emptyList()) }

    private companion object {
        const val PLAYLIST = "VLmix"
    }
}
