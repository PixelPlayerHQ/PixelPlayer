package com.pixel.player.data.backup.restore

import android.net.Uri
import com.pixel.player.R
import com.pixel.player.data.equalizer.GraphicEqController
import com.pixel.player.utils.UserText
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.userText
import com.pixel.player.data.backup.format.BackupReader
import com.pixel.player.data.backup.model.BackupOperationType
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupTransferProgressUpdate
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.backup.model.userText
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.backup.validation.ValidationPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RestoreExecutor @Inject constructor(
    private val backupReader: BackupReader,
    private val validationPipeline: ValidationPipeline,
    private val handlers: Map<BackupSection, @JvmSuppressWildcards BackupModuleHandler>,
    private val equalizer: dagger.Lazy<GraphicEqController>
) {
    companion object {
        private const val TAG = "RestoreExecutor"
    }

    suspend fun execute(
        uri: Uri,
        plan: RestorePlan,
        onProgress: (BackupTransferProgressUpdate) -> Unit
    ): RestoreResult = withContext(Dispatchers.IO) {
        val selectedModules = plan.selectedModules.toList().sortedBy { it.key }
        val totalSteps = selectedModules.size * 2 + 3
        var step = 0

        reportProgress(onProgress, ++step, totalSteps, userText(R.string.restore_progress_snapshot), userText(R.string.restore_progress_snapshot_desc))

        val snapshots = mutableMapOf<BackupSection, String>()
        try {
            selectedModules.forEach { section ->
                val handler = handlers[section]
                if (handler != null) {
                    snapshots[section] = handler.snapshot()
                }
            }
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Snapshot phase failed")
            return@withContext RestoreResult.TotalFailure(userText(R.string.restore_error_snapshot))
        }

        reportProgress(onProgress, ++step, totalSteps, userText(R.string.backup_progress_preparing_restore), userText(R.string.restore_progress_one_at_a_time))

        val restoredModules = mutableListOf<BackupSection>()
        var currentSection: BackupSection? = null
        try {
            selectedModules.forEach { section ->
                currentSection = section
                val moduleInfo = plan.manifest.modules[section.key]
                if (moduleInfo != null &&
                    moduleInfo.sizeBytes > BackupReader.MAX_MODULE_PAYLOAD_BYTES
                ) {
                    throw UserTextException(
                        userText(R.string.backup_error_too_large),
                        "Backup payload for ${section.key} is ${moduleInfo.sizeBytes / (1024 * 1024)}MB, " +
                            "which exceeds the ${BackupReader.MAX_MODULE_PAYLOAD_BYTES / (1024 * 1024)}MB restore safety limit."
                    )
                }

                val payload = backupReader.readModulePayload(uri, section.key).getOrThrow()

                val validationResult = validationPipeline.validateModulePayload(
                    section, payload, plan.manifest
                )
                if (validationResult is BackupValidationResult.Invalid && validationResult.fatalErrors.isNotEmpty()) {
                    val fault = validationResult.fatalErrors.first()
                    throw UserTextException(fault.userText(), "Validation failed for ${section.key}: ${fault.message}")
                }

                reportProgress(
                    onProgress, ++step, totalSteps,
                    userText(R.string.restore_progress_checked, userText(section.labelRes)),
                    userText(section.descriptionRes),
                    section
                )

                reportProgress(
                    onProgress, ++step, totalSteps,
                    userText(R.string.restore_progress_restoring, userText(section.labelRes)),
                    userText(section.descriptionRes),
                    section
                )

                val handler = handlers[section]
                    ?: throw IllegalStateException("No handler for module ${section.key}")
                handler.restore(payload)
                restoredModules.add(section)
            }
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Restore failed while processing backup module, rolling back")
            var rollbackSuccess = true
            val rollbackOrder = (restoredModules + listOfNotNull(currentSection)).distinct().asReversed()
            rollbackOrder.forEach { section ->
                try {
                    val snapshot = snapshots[section]
                    if (snapshot != null) {
                        handlers[section]?.rollback(snapshot)
                    }
                } catch (rollbackError: Exception) {
                    Timber.tag(TAG).e(rollbackError, "Rollback failed for ${section.key}")
                    rollbackSuccess = false
                }
            }

            applyRestoredEqualizer(rollbackOrder)

            val failedReason = e.userText(fallback = R.string.restore_error_section)
            val failedSection = currentSection

            if (rollbackSuccess) {
                return@withContext RestoreResult.TotalFailure(
                    if (failedSection == null) {
                        failedReason
                    } else {
                        userText(R.string.restore_error_undone, userText(failedSection.labelRes), failedReason)
                    }
                )
            }

            return@withContext RestoreResult.PartialFailure(
                succeeded = restoredModules.toSet(),
                failed = failedSection?.let { mapOf(it to failedReason) }.orEmpty(),
                rolledBack = false
            )
        }

        applyRestoredEqualizer(restoredModules)

        reportProgress(onProgress, ++step, totalSteps, userText(R.string.restore_progress_done), userText(R.string.data_restored_successfully))

        RestoreResult.Success
    }

    /** Playback reads the equalizer store once per process, so new contents have to be pushed to it. */
    private suspend fun applyRestoredEqualizer(sections: List<BackupSection>) {
        // Backups made before the equalizer had its own section keep it in the global settings.
        if (BackupSection.EQUALIZER !in sections && BackupSection.GLOBAL_SETTINGS !in sections) return
        try {
            equalizer.get().reload()
        } catch (e: IOException) {
            Timber.tag(TAG).w(e, "Restored equalizer settings apply after a restart")
        }
    }

    private fun reportProgress(
        onProgress: (BackupTransferProgressUpdate) -> Unit,
        step: Int,
        totalSteps: Int,
        title: UserText,
        detail: UserText,
        section: BackupSection? = null
    ) {
        onProgress(
            BackupTransferProgressUpdate(
                operation = BackupOperationType.IMPORT,
                step = step,
                totalSteps = totalSteps,
                title = title,
                detail = detail,
                section = section
            )
        )
    }
}
