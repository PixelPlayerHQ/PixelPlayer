package com.pixel.player.presentation.navidrome.dashboard

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.navidrome.NavidromeAccountRecord
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.navidrome.model.NavidromeMusicFolder
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.worker.NavidromeSyncWorker
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class NavidromeDashboardViewModelTest {

    private val home = record("https://home.example")
    private val work = record("https://work.example")
    private val homeRecord = MutableStateFlow(home)
    private val homeRepository = repository(home, homeRecord)
    private val workRepository = repository(work, MutableStateFlow(work))
    private val jobs = MutableStateFlow<List<WorkInfo>>(emptyList())
    private val appPlaylists = MutableStateFlow<Set<String>>(emptySet())

    private fun record(url: String) = NavidromeAccountRecord(
        credentials = NavidromeCredentials(url, "alice", "pw"),
        authMethod = NavidromeAuthMethod.TOKEN,
        capabilities = null
    )

    private fun repository(account: NavidromeAccountRecord, record: MutableStateFlow<NavidromeAccountRecord>) =
        mockk<NavidromeRepository>(relaxed = true) {
            every { accountId } returns account.id
            every { legacyIds } returns false
            every { isLoggedIn } returns true
            every { isFullSyncDue } returns false
            every { isLoggedInFlow } returns MutableStateFlow(true)
            every { recordFlow } returns record
            every { lastSyncError } returns MutableStateFlow(null)
            every { selectedMusicFolderIdsFlow } returns flowOf(emptySet())
            coEvery { getMusicFolders() } returns Result.success(emptyList())
        }

    private val accounts = mockk<NavidromeAccounts> {
        val byId = mapOf(home.id to homeRepository, work.id to workRepository)
        every { summaries } returns MutableStateFlow(listOf(home.toSummary(), work.toSummary()))
        every { repositories } returns MutableStateFlow(byId.values.toList())
        every { enabledRepositories } returns MutableStateFlow(byId.values.toList())
        every { legacyAccountId } returns null
        every { this@mockk.get(any<String>()) } answers { byId[firstArg<String>()] }
    }
    private val writeBack = mockk<NavidromePlaylistWriteBack> {
        every { readOnlyPlaylistIds } returns MutableStateFlow(emptySet())
    }
    private val playlistPreferences = mockk<PlaylistPreferencesRepository> {
        coEvery { getPlaylistOnce(any()) } answers {
            firstArg<String>().takeIf { it in appPlaylists.value }?.let { Playlist(id = it, name = "P", songIds = emptyList()) }
        }
    }
    private val workManager = mockk<WorkManager>(relaxed = true) {
        every { getWorkInfosForUniqueWorkFlow(any()) } returns jobs
    }

    private fun viewModel() =
        NavidromeDashboardViewModel(accounts, workManager, writeBack, playlistPreferences, mockk<Context>(relaxed = true))

    private val folder = NavidromeMusicFolder(id = "1", name = "Music")

    @Test
    fun `another server's music folders are gone at once and can't be chosen for the new one`() = runTest {
        coEvery { homeRepository.getMusicFolders() } returns Result.success(listOf(folder))
        coEvery { workRepository.getMusicFolders() } coAnswers { awaitCancellation() }
        val viewModel = viewModel()
        advanceUntilIdle()
        assertThat(viewModel.musicFolders.value)
            .isEqualTo(NavidromeMusicFoldersState(home.id, persistentListOf(folder)))

        viewModel.selectAccount(work.id)
        advanceUntilIdle()
        viewModel.setSelectedMusicFolderIds(home.id, setOf("1"))

        assertThat(viewModel.musicFolders.value).isEqualTo(NavidromeMusicFoldersState(work.id))
        verify(exactly = 0) { homeRepository.setSelectedMusicFolderIds(any(), any()) }
        verify(exactly = 0) { workRepository.setSelectedMusicFolderIds(any(), any()) }
    }

    @Test
    fun `music folders that failed to load are read again after a sync or on request`() = runTest {
        coEvery { homeRepository.getMusicFolders() } returns Result.failure(IOException("offline"))
        val viewModel = viewModel()
        advanceUntilIdle()
        assertThat(viewModel.musicFolders.value.loadFailed).isTrue()

        coEvery { homeRepository.getMusicFolders() } returns Result.success(listOf(folder))
        homeRecord.value = home.copy(lastFullSyncTime = 5L)
        advanceUntilIdle()
        assertThat(viewModel.musicFolders.value)
            .isEqualTo(NavidromeMusicFoldersState(home.id, persistentListOf(folder)))

        val added = NavidromeMusicFolder(id = "2", name = "Audiobooks")
        coEvery { homeRepository.getMusicFolders() } returns Result.success(listOf(folder, added))
        viewModel.reloadMusicFolders()
        advanceUntilIdle()
        assertThat(viewModel.musicFolders.value.folders).containsExactly(folder, added)
    }

    @Test
    fun `the sync button replaces a job that waits to try again but not a running one`() = runTest {
        val viewModel = viewModel()
        jobs.value = listOf(job(WorkInfo.State.RUNNING))
        viewModel.syncAllPlaylistsAndSongs()
        advanceUntilIdle()
        val name = NavidromeSyncWorker.allSyncWorkName(home.id)
        verify { workManager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, any<OneTimeWorkRequest>()) }

        jobs.value = listOf(job(WorkInfo.State.ENQUEUED))
        viewModel.syncAllPlaylistsAndSongs()
        advanceUntilIdle()
        verify { workManager.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, any<OneTimeWorkRequest>()) }
    }

    @Test
    fun `opening a playlist the app doesn't have yet waits for its sync`() = runTest {
        val appPlaylistId = "navidrome_playlist:${home.id}:p1"
        val playlistJob = MutableSharedFlow<WorkInfo>(replay = 1)
        every { workManager.getWorkInfoByIdFlow(any()) } returns playlistJob
        val viewModel = viewModel()
        val opened = mutableListOf<String>()
        backgroundScope.launch { viewModel.openPlaylist.collect { opened += it } }
        advanceUntilIdle()

        viewModel.openPlaylist("p1")
        playlistJob.emit(job(WorkInfo.State.RUNNING))
        advanceUntilIdle()
        assertThat(opened).isEmpty()

        appPlaylists.value = setOf(appPlaylistId)
        playlistJob.emit(job(WorkInfo.State.SUCCEEDED))
        advanceUntilIdle()
        assertThat(opened).containsExactly(appPlaylistId)
    }

    private fun job(jobState: WorkInfo.State): WorkInfo = mockk(relaxed = true) {
        every { state } returns jobState
    }
}
