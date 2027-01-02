package com.pixel.player.presentation.youtube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Album
import com.pixel.player.data.youtube.YouTubeAlbumFinder
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CompleteAlbumViewModelTest {

    private val finder = mockk<YouTubeAlbumFinder>()
    private val isOn = MutableStateFlow(true)
    private val preferences = mockk<YouTubeMusicPreferences> { every { enabled } returns isOn }
    private val album = Album.empty()
    private val viewModel by lazy { CompleteAlbumViewModel({ finder }, preferences) }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.resultsSoFar(): List<YouTubeLoad<String?>> {
        val results = mutableListOf<YouTubeLoad<String?>>()
        backgroundScope.launch(UnconfinedTestDispatcher()) { viewModel.results.collect(results::add) }
        return results
    }

    @Test
    fun `a search runs once until it is done`() = runTest {
        val page = CompletableDeferred<String?>()
        coEvery { finder.find(album, any()) } coAnswers { page.await() }
        val results = resultsSoFar()

        viewModel.search(album, emptyList())
        viewModel.search(album, emptyList())
        assertThat(viewModel.isSearching.value).isTrue()
        page.complete("MPREb_1")

        assertThat(viewModel.isSearching.value).isFalse()
        assertThat(results).containsExactly(YouTubeLoad.Ready("MPREb_1"))
        coVerify(exactly = 1) { finder.find(any(), any()) }
    }

    @Test
    fun `leaving gives up the search and a page nobody opened yet`() = runTest {
        val page = CompletableDeferred<String?>()
        coEvery { finder.find(album, any()) } coAnswers { page.await() }
        viewModel.search(album, emptyList())
        viewModel.cancel()
        page.complete("MPREb_1")
        assertThat(viewModel.isSearching.value).isFalse()
        assertThat(resultsSoFar()).isEmpty()
    }

    @Test
    fun `a result that came just before leaving opens nothing on the next visit`() = runTest {
        coEvery { finder.find(album, any()) } returns "MPREb_1"
        viewModel.search(album, emptyList())

        viewModel.cancel()

        assertThat(resultsSoFar()).isEmpty()
    }

    @Test
    fun `a failure is told, and nothing is asked while YouTube Music is off`() = runTest {
        coEvery { finder.find(album, any()) } throws YouTubeException(YouTubeProblem.OFFLINE, "offline")
        val results = resultsSoFar()
        viewModel.search(album, emptyList())
        isOn.value = false
        viewModel.search(album, emptyList())

        assertThat(results).containsExactly(
            YouTubeLoad.Failed(YouTubeProblem.OFFLINE), YouTubeLoad.Failed(YouTubeProblem.UNAVAILABLE)
        ).inOrder()
        coVerify(exactly = 1) { finder.find(any(), any()) }
    }
}
