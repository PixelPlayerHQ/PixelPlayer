package com.pixel.player.data.backup.restore

import android.content.Context
import com.pixel.player.data.backup.model.BackupSection
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.Reader
import java.io.Writer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Restored records that wait for the library: a restore made before the first scan, or before the
 * music was copied to this phone, names songs and artists that aren't here yet. One JSON file per
 * section, in the section's own format. [PendingRestores] has them applied later.
 */
@Singleton
class PendingRestoreStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val directory: File
        get() = directoryIn(context)

    fun isPending(section: BackupSection): Boolean = file(section).exists()

    /** What [read] makes of the records waiting for [section], or null when there are none. */
    suspend fun <T> read(section: BackupSection, read: suspend (Reader) -> T): T? {
        val file = file(section)
        if (!file.exists()) return null
        return file.bufferedReader().use { read(it) }
    }

    /**
     * Replaces the records waiting for [section] with those [write] puts out, or drops them when it
     * returns false. The old file stays whole, and readable from within [write], until the new one
     * is complete.
     */
    suspend fun replace(section: BackupSection, write: suspend (Writer) -> Boolean) =
        writeFile(section, since = null, write)

    /** Like [replace], for what is left of the same restore: it doesn't get to wait any longer. */
    suspend fun update(section: BackupSection, write: suspend (Writer) -> Boolean) =
        writeFile(section, since = file(section).lastModified(), write)

    private suspend fun writeFile(section: BackupSection, since: Long?, write: suspend (Writer) -> Boolean) {
        val file = file(section)
        directory.mkdirs()
        val temp = File(directory, "${section.key}$TEMP_SUFFIX")
        try {
            val keep = FileOutputStream(temp).use { out ->
                val writer = out.bufferedWriter()
                write(writer).also {
                    writer.flush()
                    out.fd.sync()
                }
            }
            if (keep) {
                if (since != null) temp.setLastModified(since)
                Files.move(
                    temp.toPath(), file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
                )
            } else {
                file.delete()
            }
        } finally {
            temp.delete()
        }
    }

    fun clear(section: BackupSection) {
        file(section).delete()
    }

    /** Copies what waits for [section] to [target], which is left absent when nothing does. */
    fun copyTo(section: BackupSection, target: File) {
        val file = file(section)
        if (file.exists()) copy(file, target) else target.delete()
    }

    /** Undoes every change since [copyTo] wrote [source]. */
    fun copyFrom(section: BackupSection, source: File) {
        if (source.exists()) copy(source, file(section)) else clear(section)
    }

    /** Drops what has waited for so long that it isn't coming anymore. */
    fun dropExpired(nowMillis: Long = System.currentTimeMillis()) {
        directory.listFiles().orEmpty()
            .filter { nowMillis - it.lastModified() > MAX_AGE_MS }
            .forEach { file ->
                Timber.tag(TAG).i("Dropping ${file.name}: the library never got the rest of it")
                file.delete()
            }
    }

    private fun copy(source: File, target: File) {
        target.parentFile?.mkdirs()
        source.copyTo(target, overwrite = true)
        target.setLastModified(source.lastModified())
    }

    private fun file(section: BackupSection) = File(directory, "${section.key}$SUFFIX")

    companion object {
        private const val TAG = "PendingRestoreStore"
        private const val DIRECTORY_NAME = "pending_restore"
        private const val SUFFIX = ".json"
        private const val TEMP_SUFFIX = ".tmp"
        private val MAX_AGE_MS = TimeUnit.DAYS.toMillis(90)

        /** Whether anything waits, without building the backup classes. Reads the disk. */
        fun hasPending(context: Context): Boolean =
            directoryIn(context).list().orEmpty().any { it.endsWith(SUFFIX) }

        private fun directoryIn(context: Context) = File(context.filesDir, DIRECTORY_NAME)
    }
}
