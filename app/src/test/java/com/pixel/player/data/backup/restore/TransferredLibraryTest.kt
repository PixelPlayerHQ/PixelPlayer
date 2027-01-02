package com.pixel.player.data.backup.restore

import android.content.Context
import com.pixel.player.data.backup.format.BackupArchiver
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.utils.userText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TransferredLibraryTest {

    @TempDir
    lateinit var noBackupDir: File

    private val context = mockk<Context> { every { noBackupFilesDir } answers { noBackupDir } }
    private val preferences = mockk<UserPreferencesRepository> {
        every { initialSetupDoneFlow } returns flowOf(false)
    }
    private val musicDao = mockk<MusicDao>(relaxed = true) {
        coEvery { getSongCountOnce() } returns 3
        // No account and no scan would bring the song of YouTube Music back.
        coEvery { getAllSongIds() } returns listOf(1, 2, YouTubeIds.songId("dQw4w9WgXcQ"), SERVER_SONG)
    }
    private val offlineTrackDao = mockk<OfflineTrackDao>(relaxed = true)
    private val playlists = mockk<PlaylistPreferencesRepository>(relaxed = true) {
        coEvery { getPlaylistRowsOnce() } returns listOf(
            PlaylistEntity(id = "mine", name = "Mine"),
            PlaylistEntity(id = "navidrome_playlist:1", name = "On the server", source = "NAVIDROME")
        )
    }
    private val planner = mockk<RestorePlanner> {
        every { buildRestorePlan(any(), any()) } returns RestorePlan(
            manifest = BackupManifest(),
            backupUri = "",
            availableModules = SECTIONS,
            selectedModules = SECTIONS,
            moduleDetails = emptyMap()
        )
    }
    private val archiver = mockk<BackupArchiver> {
        coEvery { pack(any(), any(), any(), any()) } answers {
            firstArg<File>().writeText("archive")
            BackupManifest()
        }
    }
    private val executor = mockk<RestoreExecutor> {
        coEvery { execute(any(), any(), any()) } returns RestoreResult.Success
    }

    /** As the app builds it on every start. */
    private fun library() = TransferredLibrary(
        context = context,
        userPreferencesRepository = preferences,
        playlistPreferencesRepository = playlists,
        musicDao = musicDao,
        favoritesDao = mockk(relaxed = true),
        albumArtThemeDao = mockk(relaxed = true),
        offlineTrackDao = offlineTrackDao,
        archiver = archiver,
        backupReader = mockk(relaxed = true),
        restorePlanner = planner,
        restoreExecutor = executor
    )

    @Test
    fun `another phone's songs are packed before they are hidden, and only once`() = runTest {
        library().takeOver()
        library().takeOver()

        coVerifyOrder {
            archiver.pack(any(), any(), any(), any())
            musicDao.hideSongsKeepingUserData(listOf(1, 2, SERVER_SONG))
            executor.execute(any(), any(), any())
        }
        coVerify(exactly = 1) { archiver.pack(any(), any(), any(), any()) }
        coVerify(exactly = 1) { executor.execute(any(), any(), any()) }
        // Its server has no account here.
        coVerify(exactly = 1) { playlists.deletePlaylist(any()) }
        coVerify { playlists.deletePlaylist("navidrome_playlist:1") }
        assertFalse(TransferredLibrary.isUnchecked(context))
    }

    @Test
    fun `a phone that was already set up keeps its library`() = runTest {
        every { preferences.initialSetupDoneFlow } returns flowOf(true)

        library().takeOver()

        coVerify(exactly = 0) { musicDao.hideSongsKeepingUserData(any()) }
        coVerify(exactly = 0) { executor.execute(any(), any(), any()) }
        assertFalse(TransferredLibrary.isUnchecked(context))
    }

    @Test
    fun `a takeover that failed halfway starts over with the packed library`() = runTest {
        coEvery { executor.execute(any(), any(), any()) } returns RestoreResult.TotalFailure(userText(1))
        library().takeOver()
        assertTrue(TransferredLibrary.isUnchecked(context))

        // The library itself is gone by now; the archive still has it.
        coEvery { musicDao.getSongCountOnce() } returns 0
        coEvery { executor.execute(any(), any(), any()) } returns RestoreResult.Success
        library().takeOver()

        coVerify(exactly = 1) { archiver.pack(any(), any(), any(), any()) }
        coVerify(exactly = 2) { executor.execute(any(), any(), any()) }
        assertFalse(TransferredLibrary.isUnchecked(context))
    }

    @Test
    fun `a failed takeover is repeated after setup without touching what is new on this phone`() = runTest {
        coEvery { executor.execute(any(), any(), any()) } returns RestoreResult.TotalFailure(userText(1))
        library().takeOver()

        every { preferences.initialSetupDoneFlow } returns flowOf(true)
        coEvery { executor.execute(any(), any(), any()) } returns RestoreResult.Success
        library().takeOver()

        coVerify(exactly = 2) { executor.execute(any(), any(), any()) }
        // Once, in the first attempt.
        coVerify(exactly = 1) { musicDao.hideSongsKeepingUserData(any()) }
        coVerify(exactly = 1) { offlineTrackDao.deleteAll() }
        assertFalse(TransferredLibrary.isUnchecked(context))
    }

    @Test
    fun `a repeated takeover leaves the sections alone that the user restored meanwhile`() = runTest {
        coEvery { executor.execute(any(), any(), any()) } returns RestoreResult.TotalFailure(userText(1))
        library().apply {
            takeOver()
            keepRestored(setOf(BackupSection.FAVORITES))
        }

        val plan = slot<RestorePlan>()
        coEvery { executor.execute(any(), capture(plan), any()) } returns RestoreResult.Success
        library().takeOver()

        assertEquals(setOf(BackupSection.LYRICS), plan.captured.selectedModules)
        coVerify(exactly = 1) { musicDao.hideSongsKeepingUserData(any()) }
    }

    private companion object {
        const val SERVER_SONG = -9_000_000_000_042
        val SECTIONS = setOf(BackupSection.FAVORITES, BackupSection.LYRICS)
    }
}
