package com.pixel.player.presentation.youtube

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeItemPage
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeFeed
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.data.youtube.model.YouTubeSearchPage
import com.pixel.player.data.youtube.model.YouTubeShelf
import com.pixel.player.data.youtube.model.YouTubeTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

    private val accounts = FakeYouTubeAccounts()
    private var isAccountAsked = false
    private val isHintDismissed = MutableStateFlow(false)

    private fun TestScope.viewModel(youTube: Boolean = true): YouTubeSearchViewModel {
        val viewModel = YouTubeSearchViewModel(
            savedState = SavedStateHandle(),
            catalog = { catalog },
            library = { library },
            accounts = {
                isAccountAsked = true
                accounts
            },
            preferences = mockk<YouTubeMusicPreferences> {
                every { enabled } returns isOn
                every { preferOwnFiles } returns prefersOwnFiles
                every { signInHintDismissed } returns isHintDismissed
                coEvery { dismissSignInHint() } answers { isHintDismissed.value = true }
            }
        )
        if (!youTube) return viewModel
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

    /**
     * What the Discover screen does whenever it is there or the account is another one. Unconfined,
     * because [advanceUntilIdle] does not run what waits in the background scope.
     */
    private fun TestScope.showDiscover(viewModel: YouTubeSearchViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.accountChanges.collect { viewModel.loadDiscover() }
        }
        advanceUntilIdle()
    }

    private fun playlist(name: String) = YouTubePlaylist("VL$name", name)

    @Test
    fun `nobody looks for an account before YouTube Music is on screen`() = runTest(testDispatcher) {
        val viewModel = viewModel(youTube = false)
        advanceUntilIdle()

        assertThat(isAccountAsked).isFalse()
        assertThat(viewModel.accountSection.value).isEqualTo(YouTubeAccountSection.Unknown)
    }

    @Test
    fun `without an account Discover only hints at signing in, until that is dismissed`() = runTest(testDispatcher) {
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.isSignInHintShown.collect {} }
        showDiscover(viewModel)

        assertThat(viewModel.accountSection.value).isEqualTo(YouTubeAccountSection.SignedOut)
        assertThat(accounts.requests).isEmpty()
        assertThat(viewModel.isSignInHintShown.value).isTrue()

        viewModel.dismissSignInHint()
        advanceUntilIdle()
        assertThat(viewModel.isSignInHintShown.value).isFalse()
    }

    @Test
    fun `a slow library does not hold up Discover`() = runTest(testDispatcher) {
        val answer = CompletableDeferred<YouTubeItemPage>()
        accounts.account.value = YouTubeAccount("Ada")
        accounts.onLibrary = { answer.await() }
        val viewModel = viewModel()
        showDiscover(viewModel)

        assertThat(viewModel.accountSection.value).isEqualTo(YouTubeAccountSection.Loading)
        assertThat(viewModel.discoveredRow().track).isEqualTo(track)

        answer.complete(YouTubeItemPage(listOf(YouTubePlaylist(YouTubeAccounts.LIKED_SONGS, "Likes"), playlist("a"))))
        advanceUntilIdle()
        assertThat(viewModel.accountSection.value)
            .isEqualTo(YouTubeAccountSection.Ready(persistentListOf(playlist("a"))))
    }

    @Test
    fun `a library that fails leaves Discover alone and can be tried again`() = runTest(testDispatcher) {
        accounts.account.value = YouTubeAccount("Ada")
        accounts.onLibrary = { throw YouTubeException(YouTubeProblem.OFFLINE, "offline") }
        val viewModel = viewModel()
        showDiscover(viewModel)

        assertThat(viewModel.accountSection.value).isEqualTo(YouTubeAccountSection.Failed)
        assertThat(viewModel.discoveredRow().track).isEqualTo(track)

        accounts.onLibrary = { YouTubeItemPage(listOf(playlist("a"))) }
        viewModel.loadDiscover()
        advanceUntilIdle()
        assertThat(viewModel.accountSection.value)
            .isEqualTo(YouTubeAccountSection.Ready(persistentListOf(playlist("a"))))
        coVerify(exactly = 1) { catalog.home() }
    }

    @Test
    fun `an expired sign-in is not used, also when the library is the first to notice`() = runTest(testDispatcher) {
        accounts.account.value = YouTubeAccount("Ada")
        accounts.onLibrary = { throw YouTubeException(YouTubeProblem.SIGNED_OUT, "expired") }
        val viewModel = viewModel()
        showDiscover(viewModel)
        assertThat(viewModel.accountSection.value).isEqualTo(YouTubeAccountSection.Expired)
        val asked = accounts.requests.size

        accounts.account.value = YouTubeAccount("Ada", isExpired = true)
        advanceUntilIdle()

        assertThat(viewModel.accountSection.value).isEqualTo(YouTubeAccountSection.Expired)
        assertThat(accounts.requests).hasSize(asked)
        assertThat(viewModel.discoveredRow().track).isEqualTo(track)
    }

    @Test
    fun `signing out takes everything personal away at once, in the library scope too`() = runTest(testDispatcher) {
        accounts.account.value = YouTubeAccount("Ada")
        accounts.onLibrary = { YouTubeItemPage(listOf(playlist("private"))) }
        val viewModel = viewModel()
        viewModel.loadDiscover()
        advanceUntilIdle()
        assertThat(viewModel.accountSection.value).isInstanceOf(YouTubeAccountSection.Ready::class.java)

        viewModel.setYouTubeScope(false)
        accounts.account.value = null
        advanceUntilIdle()

        assertThat(viewModel.accountSection.value).isEqualTo(YouTubeAccountSection.SignedOut)
        assertThat(viewModel.discover.value).isEqualTo(YouTubeLoad.Loading)
        coVerify(exactly = 1) { catalog.home() }
    }

    @Test
    fun `what was asked for one account does not show up for the next`() = runTest(testDispatcher) {
        val late = CompletableDeferred<YouTubeItemPage>()
        accounts.account.value = YouTubeAccount("Ada")
        accounts.onLibrary = { late.await() }
        val viewModel = viewModel()
        showDiscover(viewModel)

        accounts.onLibrary = { YouTubeItemPage(listOf(playlist("of Bob"))) }
        accounts.account.value = YouTubeAccount("Bob")
        advanceUntilIdle()
        late.complete(YouTubeItemPage(listOf(playlist("of Ada"))))
        advanceUntilIdle()

        assertThat(viewModel.accountSection.value)
            .isEqualTo(YouTubeAccountSection.Ready(persistentListOf(playlist("of Bob"))))
        coVerify(exactly = 2) { catalog.home() }
    }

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
