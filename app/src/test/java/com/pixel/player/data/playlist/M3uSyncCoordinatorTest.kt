package com.pixel.player.data.playlist

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.preferences.M3uSyncConfig
import com.pixel.player.data.preferences.M3uSyncPreferences
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class M3uSyncCoordinatorTest {

    private val workManager = mockk<WorkManager>(relaxed = true)
    private val preferences = mockk<M3uSyncPreferences>()
    private val playlistRepository = mockk<PlaylistPreferencesRepository>()
    private val lastLibraryScan = MutableStateFlow(EDIT_TIME)
    private val userPreferences = mockk<UserPreferencesRepository> {
        every { lastSyncTimestampFlow } returns lastLibraryScan
    }

    private val road = Playlist("road", "Road trip", listOf("41"), createdAt = EDIT_TIME, lastModified = EDIT_TIME)

    /** Like Room's, it emits again on every write to the playlist tables, changed or not. */
    private val playlists = MutableSharedFlow<List<Playlist>>(replay = 1)

    private fun TestScope.startCoordinator(): M3uSyncCoordinator {
        every { preferences.configFlow } returns flowOf(M3uSyncConfig(treeUri = "content://tree/music"))
        every { playlistRepository.userPlaylistsFlow } returns playlists
        playlists.tryEmit(listOf(road))
        val coordinator =
            M3uSyncCoordinator(workManager, preferences, playlistRepository, userPreferences, backgroundScope)
        coordinator.start()
        advanceTimeBy(DEBOUNCE_WAIT_MS)
        runCurrent()
        return coordinator
    }

    private fun verifyExportsRequested(times: Int) = verify(exactly = times) {
        workManager.enqueueUniqueWork(
            "automatic_m3u_sync_immediate",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            any<OneTimeWorkRequest>(),
        )
    }

    @Test
    fun `opening the app syncs once, and coming back within a minute does not sync again`() = runTest {
        val coordinator = startCoordinator()

        coordinator.onAppForeground()
        runCurrent()
        coordinator.onAppForeground()
        runCurrent()

        verifyExportsRequested(times = 1)
    }

    @Test
    fun `a change to a playlist's songs alone requests an export`() = runTest {
        startCoordinator()

        // Songs filled in after a restore keep the playlist's date.
        playlists.emit(listOf(road.copy(songIds = listOf("41", "42"))))
        advanceTimeBy(DEBOUNCE_WAIT_MS)
        runCurrent()

        verifyExportsRequested(times = 1)
    }

    @Test
    fun `playlists emitted again unchanged don't request an export`() = runTest {
        startCoordinator()

        playlists.emit(listOf(road.copy()))
        advanceTimeBy(DEBOUNCE_WAIT_MS)
        runCurrent()

        verifyExportsRequested(times = 0)
    }

    @Test
    fun `the first library scan is followed by a sync, later ones aren't`() = runTest {
        lastLibraryScan.value = 0L
        startCoordinator()
        verifyExportsRequested(times = 0)

        lastLibraryScan.value = EDIT_TIME
        runCurrent()
        lastLibraryScan.value = EDIT_TIME + 1
        runCurrent()

        verifyExportsRequested(times = 1)
    }

    private companion object {
        const val EDIT_TIME = 1_700_000_000_000L
        /** Longer than the coordinator's playlist-change debounce. */
        const val DEBOUNCE_WAIT_MS = 2_000L
    }
}
