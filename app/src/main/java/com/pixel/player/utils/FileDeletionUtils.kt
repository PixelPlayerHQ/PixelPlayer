package com.pixel.player.utils
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object FileDeletionUtils {

    /**
     * Main method to delete a file - handles all Android versions automatically
     */
    suspend fun deleteFile(context: Context, filePath: String): Boolean {
        return try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                    deleteFileAndroid11Plus(context, filePath)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    deleteFileAndroid10(context, filePath)
                }
                else -> {
                    deleteFileLegacy(context, filePath)
                }
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Android 11+ (API 30+) deletion using MediaStore.
     * Without MANAGE_EXTERNAL_STORAGE, direct deletion of files not owned by the app
     * will throw SecurityException. Those are deleted through
     * [MediaStorePermissionHelper.createDeleteRequestIntentSender].
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun deleteFileAndroid11Plus(context: Context, filePath: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                if (!file.exists()) return@withContext true

                val uri = MediaStorePermissionHelper.getMediaStoreUri(context, filePath)
                if (uri != null) {
                    val rowsDeleted = context.contentResolver.delete(uri, null, null)
                    rowsDeleted > 0
                } else {
                    false
                }
            } catch (e: SecurityException) {
                false
            } catch (e: Exception) {
                false
            }
        }
    }

    /**
     * Android 10 (API 29) deletion - Scoped Storage
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun deleteFileAndroid10(context: Context, filePath: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                if (!file.exists()) return@withContext true

                val uri = MediaStorePermissionHelper.getMediaStoreUri(context, filePath)
                return@withContext if (uri != null) {
                    val rowsDeleted = context.contentResolver.delete(uri, null, null)
                    rowsDeleted > 0
                } else {
                    file.delete()
                }
            } catch (e: Exception) {
                false
            }
        }
    }

    /**
     * Legacy deletion for Android 9 and below
     */
    private suspend fun deleteFileLegacy(context: Context, filePath: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                if (!file.exists()) return@withContext true

                file.delete()
            } catch (e: Exception) {
                false
            }
        }
    }


    /**
     * Delete multiple files at once
     */
    suspend fun deleteFiles(context: Context, filePaths: List<String>): List<Boolean> {
        return withContext(Dispatchers.IO) {
            filePaths.map { filePath ->
                deleteFile(context, filePath)
            }
        }
    }

    /**
     * Check if a file can be deleted (exists and is not a directory)
     */
    suspend fun canDeleteFile(filePath: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                file.exists() && file.isFile
            } catch (e: Exception) {
                false
            }
        }
    }

    /**
     * Get file information before deletion
     */
    data class FileInfo(
        val exists: Boolean,
        val isFile: Boolean,
        val size: Long,
        val canRead: Boolean,
        val canWrite: Boolean
    )

    suspend fun getFileInfo(filePath: String): FileInfo {
        return withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                FileInfo(
                    exists = file.exists(),
                    isFile = file.isFile,
                    size = if (file.exists()) file.length() else 0,
                    canRead = file.canRead(),
                    canWrite = file.canWrite()
                )
            } catch (e: Exception) {
                FileInfo(false, false, 0, false, false)
            }
        }
    }
}
