package com.pixel.player.presentation.youtube

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.account.AccountMark
import com.pixel.player.data.youtube.model.YouTubeFeed
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeBrowseViewModelTest {

    private val catalog = mockk<YouTubeMusicCatalog> { coEvery { browse(any()) } returns YouTubeFeed(emptyList()) }
    private val preferences = mockk<YouTubeMusicPreferences> {
        every { enabled } returns flowOf(true)
        every { preferOwnFiles } returns flowOf(true)
    }
    private val me = YouTubeAccount("Me", handle = "@me")
    private val accounts = FakeYouTubeAccounts().apply { account.value = me }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(browseId: String = AccountMark.put("owner", "FEmusic_mixes")) = YouTubeBrowseViewModel(
        SavedStateHandle(mapOf("browseId" to browseId)), { catalog }, { mockk<YouTubeLibrary>() }, preferences, { accounts }
    )

    @Test
    fun `a page of recommendations is closed when somebody else signs in, or nobody is`() = runTest {
        for (next in listOf(YouTubeAccount("Other", handle = "@other"), null)) {
            accounts.account.value = me
            val viewModel = viewModel()
            assertThat(viewModel.isClosed.value).isFalse()

            accounts.account.value = next

            assertThat(viewModel.isClosed.value).isTrue()
            assertThat(viewModel.state.value).isEqualTo(YouTubeLoad.Loading)
        }
        // The new account isn't even asked for it.
        coVerify(exactly = 2) { catalog.browse(any()) }
    }

    @Test
    fun `it stays while the same person has to sign in again, and then loads`() = runTest {
        val viewModel = viewModel()
        coEvery { catalog.browse(any()) } throws YouTubeException(YouTubeProblem.SIGNED_OUT, "expired")

        accounts.account.value = me.copy(isExpired = true)
        assertThat(viewModel.state.value).isEqualTo(YouTubeLoad.Failed(YouTubeProblem.SIGNED_OUT))

        coEvery { catalog.browse(any()) } returns YouTubeFeed(emptyList())
        accounts.account.value = me
        assertThat(viewModel.state.value).isInstanceOf(YouTubeLoad.Ready::class.java)
        assertThat(viewModel.isClosed.value).isFalse()
    }

    @Test
    fun `it is closed when YouTube no longer has it after signing in again`() = runTest {
        val viewModel = viewModel()
        accounts.account.value = me.copy(isExpired = true)
        coEvery { catalog.browse(any()) } throws YouTubeException(YouTubeProblem.UNAVAILABLE, "gone")

        accounts.account.value = me

        assertThat(viewModel.isClosed.value).isTrue()
    }

    @Test
    fun `a mood is the same for everyone`() = runTest {
        val viewModel = viewModel("FEmusic_moods_and_genres_category")

        accounts.account.value = null

        assertThat(viewModel.isClosed.value).isFalse()
        coVerify(exactly = 1) { catalog.browse(any()) }
    }
}
