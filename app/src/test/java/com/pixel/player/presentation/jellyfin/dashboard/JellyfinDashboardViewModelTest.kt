package com.pixel.player.presentation.jellyfin.dashboard

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.R
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.jellyfin.JellyfinSyncOutcome
import com.pixel.player.data.jellyfin.JellyfinSyncState
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.network.jellyfin.JellyfinHttpException
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.stream.BulkSyncResult
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class JellyfinDashboardViewModelTest {

    private val syncState = MutableStateFlow(JellyfinSyncState())
    private val jobs = MutableStateFlow<List<WorkInfo>>(emptyList())
    private val appPlaylists = mutableListOf<Playlist>()

    private val repository = mockk<JellyfinRepository>(relaxed = true) {
        every { syncState } returns this@JellyfinDashboardViewModelTest.syncState
        every { isLoggedInFlow } returns MutableStateFlow(true)
        every { sessionExpiredFlow } returns MutableStateFlow(false)
        every { selectedLibraryIdsFlow } returns flowOf(emptySet())
        every { syncFavoritesFlow } returns flowOf(false)
        every { librarySelectionNeedsSyncFlow } returns flowOf(false)
        every { getPlaylists() } returns flowOf(emptyList())
        every { isFullSyncDue } returns false
        coEvery { getLibraries() } returns Result.success(emptyList())
    }
    private val writeBack = mockk<JellyfinPlaylistWriteBack>(relaxed = true) {
        every { readOnlyPlaylistIds } returns MutableStateFlow(emptySet())
        every { hasPendingChanges(any()) } returns false
    }
    private val playlistPreferences = mockk<PlaylistPreferencesRepository>(relaxed = true) {
        coEvery { getPlaylistOnce(any()) } answers {
            val id = firstArg<String>()
            appPlaylists.find { it.id == id }
        }
    }
    private val workManager = mockk<WorkManager>(relaxed = true) {
        every { getWorkInfosForUniqueWorkFlow(any()) } returns jobs
    }

    private fun viewModel() = JellyfinDashboardViewModel(repository, writeBack, playlistPreferences, workManager)

    @Test
    fun `a partly failed sync is an error that names the part`() = runTest {
        val viewModel = viewModel()
        advanceUntilIdle()

        val result = BulkSyncResult(2, 0, 0, libraryError = JellyfinHttpException(503, "Unavailable"))
        syncState.value = JellyfinSyncState(lastOutcome = JellyfinSyncOutcome(Result.success(result)))
        advanceUntilIdle()

        val message = viewModel.syncMessage.value!!
        assertThat(message.isError).isTrue()
        assertThat(message.text.id).isEqualTo(R.string.jellyfin_sync_library_failed)
    }

    @Test
    fun `the sync button replaces a job that waits to try again`() = runTest {
        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.syncAllPlaylistsAndSongs()
        verify { workManager.enqueueUniqueWork(any(), ExistingWorkPolicy.KEEP, any<OneTimeWorkRequest>()) }

        jobs.value = listOf(
            mockk {
                every { state } returns WorkInfo.State.ENQUEUED
                every { runAttemptCount } returns 1
            }
        )
        advanceUntilIdle()
        viewModel.syncAllPlaylistsAndSongs()
        verify { workManager.enqueueUniqueWork(any(), ExistingWorkPolicy.REPLACE, any<OneTimeWorkRequest>()) }
    }

    @Test
    fun `opening a playlist the app doesn't have yet syncs it first`() = runTest {
        coEvery { repository.syncPlaylistSongs("p1") } answers {
            appPlaylists += Playlist(id = "jellyfin_playlist:p1", name = "P", songIds = emptyList())
            Result.success(0)
        }
        coEvery { repository.syncPlaylistSongs("p2") } returns Result.failure(JellyfinHttpException(404, "Not Found"))
        val viewModel = viewModel()
        val opened = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.openPlaylist.collect { opened += it } }
        advanceUntilIdle()

        viewModel.openPlaylist("p1")
        viewModel.openPlaylist("p2")
        advanceUntilIdle()

        assertThat(opened).containsExactly("jellyfin_playlist:p1")
        assertThat(viewModel.playlistSyncs.value.getValue("p2").message.isError).isTrue()
    }

    @Test
    fun `opening a playlist that is being synced waits for it`() = runTest {
        val answer = CompletableDeferred<Unit>()
        coEvery { repository.syncPlaylistSongs("p1") } coAnswers {
            answer.await()
            appPlaylists += Playlist(id = "jellyfin_playlist:p1", name = "P", songIds = emptyList())
            Result.success(0)
        }
        val viewModel = viewModel()
        val opened = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.openPlaylist.collect { opened += it } }
        viewModel.syncPlaylistSongs("p1")
        advanceUntilIdle()

        viewModel.openPlaylist("p1")
        advanceUntilIdle()
        assertThat(opened).isEmpty()

        answer.complete(Unit)
        advanceUntilIdle()
        assertThat(opened).containsExactly("jellyfin_playlist:p1")
    }
}
