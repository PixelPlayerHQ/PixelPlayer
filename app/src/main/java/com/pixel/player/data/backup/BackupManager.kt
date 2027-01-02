package com.pixel.player.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.pixel.player.R
import com.pixel.player.data.backup.format.BackupArchiver
import com.pixel.player.data.backup.format.BackupEncryptedException
import com.pixel.player.data.backup.format.BackupReader
import com.pixel.player.data.backup.format.BackupWriter
import com.pixel.player.data.backup.format.BackupWrongPassphraseException
import com.pixel.player.data.backup.format.UnpackedBackup
import com.pixel.player.data.backup.history.BackupHistoryRepository
import com.pixel.player.data.backup.model.BackupHistoryEntry
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupOperationType
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupTransferProgressUpdate
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.RestoreIssue
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.backup.model.toException
import com.pixel.player.data.backup.model.userText
import com.pixel.player.data.backup.restore.RestoreExecutor
import com.pixel.player.data.backup.restore.RestorePlanner
import com.pixel.player.data.backup.restore.TransferredLibrary
import com.pixel.player.data.backup.restore.toRestoreIssues
import com.pixel.player.data.backup.validation.ValidationPipeline
import com.pixel.player.utils.UserText
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.userText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.zip.ZipException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val archiver: BackupArchiver,
    private val backupWriter: BackupWriter,
    private val backupReader: BackupReader,
    private val restorePlanner: RestorePlanner,
    private val restoreExecutor: RestoreExecutor,
    private val validationPipeline: ValidationPipeline,
    private val backupHistoryRepository: BackupHistoryRepository,
    private val transferredLibrary: TransferredLibrary
) {
    /** One backup operation at a time: they share the directories below, and restores the app data. */
    private val mutex = Mutex()

    /**
     * The backup last opened by [inspectBackup], by its URI string. It is kept unpacked (and
     * decrypted) in the app's private cache until [restore] used it or [discardInspectedBackup].
     */
    private var inspected: Pair<String, UnpackedBackup>? = null

    private val unpackDirectory: File
        get() = File(context.cacheDir, "backup_restore")

    private val exportDirectory: File
        get() = File(context.cacheDir, "backup_export")

    /**
     * Exports the selected sections to a .pxpl file at [uri], encrypted when there is a
     * [passphrase] (see BackupCrypto).
     *
     * The archive is built in the cache and checked the way a restore checks it before anything is
     * written to [uri], so a backup that couldn't be restored fails here and leaves a file that is
     * already there alone.
     */
    suspend fun export(
        uri: Uri,
        sections: Set<BackupSection>,
        passphrase: String? = null,
        onProgress: (BackupTransferProgressUpdate) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val isNewFile = isEmptyDocument(uri)
            runCatching {
                val totalSteps = sections.size + 3
                var step = 0
                reportProgress(onProgress, BackupOperationType.EXPORT, ++step, totalSteps,
                    userText(R.string.backup_progress_preparing_backup), userText(R.string.backup_progress_collecting_all))

                exportDirectory.deleteRecursively()
                if (!exportDirectory.mkdirs()) throw IOException("Could not create $exportDirectory")
                val archive = File(exportDirectory, "backup.pxpl")
                val manifest = archiver.pack(archive, sections, scratch = File(exportDirectory, "check")) { section ->
                    reportProgress(onProgress, BackupOperationType.EXPORT, ++step, totalSteps,
                        userText(R.string.backup_progress_collecting, userText(section.labelRes)),
                        userText(section.descriptionRes), section)
                }

                reportProgress(onProgress, BackupOperationType.EXPORT, ++step, totalSteps,
                    userText(R.string.backup_progress_writing), userText(R.string.backup_progress_wait))
                backupWriter.save(archive, uri, passphrase)
                rememberBackup(uri, manifest)

                reportProgress(onProgress, BackupOperationType.EXPORT, ++step, totalSteps,
                    userText(R.string.backup_progress_export_done), userText(R.string.data_exported_successfully))
            }.also { result ->
                exportDirectory.deleteRecursively()
                if (result.isFailure && isNewFile) deleteDocument(uri)
            }.explainFailure { error ->
                if (error is OutOfMemoryError) R.string.backup_error_too_large else R.string.backup_error_write
            }
        }
    }

    /** Deletes the file at [uri] when nothing was ever written to it, after a cancelled export. */
    suspend fun discardExportFile(uri: Uri) = withContext(Dispatchers.IO) {
        if (isEmptyDocument(uri)) deleteDocument(uri)
    }

    /** Whether [uri] is known to hold nothing. The size a provider reports can be 0 for "unknown". */
    private fun isEmptyDocument(uri: Uri): Boolean = try {
        context.contentResolver.openInputStream(uri)?.use { it.read() == -1 } ?: false
    } catch (e: Exception) {
        false
    }

    private fun deleteDocument(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        } catch (e: Exception) {
            Timber.d(e, "Provider couldn't delete the unused backup file")
        }
    }

    /**
     * Opens a backup file and returns a RestorePlan, without restoring anything.
     *
     * Encrypted backups need a [passphrase]; without one this fails with
     * [BackupEncryptedException], and with a wrong one with [BackupWrongPassphraseException].
     * The unpacked copy is kept so that [restore] needs neither the passphrase nor the file
     * again; call [discardInspectedBackup] if the user cancels instead.
     */
    suspend fun inspectBackup(uri: Uri, passphrase: String? = null): Result<RestorePlan> = withContext(Dispatchers.IO) {
        mutex.withLock {
            dropInspected()
            runCatching {
                val warnings = requireValid(validationPipeline.validateFile(uri)).toMutableList()
                val backup = backupReader.unpack(uri, passphrase, unpackDirectory)
                warnings += backup.warnings.map { RestoreIssue(it.userText()) }

                val plan = restorePlanner.buildRestorePlan(backup, uri.toString())
                warnings += plan.warnings
                warnings += requireValid(validationPipeline.validateManifest(plan.manifest))

                plan.availableModules.sortedBy { it.key }.forEach { section ->
                    warnings += requireValid(
                        validationPipeline.validateModulePayload(section, backup.payload(section.key), plan.manifest),
                        section
                    )
                    plan.manifest.waitingModules(section).keys.forEach { key ->
                        requireValid(
                            validationPipeline.validateWaiting(key, backup.payload(key), plan.manifest),
                            section
                        )
                    }
                }
                if (BackupManifest.SONG_METADATA_KEY in plan.manifest.modules) {
                    requireValid(
                        validationPipeline.validateSongMetadata(
                            backup.payload(BackupManifest.SONG_METADATA_KEY), plan.manifest
                        )
                    )
                }

                if (BackupManifest.YOUTUBE_SONGS_KEY in plan.manifest.modules) {
                    requireValid(
                        validationPipeline.validateYouTubeSongs(
                            backup.payload(BackupManifest.YOUTUBE_SONGS_KEY), plan.manifest
                        )
                    )
                }

                inspected = plan.backupUri to backup
                plan.copy(warnings = warnings.distinct())
            }.onFailure {
                dropInspected()
            }.explainFailure(::openFailureText)
        }
    }

    /** The warnings in [result]; throws its first fatal error. */
    private fun requireValid(result: BackupValidationResult, section: BackupSection? = null): List<RestoreIssue> {
        if (result !is BackupValidationResult.Invalid) return emptyList()
        result.fatalErrors.firstOrNull()?.let { throw it.toException(section) }
        return if (section == null) {
            result.warnings.map { RestoreIssue(it.userText()) }
        } else {
            result.warnings.toRestoreIssues(section)
        }
    }

    /** Restores the selected sections of [plan], which [inspectBackup] returned. */
    suspend fun restore(
        plan: RestorePlan,
        onProgress: (BackupTransferProgressUpdate) -> Unit
    ): RestoreResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            // It would otherwise replace what is restored here.
            transferredLibrary.takeOver()
            try {
                // The system may have cleared the cache while the plan was on screen.
                val backup = inspected
                    ?.takeIf { (uri, backup) -> uri == plan.backupUri && backup.directory.exists() }
                    ?.second
                    ?: backupReader.unpack(Uri.parse(plan.backupUri), passphrase = null, unpackDirectory)
                val result = restoreExecutor.execute(backup, plan, onProgress)
                when (result) {
                    is RestoreResult.Success -> {
                        transferredLibrary.keepRestored(plan.selectedModules)
                        rememberBackup(Uri.parse(plan.backupUri), plan.manifest)
                    }
                    is RestoreResult.PartialFailure -> transferredLibrary.keepRestored(result.succeeded)
                    is RestoreResult.TotalFailure -> Unit
                }
                result
            } catch (e: BackupEncryptedException) {
                RestoreResult.TotalFailure(userText(R.string.restore_error_password_needed))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Backup could not be opened for restoring")
                RestoreResult.TotalFailure(e.userText(fallback = openFailureText(e)))
            } finally {
                dropInspected()
            }
        }
    }

    /**
     * Adds a backup to the recent ones and keeps read access to its file, which the picker
     * otherwise grants only until the app is closed.
     */
    private suspend fun rememberBackup(uri: Uri, manifest: BackupManifest) {
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            Timber.d(e, "Provider grants no lasting access to the backup")
        }
        try {
            val document = DocumentFile.fromSingleUri(context, uri)
            backupHistoryRepository.addEntry(
                BackupHistoryEntry(
                    uri = uri.toString(),
                    displayName = document?.name ?: "backup.pxpl",
                    createdAt = manifest.createdAt,
                    schemaVersion = manifest.schemaVersion,
                    modules = manifest.modules.keys.filterTo(LinkedHashSet()) { BackupSection.fromKey(it) != null },
                    sizeBytes = document?.length() ?: 0,
                    appVersion = manifest.appVersion
                )
            ).forEach { releaseReadAccess(it.uri) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not add the backup to the recent ones")
        }
    }

    private fun releaseReadAccess(uri: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            Timber.d(e, "No lasting access to release")
        }
    }

    fun getBackupHistory(): Flow<List<BackupHistoryEntry>> {
        return backupHistoryRepository.historyFlow
    }

    suspend fun removeBackupHistoryEntry(uri: String) {
        backupHistoryRepository.removeEntry(uri)
        releaseReadAccess(uri)
    }

    /**
     * Deletes the unpacked copy of the backup at [uri], when the user closes its restore plan. An
     * operation that is running cleans up by itself.
     */
    fun discardInspectedBackup(uri: Uri) {
        if (!mutex.tryLock()) return
        try {
            if (inspected?.first == uri.toString()) dropInspected()
        } finally {
            mutex.unlock()
        }
    }

    private fun dropInspected() {
        inspected = null
        unpackDirectory.deleteRecursively()
    }

    private fun openFailureText(error: Throwable): Int = when {
        error is OutOfMemoryError -> R.string.backup_error_too_large
        error is IOException && error !is ZipException && error !is EOFException -> R.string.backup_error_unreadable
        else -> R.string.backup_error_damaged
    }

    /** Failures without a text of their own get the one [fallback] picks; the original is logged and kept as cause. */
    private inline fun <T> Result<T>.explainFailure(fallback: (Throwable) -> Int): Result<T> {
        val error = exceptionOrNull() ?: return this
        if (error is CancellationException) throw error
        if (error is BackupEncryptedException || error is BackupWrongPassphraseException) return this
        Timber.w(error, "Backup operation failed")
        if (error is UserTextException) return this
        return Result.failure(UserTextException(userText(fallback(error)), error.message, error))
    }

    private fun reportProgress(
        onProgress: (BackupTransferProgressUpdate) -> Unit,
        operation: BackupOperationType,
        step: Int,
        totalSteps: Int,
        title: UserText,
        detail: UserText,
        section: BackupSection? = null
    ) {
        onProgress(
            BackupTransferProgressUpdate(
                operation = operation,
                step = step,
                totalSteps = totalSteps,
                title = title,
                detail = detail,
                section = section
            )
        )
    }
}
