package com.pixel.player.data.backup.validation

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.pixel.player.data.backup.format.BackupFormatDetector
import com.pixel.player.data.backup.format.BackupReader
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.Severity
import com.pixel.player.data.backup.model.ValidationError
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Checks the file itself, before it is unpacked. [BackupReader] checks the content as it unpacks. */
@Singleton
class BackupFileValidator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val formatDetector: BackupFormatDetector
) {
    fun validate(uri: Uri): BackupValidationResult {
        val header = try {
            context.contentResolver.openInputStream(uri)?.use { formatDetector.readHeader(it) }
        } catch (e: SecurityException) {
            return fatal("FILE_PERMISSION", "No permission to read the backup file: ${e.message}")
        } catch (e: Exception) {
            return fatal("FILE_ACCESS", "Cannot open backup file: ${e.message}")
        }
        if (header == null || header.isEmpty()) {
            return fatal("FILE_EMPTY", "Backup file is empty or inaccessible.")
        }
        if (formatDetector.detect(header) == BackupFormatDetector.Format.UNKNOWN) {
            return fatal("FORMAT_UNKNOWN", "File is not a recognized PixelPlayer backup format.")
        }

        val document = DocumentFile.fromSingleUri(context, uri)
        val fileSize = document?.length() ?: 0L
        if (fileSize > BackupReader.MAX_BACKUP_SIZE_BYTES) {
            return fatal("FILE_TOO_LARGE", "Backup file has $fileSize bytes.")
        }
        val fileName = document?.name
        if (fileName != null && !fileName.endsWith(".pxpl", ignoreCase = true) &&
            !fileName.endsWith(".gz", ignoreCase = true)
        ) {
            return BackupValidationResult.Invalid(
                listOf(
                    ValidationError(
                        "FILE_EXTENSION",
                        "File extension is not .pxpl. The file may not be a valid backup.",
                        severity = Severity.WARNING
                    )
                )
            )
        }
        return BackupValidationResult.Valid
    }

    private fun fatal(code: String, message: String) =
        BackupValidationResult.Invalid(listOf(ValidationError(code, message)))
}
