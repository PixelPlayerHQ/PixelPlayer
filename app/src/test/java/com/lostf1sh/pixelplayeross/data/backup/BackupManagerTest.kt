package com.lostf1sh.pixelplayeross.data.backup

import android.content.Context
import android.net.Uri
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.backup.format.BackupReader
import com.lostf1sh.pixelplayeross.data.backup.format.BackupFormatDetector
import com.lostf1sh.pixelplayeross.data.backup.format.BackupWriter
import com.lostf1sh.pixelplayeross.data.backup.history.BackupHistoryRepository
import com.lostf1sh.pixelplayeross.data.backup.model.BackupManifest
import com.lostf1sh.pixelplayeross.data.backup.model.BackupModuleInfo
import com.lostf1sh.pixelplayeross.data.backup.model.BackupSection
import com.lostf1sh.pixelplayeross.data.backup.model.BackupValidationResult
import com.lostf1sh.pixelplayeross.data.backup.model.DeviceInfo
import com.lostf1sh.pixelplayeross.data.backup.model.ModuleRestoreDetail
import com.lostf1sh.pixelplayeross.data.backup.model.RestoreIssue
import com.lostf1sh.pixelplayeross.data.backup.model.RestorePlan
import com.lostf1sh.pixelplayeross.data.backup.model.ValidationError
import com.lostf1sh.pixelplayeross.data.backup.module.BackupModuleHandler
import com.lostf1sh.pixelplayeross.data.backup.restore.RestoreExecutor
import com.lostf1sh.pixelplayeross.data.backup.restore.RestorePlanner
import com.lostf1sh.pixelplayeross.data.backup.validation.ValidationPipeline
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackupManagerTest {

    private val context: Context = mockk(relaxed = true)
    private val backupWriter: BackupWriter = mockk()
    private val backupReader: BackupReader = mockk()
    private val restorePlanner: RestorePlanner = mockk()
    private val restoreExecutor: RestoreExecutor = mockk()
    private val validationPipeline: ValidationPipeline = mockk()
    private val backupHistoryRepository: BackupHistoryRepository = mockk(relaxed = true)

    private val manager = BackupManager(
        context = context,
        backupWriter = backupWriter,
        backupReader = backupReader,
        restorePlanner = restorePlanner,
        restoreExecutor = restoreExecutor,
        validationPipeline = validationPipeline,
        backupHistoryRepository = backupHistoryRepository,
        handlers = emptyMap<BackupSection, BackupModuleHandler>()
    )

    private val backupUri: Uri = mockk(relaxed = true)

    init {
        coEvery { backupReader.detectFormat(backupUri) } returns Result.success(
            BackupFormatDetector.Format.PXPL_V3_ZIP
        )
    }

    @Test
    fun `inspectBackup surfaces file and module warnings in the restore plan`() = runTest {
        val plan = restorePlan(selectedModules = setOf(BackupSection.ENGAGEMENT_STATS))

        every { validationPipeline.validateFile(backupUri) } returns BackupValidationResult.Invalid(
            listOf(
                ValidationError(
                    code = "FILE_EXTENSION",
                    message = "File extension is not .pxpl.",
                    severity = com.lostf1sh.pixelplayeross.data.backup.model.Severity.WARNING
                )
            )
        )
        coEvery { restorePlanner.buildRestorePlan(backupUri) } returns Result.success(plan)
        every { validationPipeline.validateManifest(plan.manifest) } returns BackupValidationResult.Valid
        coEvery {
            backupReader.readModulePayload(backupUri, BackupSection.ENGAGEMENT_STATS.key)
        } returns Result.success("""[{"playCount": 1}]""")
        every {
            validationPipeline.validateModulePayload(
                BackupSection.ENGAGEMENT_STATS,
                """[{"playCount": 1}]""",
                plan.manifest
            )
        } returns BackupValidationResult.Invalid(
            listOf(
                ValidationError(
                    code = "MISSING_SONG_ID",
                    message = "EngagementStats[0]: missing songId",
                    module = BackupSection.ENGAGEMENT_STATS.key,
                    severity = com.lostf1sh.pixelplayeross.data.backup.model.Severity.WARNING
                )
            )
        )

        val result = manager.inspectBackup(backupUri).getOrThrow()

        assertEquals(
            listOf(
                RestoreIssue("File extension is not .pxpl."),
                RestoreIssue("Missing songId", BackupSection.ENGAGEMENT_STATS, entryCount = 1)
            ),
            result.warnings
        )
    }

    @Test
    fun `inspectBackup fails when the manifest lists a module without payload`() = runTest {
        val plan = restorePlan(selectedModules = setOf(BackupSection.FAVORITES))

        every { validationPipeline.validateFile(backupUri) } returns BackupValidationResult.Valid
        coEvery { restorePlanner.buildRestorePlan(backupUri) } returns Result.success(plan)
        every { validationPipeline.validateManifest(plan.manifest) } returns BackupValidationResult.Valid
        every {
            context.getString(R.string.backup_warning_payload_too_large, any())
        } answers {
            val sizeMb = secondArg<Array<Any>>().first()
            "Payload is ${sizeMb}MB, so preview validation was skipped to avoid running out of memory."
        }
        coEvery {
            backupReader.readModulePayload(backupUri, BackupSection.FAVORITES.key)
        } returns Result.failure(IllegalArgumentException("Module 'favorites' not found in backup"))

        val result = manager.inspectBackup(backupUri)

        assertTrue(result.isFailure)
        assertEquals(
            "Module 'favorites' not found in backup",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun `inspectBackup skips oversized module preview validation`() = runTest {
        val oversizedModule = BackupReader.MAX_MODULE_PAYLOAD_BYTES + 1L
        val plan = restorePlan(
            selectedModules = setOf(BackupSection.PLAYBACK_HISTORY),
            moduleSizeBytes = oversizedModule
        )

        every { validationPipeline.validateFile(backupUri) } returns BackupValidationResult.Valid
        coEvery { restorePlanner.buildRestorePlan(backupUri) } returns Result.success(plan)
        every { validationPipeline.validateManifest(plan.manifest) } returns BackupValidationResult.Valid
        every {
            context.getString(R.string.backup_warning_payload_too_large, any())
        } answers {
            val sizeMb = secondArg<Array<Any>>().first()
            "Payload is ${sizeMb}MB, so preview validation was skipped to avoid running out of memory."
        }

        val result = manager.inspectBackup(backupUri).getOrThrow()

        assertTrue(
            result.warnings.any {
                it.section == BackupSection.PLAYBACK_HISTORY &&
                    it.message.contains("preview validation was skipped", ignoreCase = true)
            }
        )
    }

    private fun restorePlan(
        selectedModules: Set<BackupSection>,
        moduleSizeBytes: Long = 32
    ): RestorePlan {
        val modules = selectedModules.associate { section ->
            section.key to BackupModuleInfo(
                checksum = "sha256:test",
                entryCount = 1,
                sizeBytes = moduleSizeBytes
            )
        }
        return RestorePlan(
            manifest = BackupManifest(
                schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
                appVersion = "test",
                appVersionCode = 1,
                createdAt = 1_700_000_000_000,
                deviceInfo = DeviceInfo(),
                modules = modules
            ),
            backupUri = "content://pixelplayer/test-backup",
            availableModules = selectedModules,
            selectedModules = selectedModules,
            moduleDetails = selectedModules.associateWith {
                ModuleRestoreDetail(
                    entryCount = 1,
                    sizeBytes = moduleSizeBytes,
                    willOverwrite = true
                )
            }
        )
    }
}
