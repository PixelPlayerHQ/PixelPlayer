package com.pixel.player.presentation.jellyfin.auth

import androidx.lifecycle.ViewModelStore
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.jellyfin.model.JellyfinLibrary
import com.pixel.player.data.stream.LocalNetworkAccess
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.net.ConnectException

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class JellyfinLoginViewModelTest {

    private val repository = mockk<JellyfinRepository>(relaxed = true) {
        every { isLoggedIn } returns false
        every { needsFirstSync } returns true
    }
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val localNetworkAccess = mockk<LocalNetworkAccess> {
        every { isMissing } returns false
        coEvery { explains(any(), any()) } returns false
    }

    private val twoLibraries = listOf(
        JellyfinLibrary(id = "a", name = "Lossless", collectionType = "music"),
        JellyfinLibrary(id = "b", name = "Lossy", collectionType = "music")
    )

    private fun verifySyncsStarted(count: Int) = verify(exactly = count) {
        workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
    }

    private fun JellyfinLoginViewModel.closeScreen() {
        ViewModelStore().also { it.put("login", this) }.clear()
    }

    private fun loginWithLibraries(libraries: List<JellyfinLibrary>): JellyfinLoginViewModel {
        coEvery { repository.login(any(), any(), any()) } returns Result.success("wolf")
        coEvery { repository.getLibraries() } returns Result.success(libraries)
        return JellyfinLoginViewModel(repository, workManager, localNetworkAccess)
    }

    @Test
    fun `server with multiple music libraries asks for selection before syncing`() = runTest {
        val viewModel = loginWithLibraries(
            listOf(
                JellyfinLibrary(id = "a", name = "Lossless", collectionType = "music"),
                JellyfinLibrary(id = "b", name = "Lossy", collectionType = "music"),
                JellyfinLibrary(id = "c", name = "Movies", collectionType = "movies")
            )
        )

        viewModel.login("http://server", "wolf", "pw")
        advanceUntilIdle()

        val state = viewModel.state.value
        assertThat(state).isInstanceOf(JellyfinLoginState.SelectLibraries::class.java)
        assertThat((state as JellyfinLoginState.SelectLibraries).libraries).hasSize(3)
        verify(exactly = 0) {
            workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
        }
    }

    @Test
    fun `server with a single music library skips selection and starts sync`() = runTest {
        val viewModel = loginWithLibraries(
            listOf(
                JellyfinLibrary(id = "a", name = "Music", collectionType = "music"),
                JellyfinLibrary(id = "c", name = "Movies", collectionType = "movies")
            )
        )

        viewModel.login("http://server", "wolf", "pw")
        advanceUntilIdle()

        assertThat(viewModel.state.value)
            .isEqualTo(JellyfinLoginState.Success("wolf"))
        verify(exactly = 1) {
            workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
        }
    }

    @Test
    fun `library fetch failure falls back to syncing everything`() = runTest {
        coEvery { repository.login(any(), any(), any()) } returns Result.success("wolf")
        coEvery { repository.getLibraries() } returns Result.failure(Exception("boom"))
        val viewModel = JellyfinLoginViewModel(repository, workManager, localNetworkAccess)

        viewModel.login("http://server", "wolf", "pw")
        advanceUntilIdle()

        assertThat(viewModel.state.value)
            .isEqualTo(JellyfinLoginState.Success("wolf"))
        verify(exactly = 1) {
            workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
        }
    }

    @Test
    fun `confirming a selection persists it and starts the first sync`() = runTest {
        val viewModel = loginWithLibraries(
            listOf(
                JellyfinLibrary(id = "a", name = "Lossless", collectionType = "music"),
                JellyfinLibrary(id = "b", name = "Lossy", collectionType = "music")
            )
        )
        viewModel.login("http://server", "wolf", "pw")
        advanceUntilIdle()

        viewModel.confirmLibrarySelection(setOf("a"))
        advanceUntilIdle()

        assertThat(viewModel.state.value)
            .isEqualTo(JellyfinLoginState.Success("wolf"))
        coVerify(exactly = 1) { repository.setSelectedLibraryIds(setOf("a"), twoLibraries) }
        verify(exactly = 1) {
            workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
        }
    }

    @Test
    fun `skipping the selection keeps the default and still starts sync`() = runTest {
        val viewModel = loginWithLibraries(
            listOf(
                JellyfinLibrary(id = "a", name = "Lossless", collectionType = "music"),
                JellyfinLibrary(id = "b", name = "Lossy", collectionType = "music")
            )
        )
        viewModel.login("http://server", "wolf", "pw")
        advanceUntilIdle()

        viewModel.skipLibrarySelection()
        advanceUntilIdle()

        assertThat(viewModel.state.value)
            .isEqualTo(JellyfinLoginState.Success("wolf"))
        coVerify(exactly = 0) { repository.setSelectedLibraryIds(any(), any()) }
        verify(exactly = 1) {
            workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
        }
    }

    @Test
    fun `closing the screen while the libraries load still starts the first sync`() = runTest {
        coEvery { repository.login(any(), any(), any()) } returns Result.success("wolf")
        coEvery { repository.getLibraries() } coAnswers { CompletableDeferred<Nothing>().await() }
        val viewModel = JellyfinLoginViewModel(repository, workManager, localNetworkAccess)
        viewModel.login("http://server", "wolf", "pw")
        advanceUntilIdle()
        verifySyncsStarted(0)

        viewModel.closeScreen()
        advanceUntilIdle()

        verifySyncsStarted(1)
    }

    @Test
    fun `closing the screen before the account is saved starts nothing`() = runTest {
        every { repository.needsFirstSync } returns false
        coEvery { repository.login(any(), any(), any()) } coAnswers { CompletableDeferred<Nothing>().await() }
        val viewModel = JellyfinLoginViewModel(repository, workManager, localNetworkAccess)
        viewModel.login("http://server", "wolf", "pw")
        advanceUntilIdle()

        viewModel.closeScreen()
        advanceUntilIdle()

        verifySyncsStarted(0)
    }

    @Test
    fun `signing in again keeps the library choice instead of asking`() = runTest {
        every { repository.needsFirstSync } returns false
        val viewModel = loginWithLibraries(twoLibraries)

        viewModel.login("http://server", "wolf", "pw")
        advanceUntilIdle()

        assertThat(viewModel.state.value).isEqualTo(JellyfinLoginState.Success("wolf"))
        coVerify(exactly = 0) { repository.setSelectedLibraryIds(any(), any()) }
        verifySyncsStarted(1)
    }

    @Test
    fun `a local server waits for the local network permission instead of failing`() = runTest {
        every { localNetworkAccess.isMissing } returns true
        val viewModel = loginWithLibraries(emptyList())

        viewModel.login("http://192.168.1.20:8096", "wolf", "pw")
        advanceUntilIdle()

        assertThat(viewModel.state.value).isEqualTo(JellyfinLoginState.NeedsLocalNetwork)
        coVerify(exactly = 0) { repository.login(any(), any(), any()) }
    }

    @Test
    fun `a domain that leads to the local network asks for the permission once it can't be reached`() = runTest {
        val url = "https://jellyfin.example.com"
        val refused = ConnectException("EPERM")
        every { localNetworkAccess.isMissing } returns true
        coEvery { localNetworkAccess.explains(refused, url) } returns true
        coEvery { repository.login(any(), any(), any()) } returns Result.failure(refused)
        val viewModel = JellyfinLoginViewModel(repository, workManager, localNetworkAccess)

        viewModel.login(url, "wolf", "pw")
        advanceUntilIdle()
        assertThat(viewModel.state.value).isEqualTo(JellyfinLoginState.NeedsLocalNetwork)

        // Granted, but the server is down after all.
        every { localNetworkAccess.isMissing } returns false
        coEvery { localNetworkAccess.explains(any(), any()) } returns false
        viewModel.login(url, "wolf", "pw")
        advanceUntilIdle()
        assertThat(viewModel.state.value).isInstanceOf(JellyfinLoginState.Error::class.java)
    }
}
