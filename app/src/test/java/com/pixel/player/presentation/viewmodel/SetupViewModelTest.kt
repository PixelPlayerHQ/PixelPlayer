package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.R
import com.pixel.player.data.backup.BackupManager
import com.pixel.player.data.backup.format.BackupEncryptedException
import com.pixel.player.data.backup.format.BackupWrongPassphraseException
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.userText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class SetupViewModelTest {
    @JvmField
    @RegisterExtension
    val main = MainCoroutineExtension(UnconfinedTestDispatcher())

    private val store = ViewModelStore()
    private val backups = mockk<BackupManager>(relaxUnitFun = true)
    private val context = mockk<Context>(relaxed = true)
    private val uri = mockk<Uri>()
    private val plan = RestorePlan(
        manifest = BackupManifest(),
        backupUri = "content://backups/oss.pxpl",
        availableModules = setOf(BackupSection.PLAYLISTS, BackupSection.FAVORITES),
        selectedModules = setOf(BackupSection.PLAYLISTS, BackupSection.FAVORITES),
        moduleDetails = emptyMap()
    )
    private lateinit var viewModel: SetupViewModel

    @BeforeEach
    fun setUp() {
        mockkStatic(Environment::class, Uri::class)
        every { Environment.getExternalStorageDirectory() } returns File(".")
        every { context.getSystemService(Context.STORAGE_SERVICE) } returns mockk<StorageManager>(relaxed = true)
        every { Uri.parse(plan.backupUri) } returns uri
        val preferences = mockk<UserPreferencesRepository>(relaxed = true) {
            every { initialSetupDoneFlow } returns flowOf(false)
        }
        val factory = viewModelFactory {
            initializer {
                SetupViewModel(
                    userPreferencesRepository = preferences,
                    themePreferencesRepository = mockk(relaxed = true),
                    syncManager = mockk(relaxed = true),
                    backupManager = backups,
                    musicRepository = mockk(),
                    context = context
                )
            }
        }
        viewModel = ViewModelProvider.create(store, factory)[SetupViewModel::class]
    }

    @AfterEach
    fun tearDown() {
        store.clear()
        unmockkStatic(Environment::class, Uri::class)
    }

    @Test
    fun `encrypted backup prompts and retries before restoring only the selected modules`() = runTest {
        coEvery { backups.inspectBackup(uri, null) } returns Result.failure(BackupEncryptedException())
        coEvery { backups.inspectBackup(uri, "wrong") } returns Result.failure(BackupWrongPassphraseException())
        coEvery { backups.inspectBackup(uri, "correct") } returns Result.success(plan)
        coEvery { backups.restore(uri, any(), any()) } returns RestoreResult.Success

        viewModel.events.test {
            viewModel.inspectBackupFile(uri)
            assertThat(viewModel.uiState.value.backupPasswordRequest).isEqualTo(BackupPasswordRequest(uri))
            viewModel.inspectBackupFile(uri, "wrong")
            assertThat(viewModel.uiState.value.backupPasswordRequest)
                .isEqualTo(BackupPasswordRequest(uri, wrongPassword = true))
            assertThat(viewModel.uiState.value.restorePlan).isNull()
            expectNoEvents()

            viewModel.inspectBackupFile(uri, "correct")
            assertThat(viewModel.uiState.value.backupPasswordRequest).isNull()
            assertThat(viewModel.uiState.value.restorePlan).isEqualTo(plan)
            val selected = setOf(BackupSection.FAVORITES)
            viewModel.updateRestorePlanSelection(selected)
            viewModel.restoreFromPlan()

            coVerify(exactly = 1) { backups.restore(uri, plan.copy(selectedModules = selected), any()) }
            assertThat(awaitItem()).isInstanceOf(SetupEvent.RestoreCompleted::class.java)
            assertThat(viewModel.uiState.value.restorePlan).isNull()
        }
    }

    @Test
    fun `canceling a password request allows a plain backup to open without a prompt`() {
        val encryptedUri = mockk<Uri>()
        coEvery { backups.inspectBackup(encryptedUri, null) } returns Result.failure(BackupEncryptedException())
        coEvery { backups.inspectBackup(uri, null) } returns Result.success(plan)
        viewModel.inspectBackupFile(encryptedUri)
        viewModel.clearRestorePlan()
        assertThat(viewModel.uiState.value.backupPasswordRequest).isNull()

        viewModel.inspectBackupFile(uri)

        assertThat(viewModel.uiState.value.backupPasswordRequest).isNull()
        assertThat(viewModel.uiState.value.restorePlan).isEqualTo(plan)
    }

    @Test
    fun `dismissing an unlocked preview discards its decrypted file without restoring`() {
        coEvery { backups.inspectBackup(uri, "correct") } returns Result.success(plan)
        viewModel.inspectBackupFile(uri, "correct")

        viewModel.clearRestorePlan()

        assertThat(viewModel.uiState.value.restorePlan).isNull()
        verify(exactly = 1) { backups.discardDecryptedBackup(uri) }
        coVerify(exactly = 0) { backups.restore(any(), any(), any()) }
    }

    @Test
    fun `failed validation closes the password prompt and reports an invalid backup`() = runTest {
        coEvery { backups.inspectBackup(uri, "correct") } returns
            Result.failure(UserTextException(userText(R.string.backup_error_damaged), "bad manifest"))
        every { context.getString(R.string.backup_error_damaged) } returns "The file is damaged."
        every { context.getString(R.string.backup_invalid_format, "The file is damaged.") } returns "Invalid backup"

        viewModel.events.test {
            viewModel.inspectBackupFile(uri, "correct")
            assertThat(awaitItem()).isEqualTo(SetupEvent.Message("Invalid backup"))
        }
        assertThat(viewModel.uiState.value.backupPasswordRequest).isNull()
        verify { backups.discardDecryptedBackup(uri) }
    }

    @Test
    fun `leaving setup with an unlocked preview discards the decrypted file`() {
        coEvery { backups.inspectBackup(uri, "correct") } returns Result.success(plan)
        viewModel.inspectBackupFile(uri, "correct")

        store.clear()

        verify(exactly = 1) { backups.discardDecryptedBackup(uri) }
        coVerify(exactly = 0) { backups.restore(any(), any(), any()) }
    }

    @Test
    fun `canceling setup while unlocking discards the decrypted file`() {
        coEvery { backups.inspectBackup(uri, "correct") } coAnswers { awaitCancellation() }
        viewModel.inspectBackupFile(uri, "correct")
        assertThat(viewModel.uiState.value.isBackupInProgress).isTrue()
        viewModel.inspectBackupFile(uri, "second submission")
        coVerify(exactly = 1) { backups.inspectBackup(any(), any()) }

        store.clear()

        verify { backups.discardDecryptedBackup(uri) }
    }
}
