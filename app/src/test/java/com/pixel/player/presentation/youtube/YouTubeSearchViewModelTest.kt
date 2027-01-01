package com.pixel.player.presentation.youtube

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.model.YouTubeFeed
import com.pixel.player.data.youtube.model.YouTubeSearchPage
import com.pixel.player.data.youtube.model.YouTubeShelf
import com.pixel.player.data.youtube.model.YouTubeTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeSearchViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(testDispatcher)

    private val isOn = MutableStateFlow(true)
    private val prefersOwnFiles = MutableStateFlow(false)
    private val track = YouTubeTrack("video_id_01", "Kerala", artists = emptyList())

    private val catalog = mockk<YouTubeMusicCatalog> {
        coEvery { search(any(), any()) } returns YouTubeSearchPage(items = listOf(track))
        coEvery { home() } returns YouTubeFeed(listOf(YouTubeShelf("Quick picks", listOf(track))))
        coEvery { moods() } returns emptyList()
    }

    /** The device has every song as a file. */
    private val library = mockk<YouTubeLibrary> {
        coEvery { playable(any()) } answers {
            firstArg<List<YouTubeTrack>>().map {
                val uri = if (prefersOwnFiles.value) "content://media/1" else YouTubeIds.songUri(it.videoId)
                Song.emptySong().copy(id = it.videoId, title = it.title, contentUriString = uri)
            }
        }
    }

    private fun TestScope.viewModel(): YouTubeSearchViewModel {
        val viewModel = YouTubeSearchViewModel(
            savedState = SavedStateHandle(),
            catalog = { catalog },
            library = { library },
            preferences = mockk<YouTubeMusicPreferences> {
                every { enabled } returns isOn
                every { preferOwnFiles } returns prefersOwnFiles
            }
        )
        viewModel.setYouTubeScope(true)
        advanceUntilIdle()
        return viewModel
    }

    private fun YouTubeSearchViewModel.foundRow(): YouTubeTrackRow {
        val found = (search.value as YouTubeLoad.Ready).value.results.single()
        return (found as YouTubeResult.Track).row
    }

    private fun YouTubeSearchViewModel.discoveredRow(): YouTubeTrackRow =
        (discover.value as YouTubeLoad.Ready).value.shelves.single().tracks.single()

    @Test
    fun `a query is not sent once Search looks in the library`() = runTest(testDispatcher) {
        val viewModel = viewModel()
        viewModel.setQuery("bonobo")
        advanceTimeBy(100)
        viewModel.setYouTubeScope(false)
        advanceUntilIdle()
        viewModel.setQuery("something private")
        advanceUntilIdle()

        coVerify(exactly = 0) { catalog.search(any(), any()) }
    }

    @Test
    fun `results are still there after a look into the library`() = runTest(testDispatcher) {
        val viewModel = viewModel()
        viewModel.setQuery("bonobo")
        advanceUntilIdle()
        viewModel.setYouTubeScope(false)
        advanceUntilIdle()
        viewModel.setYouTubeScope(true)
        advanceUntilIdle()

        assertThat(viewModel.foundRow().track).isEqualTo(track)
        coVerify(exactly = 1) { catalog.search(any(), any()) }
    }

    @Test
    fun `Discover asks for nothing more once the beta is off, and loads when it is on again`() =
        runTest(testDispatcher) {
            val answer = CompletableDeferred<YouTubeFeed>()
            coEvery { catalog.home() } coAnswers { answer.await() }
            val viewModel = viewModel()
            viewModel.loadDiscover()
            advanceUntilIdle()
            isOn.value = false
            advanceUntilIdle()
            answer.complete(YouTubeFeed(listOf(YouTubeShelf("Quick picks", listOf(track)))))
            viewModel.loadDiscover()
            advanceUntilIdle()

            coVerify(exactly = 1) { catalog.home() }
            coVerify(exactly = 0) { catalog.moods() }

            isOn.value = true
            advanceUntilIdle()
            viewModel.loadDiscover()
            advanceUntilIdle()
            assertThat(viewModel.discoveredRow().track).isEqualTo(track)
        }

    @Test
    fun `preferring own files changes what is shown without asking YouTube again`() = runTest(testDispatcher) {
        val viewModel = viewModel()
        viewModel.setQuery("bonobo")
        viewModel.loadDiscover()
        advanceUntilIdle()
        assertThat(viewModel.foundRow().isOwnFile).isFalse()
        assertThat(viewModel.discoveredRow().isOwnFile).isFalse()

        prefersOwnFiles.value = true
        advanceUntilIdle()

        assertThat(viewModel.foundRow().isOwnFile).isTrue()
        assertThat(viewModel.discoveredRow().isOwnFile).isTrue()
        coVerify(exactly = 1) { catalog.search(any(), any()) }
        coVerify(exactly = 1) { catalog.home() }
    }
}
