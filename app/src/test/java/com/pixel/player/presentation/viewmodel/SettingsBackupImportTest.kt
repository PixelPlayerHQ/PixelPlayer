package com.pixel.player.presentation.viewmodel

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.backup.BackupManager
import com.pixel.player.data.backup.model.RestorePlan
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsBackupImportTest {

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(UnconfinedTestDispatcher())

    private val uri = mockk<Uri>(relaxed = true)
    private val backups = mockk<BackupManager>(relaxed = true)

    @Test
    fun `an import closed while its backup is inspected does not come back with its plan`() {
        val inspected = CompletableDeferred<Result<RestorePlan>>()
        coEvery { backups.inspectBackup(uri, any()) } coAnswers { inspected.await() }
        val viewModel = createViewModel()
        viewModel.inspectBackupFile(uri)
        assertThat(viewModel.uiState.value.isInspectingBackup).isTrue()

        viewModel.clearRestorePlan()
        inspected.complete(Result.success(mockk(relaxed = true)))

        assertThat(viewModel.uiState.value.restorePlan).isNull()
        assertThat(viewModel.uiState.value.isInspectingBackup).isFalse()
        verify { backups.discardInspectedBackup(uri) }
    }

    private fun createViewModel() = SettingsViewModel(
        userPreferencesRepository = mockk(relaxed = true),
        themePreferencesRepository = mockk(relaxed = true),
        colorSchemeProcessor = mockk(relaxed = true),
        syncManager = mockk(relaxed = true),
        lyricsRepository = mockk(relaxed = true),
        musicRepository = mockk(relaxed = true),
        playlistPreferencesRepository = mockk(relaxed = true),
        navidromeAccountsLoader = mockk(relaxed = true),
        backupManager = backups,
        folderArtworkSettingsCoordinator = mockk(relaxed = true),
        cueFoldersPreferences = mockk(relaxed = true),
        folderGrants = mockk(relaxed = true),
        context = mockk(relaxed = true),
        appScope = TestScope(),
        savedStateHandle = SavedStateHandle()
    )
}
