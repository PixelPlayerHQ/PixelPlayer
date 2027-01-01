package com.pixel.player.presentation.youtube

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeItemPage
import com.pixel.player.data.youtube.YouTubeLibraryKind
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubePlaylist
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeAccountLibraryViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(testDispatcher)

    private val isOn = MutableStateFlow(true)
    private val accounts = FakeYouTubeAccounts().apply { account.value = YouTubeAccount("Ada") }

    private fun TestScope.viewModel(): YouTubeAccountLibraryViewModel {
        val viewModel = YouTubeAccountLibraryViewModel(
            savedState = SavedStateHandle(),
            accounts = { accounts },
            preferences = mockk<YouTubeMusicPreferences> { every { enabled } returns isOn }
        )
        advanceUntilIdle()
        return viewModel
    }

    private fun playlists(vararg names: String) = names.map { YouTubePlaylist("VL$it", it) }

    private fun YouTubeAccountLibraryViewModel.shown() = (list.value as YouTubeLoad.Ready).value

    private fun YouTubeAccountLibraryViewModel.titles() = shown().items.map { it.title }

    @Test
    fun `each kind loads when it is chosen, and only once`() = runTest(testDispatcher) {
        accounts.onLibrary = { kind ->
            YouTubeItemPage(
                if (kind == YouTubeLibraryKind.ALBUMS) listOf(YouTubeAlbum("MPREb_1", "Migration")) else playlists("a")
            )
        }
        val viewModel = viewModel()
        assertThat(accounts.requests).containsExactly("PLAYLISTS")

        viewModel.setKind(YouTubeLibraryKind.ALBUMS)
        advanceUntilIdle()
        assertThat(viewModel.titles()).containsExactly("Migration")

        viewModel.setKind(YouTubeLibraryKind.PLAYLISTS)
        advanceUntilIdle()
        assertThat(viewModel.titles()).containsExactly("a")
        assertThat(accounts.requests).containsExactly("PLAYLISTS", "ALBUMS").inOrder()
    }

    @Test
    fun `further pages are added once each until the last`() = runTest(testDispatcher) {
        accounts.onLibrary = { YouTubeItemPage(playlists("a", "b"), "page 2") }
        accounts.onMore = { YouTubeItemPage(playlists("b", "c")) }
        val viewModel = viewModel()

        viewModel.loadMore()
        viewModel.loadMore()
        advanceUntilIdle()
        viewModel.loadMore()
        advanceUntilIdle()

        assertThat(viewModel.titles()).containsExactly("a", "b", "c").inOrder()
        assertThat(accounts.requests).containsExactly("PLAYLISTS", "page 2").inOrder()
    }

    @Test
    fun `a page that fails keeps the list and can be asked for again`() = runTest(testDispatcher) {
        accounts.onLibrary = { YouTubeItemPage(playlists("a"), "page 2") }
        accounts.onMore = { throw YouTubeException(YouTubeProblem.OFFLINE, "offline") }
        val viewModel = viewModel()
        viewModel.loadMore()
        advanceUntilIdle()

        assertThat(viewModel.titles()).containsExactly("a")
        assertThat(viewModel.shown().hasMoreFailed).isTrue()

        accounts.onMore = { YouTubeItemPage(playlists("b")) }
        viewModel.loadMore()
        advanceUntilIdle()
        assertThat(viewModel.titles()).containsExactly("a", "b").inOrder()
        assertThat(viewModel.shown().hasMoreFailed).isFalse()
    }

    @Test
    fun `signing out clears every kind, and a late answer changes nothing`() = runTest(testDispatcher) {
        val late = CompletableDeferred<YouTubeItemPage>()
        accounts.onLibrary = { kind ->
            if (kind == YouTubeLibraryKind.ALBUMS) late.await() else YouTubeItemPage(playlists("of Ada"))
        }
        val viewModel = viewModel()
        viewModel.setKind(YouTubeLibraryKind.ALBUMS)
        advanceUntilIdle()

        accounts.account.value = null
        advanceUntilIdle()
        late.complete(YouTubeItemPage(listOf(YouTubeAlbum("MPREb_1", "Migration"))))
        advanceUntilIdle()
        assertThat(viewModel.list.value).isEqualTo(YouTubeLoad.Failed(YouTubeProblem.SIGNED_OUT))

        accounts.onLibrary = { YouTubeItemPage(playlists("of Bob")) }
        viewModel.setKind(YouTubeLibraryKind.PLAYLISTS)
        accounts.account.value = YouTubeAccount("Bob")
        advanceUntilIdle()
        assertThat(viewModel.titles()).containsExactly("of Bob")
    }

    @Test
    fun `an expired account is not asked for anything`() = runTest(testDispatcher) {
        accounts.account.value = YouTubeAccount("Ada", isExpired = true)
        val viewModel = viewModel()
        viewModel.load()
        advanceUntilIdle()

        assertThat(viewModel.list.value).isEqualTo(YouTubeLoad.Failed(YouTubeProblem.SIGNED_OUT))
        assertThat(accounts.requests).isEmpty()
    }

    @Test
    fun `nothing is asked for while YouTube Music is off`() = runTest(testDispatcher) {
        isOn.value = false
        viewModel()

        assertThat(accounts.requests).isEmpty()
    }
}
