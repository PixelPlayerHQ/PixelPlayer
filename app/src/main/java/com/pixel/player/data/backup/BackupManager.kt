package com.pixel.player.data.backup

import android.content.Context
import android.net.Uri
import android.os.Build
import com.pixel.player.R
import com.pixel.player.data.backup.format.BackupCrypto
import com.pixel.player.data.backup.format.BackupEncryptedException
import com.pixel.player.data.backup.format.BackupFormatDetector
import com.pixel.player.data.backup.format.BackupReader
import com.pixel.player.data.backup.format.BackupWrongPassphraseException
import com.pixel.player.data.backup.format.BackupWriter
import com.pixel.player.data.backup.history.BackupHistoryRepository
import com.pixel.player.data.backup.model.BackupHistoryEntry
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupOperationType
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupTransferProgressUpdate
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.DeviceInfo
import com.pixel.player.data.backup.model.RestoreIssue
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.backup.model.ValidationError
import com.pixel.player.data.backup.model.userText
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.backup.restore.RestoreExecutor
import com.pixel.player.data.backup.restore.RestorePlanner
import com.pixel.player.data.backup.restore.toRestoreIssues
import com.pixel.player.data.backup.validation.BackupFileValidator
import com.pixel.player.data.backup.validation.ValidationPipeline
import com.pixel.player.utils.UserText
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.userText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.AEADBadTagException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backupWriter: BackupWriter,
    private val backupReader: BackupReader,
    private val restorePlanner: RestorePlanner,
    private val restoreExecutor: RestoreExecutor,
    private val validationPipeline: ValidationPipeline,
    private val backupHistoryRepository: BackupHistoryRepository,
    private val handlers: Map<BackupSection, @JvmSuppressWildcards BackupModuleHandler>
) {
    /**
     * Decrypted copies of encrypted backups, keyed by the original URI string.
     * Populated by [inspectBackup]; consumed and cleaned up by [restore] or
     * [discardDecryptedBackup]. App-private cache only.
     */
    private val decryptedBackups = mutableMapOf<String, File>()

    private val decryptedDir: File
        get() = File(context.cacheDir, "backup_dec").apply { mkdirs() }

    /**
     * Exports selected modules to a .pxpl file at the given URI. With a
     * [passphrase], the archive body is AES-256-GCM encrypted (see BackupCrypto).
     */
    suspend fun export(
        uri: Uri,
        sections: Set<BackupSection>,
        passphrase: String? = null,
        onProgress: (BackupTransferProgressUpdate) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val selectedSections = sections.toList()
            val totalSteps = selectedSections.size + 3
            var step = 0

            reportProgress(onProgress, BackupOperationType.EXPORT, ++step, totalSteps,
                userText(R.string.backup_progress_preparing_backup), userText(R.string.backup_progress_collecting_all))

            val modulePayloads = mutableMapOf<String, String>()
            selectedSections.forEach { section ->
                reportProgress(onProgress, BackupOperationType.EXPORT, ++step, totalSteps,
                    userText(R.string.backup_progress_collecting, userText(section.labelRes)),
                    userText(section.descriptionRes), section)
                val handler = handlers[section]
                    ?: throw IllegalStateException("No handler for module ${section.key}")
                modulePayloads[section.key] = handler.export()
            }

            val packageInfo = try {
                context.packageManager.getPackageInfo(context.packageName, 0)
            } catch (_: Exception) { null }

            val manifest = BackupManifest(
                schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
                appVersion = packageInfo?.versionName ?: "unknown",
                appVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    packageInfo?.longVersionCode?.toInt() ?: 0
                } else {
                    @Suppress("DEPRECATION")
                    packageInfo?.versionCode ?: 0
                },
                createdAt = System.currentTimeMillis(),
                deviceInfo = DeviceInfo(
                    manufacturer = Build.MANUFACTURER,
                    model = Build.MODEL,
                    androidVersion = Build.VERSION.SDK_INT
                )
            )

            reportProgress(onProgress, BackupOperationType.EXPORT, ++step, totalSteps,
                userText(R.string.backup_progress_writing), userText(R.string.backup_progress_wait))

            backupWriter.write(uri, manifest, modulePayloads, passphrase = passphrase).getOrThrow()

            reportProgress(onProgress, BackupOperationType.EXPORT, ++step, totalSteps,
                userText(R.string.backup_progress_export_done), userText(R.string.data_exported_successfully))
        }.explainFailure { R.string.backup_error_write }
    }

    /** True when the file at [uri] is an encrypted .pxpl archive. */
    suspend fun isBackupEncrypted(uri: Uri): Boolean =
        backupReader.detectFormat(uri).getOrNull() == BackupFormatDetector.Format.PXPL_V4_ENCRYPTED

    /**
     * Inspects a backup file and returns a RestorePlan (without actually restoring).
     *
     * Encrypted backups need a [passphrase]; without one this fails with
     * [BackupEncryptedException], and with a wrong one with
     * [BackupWrongPassphraseException]. The decrypted copy is kept in app
     * cache so the follow-up [restore] can run without re-entering the
     * passphrase; call [discardDecryptedBackup] if the user cancels instead.
     */
    suspend fun inspectBackup(uri: Uri, passphrase: String? = null): Result<RestorePlan> = withContext(Dispatchers.IO) {
        runCatching {
            val originalUri = uri
            @Suppress("NAME_SHADOWING")
            val uri = resolveReadableUri(uri, passphrase)
            val fileValidation = validationPipeline.validateFile(uri)
            val warnings = mutableListOf<RestoreIssue>()
            if (fileValidation is BackupValidationResult.Invalid && fileValidation.fatalErrors.isNotEmpty()) {
                throw fileValidation.fatalErrors.first().toException()
            }
            if (fileValidation is BackupValidationResult.Invalid) {
                warnings.addAll(fileValidation.warnings.map { RestoreIssue(it.userText()) })
            }

            val plan = restorePlanner.buildRestorePlan(uri).getOrThrow()

            val manifestValidation = validationPipeline.validateManifest(plan.manifest)
            warnings.addAll(plan.warnings)
            if (manifestValidation is BackupValidationResult.Invalid) {
                if (manifestValidation.fatalErrors.isNotEmpty()) {
                    throw manifestValidation.fatalErrors.first().toException()
                }
                warnings.addAll(manifestValidation.warnings.map { RestoreIssue(it.userText()) })
            }

            plan.availableModules.toList().sortedBy { it.key }.forEach { section ->
                val moduleInfo = plan.manifest.modules[section.key]
                if (moduleInfo != null && moduleInfo.sizeBytes > BackupReader.MAX_MODULE_PAYLOAD_BYTES) {
                    warnings.add(
                        RestoreIssue(
                            message = userText(
                                R.string.backup_warning_payload_too_large,
                                moduleInfo.sizeBytes / (1024 * 1024)
                            ),
                            section = section
                        )
                    )
                    return@forEach
                }

                val payload = backupReader.readModulePayload(uri, section.key).getOrThrow()

                val moduleValidation = validationPipeline.validateModulePayload(
                    section = section,
                    payload = payload,
                    manifest = plan.manifest
                )
                if (moduleValidation is BackupValidationResult.Invalid) {
                    if (moduleValidation.fatalErrors.isNotEmpty()) {
                        throw moduleValidation.fatalErrors.first().toException(section)
                    }
                    warnings.addAll(moduleValidation.warnings.toRestoreIssues(section))
                }
            }

            // Report the user's original URI, not the decrypted temp copy.
            plan.copy(backupUri = originalUri.toString(), warnings = warnings.distinct())
        }.explainFailure { error ->
            if (error is IOException) R.string.backup_error_unreadable else R.string.backup_error_damaged
        }
    }

    /**
     * Executes a restore according to the given plan. For encrypted backups
     * the decrypted copy produced by [inspectBackup] is used and cleaned up
     * afterwards regardless of outcome.
     */
    suspend fun restore(
        uri: Uri,
        plan: RestorePlan,
        onProgress: (BackupTransferProgressUpdate) -> Unit
    ): RestoreResult = withContext(Dispatchers.IO) {
        val readableUri = try {
            resolveReadableUri(uri, passphrase = null)
        } catch (e: BackupEncryptedException) {
            return@withContext RestoreResult.TotalFailure(
                userText(R.string.restore_error_password_needed)
            )
        }

        val fileValidation = validationPipeline.validateFile(readableUri)
        if (fileValidation is BackupValidationResult.Invalid && fileValidation.fatalErrors.isNotEmpty()) {
            discardDecryptedBackup(uri)
            return@withContext RestoreResult.TotalFailure(fileValidation.fatalErrors.first().userText())
        }

        val result = try {
            restoreExecutor.execute(readableUri, plan, onProgress)
        } finally {
            discardDecryptedBackup(uri)
        }

        if (result is RestoreResult.Success) {
            try {
                val docFile = androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)
                backupHistoryRepository.addEntry(
                    BackupHistoryEntry(
                        uri = uri.toString(),
                        displayName = docFile?.name ?: "backup.pxpl",
                        createdAt = plan.manifest.createdAt,
                        schemaVersion = plan.manifest.schemaVersion,
                        modules = plan.manifest.modules.keys,
                        sizeBytes = docFile?.length() ?: 0,
                        appVersion = plan.manifest.appVersion
                    )
                )
            } catch (_: Exception) {
            }
        }

        result
    }

    fun getBackupHistory(): Flow<List<BackupHistoryEntry>> {
        return backupHistoryRepository.historyFlow
    }

    suspend fun removeBackupHistoryEntry(uri: String) {
        backupHistoryRepository.removeEntry(uri)
    }

    /**
     * Drops (and deletes) the cached decrypted copy for [uri], e.g. when the
     * user dismisses the restore plan of an encrypted backup.
     */
    fun discardDecryptedBackup(uri: Uri) {
        val temp = synchronized(decryptedBackups) { decryptedBackups.remove(uri.toString()) }
        temp?.let { runCatching { it.delete() } }
    }

    /**
     * Returns a URI the read pipeline can parse directly: the input itself for
     * plain archives, or a decrypted temp copy for encrypted ones. The full
     * ciphertext is copied (and thus GCM-authenticated) before anything parses
     * it, so a wrong passphrase always fails here and never mid-restore.
     */
    private suspend fun resolveReadableUri(uri: Uri, passphrase: String?): Uri {
        if (!isBackupEncrypted(uri)) return uri

        val key = uri.toString()
        synchronized(decryptedBackups) { decryptedBackups[key] }
            ?.takeIf { it.exists() }
            ?.let { return Uri.fromFile(it) }
        if (passphrase == null) throw BackupEncryptedException()

        val temp = File(decryptedDir, "decrypted_${System.currentTimeMillis()}.pxpl")
        try {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                skipFully(raw, BackupFormatDetector.PXPL_MAGIC_SIZE)
                BackupCrypto.decryptingStream(raw, passphrase).use { decrypted ->
                    temp.outputStream().buffered().use { out ->
                        out.write(BackupFormatDetector.PXPL_MAGIC)
                        copyLimited(decrypted, out, BackupFileValidator.MAX_BACKUP_SIZE_BYTES)
                    }
                }
            } ?: throw UserTextException(userText(R.string.backup_error_unreadable), "Unable to open backup file")
        } catch (e: Exception) {
            runCatching { temp.delete() }
            if (e is AEADBadTagException || (e is IOException && e.cause is AEADBadTagException)) {
                throw BackupWrongPassphraseException()
            }
            throw e
        }

        synchronized(decryptedBackups) {
            // Keep at most one decrypted backup around at a time.
            decryptedBackups.values.forEach { stale -> runCatching { stale.delete() } }
            decryptedBackups.clear()
            decryptedBackups[key] = temp
        }
        return Uri.fromFile(temp)
    }

    private fun ValidationError.toException(section: BackupSection? = null): UserTextException {
        val text = userText()
        return UserTextException(
            text = if (section == null) text else userText(R.string.backup_section_problem, userText(section.labelRes), text),
            detail = "$code: $message"
        )
    }

    /** Failures without a text of their own get the one [fallback] picks; the original is logged and kept as cause. */
    private inline fun <T> Result<T>.explainFailure(fallback: (Throwable) -> Int): Result<T> {
        val error = exceptionOrNull() ?: return this
        if (error is BackupEncryptedException || error is BackupWrongPassphraseException) return this
        Timber.w(error, "Backup operation failed")
        if (error is UserTextException || error is CancellationException) return this
        return Result.failure(UserTextException(userText(fallback(error)), error.message, error))
    }

    private fun copyLimited(input: InputStream, output: OutputStream, maxBytes: Long) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw UserTextException(
                    userText(R.string.backup_error_too_large),
                    "Decrypted backup exceeds the ${maxBytes / (1024 * 1024)}MB safety limit."
                )
            }
            output.write(buffer, 0, read)
        }
    }

    private fun skipFully(input: InputStream, byteCount: Int) {
        var remaining = byteCount
        while (remaining > 0) {
            val skipped = input.skip(remaining.toLong())
            if (skipped > 0) {
                remaining -= skipped.toInt()
                continue
            }
            if (input.read() == -1) {
                throw IllegalArgumentException("Backup file is truncated.")
            }
            remaining--
        }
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
