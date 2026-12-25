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
 * music was copied to this phone, names songs and artists that aren't here yet. They are JSON
 * files in the section's own format. [PendingRestores] has them applied later.
 *
 * A backup takes along what still waits when it is made. Those records name their songs by the ids
 * of the backup they came from, which mean something else in the new one, so [adopt] keeps them in
 * a file of their own.
 */
@Singleton
class PendingRestoreStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val directory: File
        get() = directoryIn(context)

    /**
     * Records of one section that name songs by the ids of the same backup. [generation] counts the
     * backups they have been taken along in: 0 for those of the backup restored last.
     */
    inner class Records internal constructor(section: BackupSection, val generation: Int) {
        private val file = file(section, generation)

        suspend fun <T> read(read: suspend (Reader) -> T): T = file.bufferedReader().use { read(it) }

        /**
         * Replaces the records with those [write] puts out, or drops them when it returns false.
         * The old file stays whole, and readable from within [write], until the new one is
         * complete. What is left doesn't get to wait any longer than before.
         */
        suspend fun update(write: suspend (Writer) -> Boolean) =
            writeFile(file, since = file.lastModified(), write)

        fun clear() {
            file.delete()
        }
    }

    /** What waits for [section], the records restored last first. */
    fun waitingFor(section: BackupSection): List<Records> =
        directory.list().orEmpty()
            .mapNotNull { generationOf(section, it) }
            .sorted()
            .map { Records(section, it) }

    /** Replaces everything waiting for [section] with what [write] puts out, if it returns true. */
    suspend fun replace(section: BackupSection, write: suspend (Writer) -> Boolean) {
        writeFile(file(section, generation = 0), since = null, write)
        waitingFor(section).filter { it.generation > 0 }.forEach { it.clear() }
    }

    /**
     * Adds the [records] that a backup took along for [section], which had this [generation] where
     * it was made. For after the section itself is restored, because that [replace]s them.
     */
    suspend fun adopt(section: BackupSection, generation: Int, records: File) =
        writeFile(file(section, generation + 1), since = null) { out ->
            records.bufferedReader().use { it.copyTo(out) }
            true
        }

    private suspend fun writeFile(file: File, since: Long?, write: suspend (Writer) -> Boolean) {
        directory.mkdirs()
        val temp = File(directory, "${file.nameWithoutExtension}$TEMP_SUFFIX")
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
        waitingFor(section).forEach { it.clear() }
    }

    /** Copies what waits for [section] to the directory [target], which is left absent when nothing does. */
    fun copyTo(section: BackupSection, target: File) {
        target.deleteRecursively()
        waitingFor(section).forEach { records ->
            val file = file(section, records.generation)
            copy(file, File(target, file.name))
        }
    }

    /** Undoes every change since [copyTo] filled [source]. */
    fun copyFrom(section: BackupSection, source: File) {
        clear(section)
        source.listFiles().orEmpty().forEach { copy(it, File(directory, it.name)) }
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

    private fun file(section: BackupSection, generation: Int) =
        File(directory, if (generation == 0) "${section.key}$SUFFIX" else "${section.key}.$generation$SUFFIX")

    /** The generation in a name [file] gives the records of [section], or null for any other file. */
    private fun generationOf(section: BackupSection, fileName: String): Int? {
        if (!fileName.startsWith(section.key) || !fileName.endsWith(SUFFIX)) return null
        val generation = fileName.substring(section.key.length, fileName.length - SUFFIX.length)
        return if (generation.isEmpty()) 0 else generation.removePrefix(".").toIntOrNull()
    }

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
