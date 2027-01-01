package com.pixel.player.data.backup.restore

import com.pixel.player.R
import com.pixel.player.data.backup.format.UnpackedBackup
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupOperationType
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupTransferProgressUpdate
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.backup.model.userText
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.backup.validation.ValidationPipeline
import com.pixel.player.data.equalizer.GraphicEqController
import com.pixel.player.data.youtube.library.NamedSongIds
import com.pixel.player.data.youtube.library.YouTubeSongsBackup
import com.pixel.player.utils.UserText
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.userText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RestoreExecutor @Inject constructor(
    private val validationPipeline: ValidationPipeline,
    private val handlers: Map<BackupSection, @JvmSuppressWildcards BackupModuleHandler>,
    private val journal: RestoreJournal,
    private val pendingStore: PendingRestoreStore,
    private val pendingRestores: PendingRestores,
    private val youTubeSongs: YouTubeSongsBackup,
    private val equalizer: dagger.Lazy<GraphicEqController>
) {
    companion object {
        private const val TAG = "RestoreExecutor"
    }

    /**
     * Restores the selected sections of [plan], or none of them. Closing the screen doesn't cancel
     * this halfway, and [undoInterrupted] covers the process being killed.
     */
    suspend fun execute(
        backup: UnpackedBackup,
        plan: RestorePlan,
        onProgress: (BackupTransferProgressUpdate) -> Unit
    ): RestoreResult = withContext(Dispatchers.IO + NonCancellable) {
        val result = pendingRestores.pausedDuring {
            undoStartedSections()
            if (journal.addedSongIds.isEmpty()) {
                restoreSections(backup, plan, onProgress)
            } else {
                // Still to be taken out. The songs of another restore would be noted in their place.
                RestoreResult.TotalFailure(userText(R.string.restore_error_snapshot))
            }
        }
        pendingRestores.start()
        result
    }

    /** Puts everything back that a restore had overwritten when its process died or its rollback failed. */
    suspend fun undoInterrupted() = withContext(Dispatchers.IO + NonCancellable) {
        pendingRestores.pausedDuring { undoStartedSections() }
        Unit
    }

    /** Returns whether everything is back as it was. */
    private suspend fun undoStartedSections(): Boolean {
        val sections = journal.startedSections
        if (sections.isEmpty()) return true
        Timber.tag(TAG).w("Undoing an unfinished restore of ${sections.joinToString { it.key }}")
        // First: the likes and lyrics that go with these songs are put back with their sections.
        // Without this, the sections stay as they are, so that the next attempt has the same order.
        if (!removeAddedSongs()) return false
        val undone = journal.rollBack()
        applyRestoredEqualizer(sections)
        return undone
    }

    private suspend fun removeAddedSongs(): Boolean {
        val addedIds = journal.addedSongIds
        if (addedIds.isEmpty()) return true
        return try {
            youTubeSongs.undoRestore(addedIds)
            journal.forgetAdded()
            true
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Could not take the songs of YouTube Music out again")
            false
        }
    }

    private suspend fun restoreSections(
        backup: UnpackedBackup,
        plan: RestorePlan,
        onProgress: (BackupTransferProgressUpdate) -> Unit
    ): RestoreResult {
        val selectedModules = plan.selectedModules.toList().sortedBy { it.key }
        val totalSteps = selectedModules.size * 2 + 3
        var step = 0

        reportProgress(onProgress, ++step, totalSteps, userText(R.string.restore_progress_snapshot), userText(R.string.restore_progress_snapshot_desc))

        try {
            journal.begin(selectedModules)
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Snapshot phase failed")
            journal.discardUnstarted()
            return RestoreResult.TotalFailure(userText(R.string.restore_error_snapshot))
        }

        reportProgress(onProgress, ++step, totalSteps, userText(R.string.backup_progress_preparing_restore), userText(R.string.restore_progress_one_at_a_time))

        val restoredModules = mutableListOf<BackupSection>()
        var currentSection: BackupSection? = null
        try {
            val songMetadata = backup.readSongMetadata()
            selectedModules.forEach { section ->
                currentSection = section
                val payload = backup.payload(section.key)
                val waiting = backup.manifest.waitingModules(section)
                requireValid(section, validationPipeline.validateModulePayload(section, payload, backup.manifest))
                waiting.keys.forEach { key ->
                    requireValid(section, validationPipeline.validateWaiting(key, backup.payload(key), backup.manifest))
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
                journal.markStarted(section)
                payload.bufferedReader().use { handler.restore(it, songMetadata) }
                waiting.forEach { (key, generation) -> pendingStore.adopt(section, generation, backup.payload(key)) }
                restoredModules.add(section)
            }
            currentSection = null
            restoreYouTubeSongs(backup, restoredModules.toSet())
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Restore failed while processing backup module, rolling back")
            val undone = undoStartedSections()
            journal.discardUnstarted()

            val failedReason = e.userText(fallback = R.string.restore_error_section)
            val failedSection = currentSection
            if (undone) {
                return RestoreResult.TotalFailure(
                    if (failedSection == null) {
                        failedReason
                    } else {
                        userText(R.string.restore_error_undone, userText(failedSection.labelRes), failedReason)
                    }
                )
            }
            return RestoreResult.PartialFailure(
                succeeded = restoredModules.toSet(),
                failed = failedSection?.let { mapOf(it to failedReason) }.orEmpty(),
                rolledBack = false
            )
        }

        journal.finish(selectedModules)
        forgetReplacedYouTubeHistory(restoredModules.toSet())
        applyRestoredEqualizer(restoredModules)

        reportProgress(onProgress, ++step, totalSteps, userText(R.string.restore_progress_done), userText(R.string.data_restored_successfully))

        return RestoreResult.Success
    }

    private fun requireValid(section: BackupSection, result: BackupValidationResult) {
        val fault = (result as? BackupValidationResult.Invalid)?.fatalErrors?.firstOrNull() ?: return
        throw UserTextException(fault.userText(), "Validation failed for ${section.key}: ${fault.message}")
    }

    /** Brings back the songs that go with the restored [sections]. */
    private suspend fun restoreYouTubeSongs(backup: UnpackedBackup, sections: Set<BackupSection>) {
        if (BackupManifest.YOUTUBE_SONGS_KEY !in backup.manifest.modules) return
        val named = NamedSongIds()
        sections.forEach { section -> backup.payload(section.key).reader().use(named::readFrom) }
        backup.payload(BackupManifest.YOUTUBE_SONGS_KEY).bufferedReader().use { payload ->
            youTubeSongs.restore(payload, named.ids, sections, beforeSaving = journal::markAdded)
        }
    }

    /** Only once nothing is rolled back any more, as the old history would need its songs again. */
    private suspend fun forgetReplacedYouTubeHistory(sections: Set<BackupSection>) {
        try {
            youTubeSongs.forgetReplacedHistory(sections)
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Could not delete the played songs of the replaced history")
        }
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
