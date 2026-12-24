package com.pixel.player.utils

import android.os.Process
import android.os.SystemClock
import com.pixel.player.data.media.METADATA_EDIT_DIRECTORY
import com.pixel.player.data.media.SongSharer
import timber.log.Timber
import java.io.File

/**
 * Working copies in the cache that only the code which wrote them deletes, so they stay behind when
 * the process dies: whole songs, and backups unpacked without their encryption.
 */
object StaleCacheFiles {
    /** Where tag edits and [com.pixel.player.data.backup.BackupManager] keep their working files. */
    private val DIRECTORIES = listOf(METADATA_EDIT_DIRECTORY, "backup_restore", "backup_export")

    /**
     * A cover export waits in the system's file picker, which can outlive the process, so it gets
     * a day.
     */
    private const val COVER_EXPORT_MAX_AGE_MILLIS = 24L * 60 * 60 * 1000

    /** The app an archive of songs was shared with may still be reading it. */
    private const val SHARED_ARCHIVE_MAX_AGE_MILLIS = 60L * 60 * 1000

    /** Deletes what an earlier process left in [cacheDir]. */
    fun delete(cacheDir: File) {
        val processAgeMillis = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        delete(cacheDir, processStartMillis = System.currentTimeMillis() - processAgeMillis)
    }

    /** Files changed since [processStartMillis] belong to work in progress and stay. */
    internal fun delete(cacheDir: File, processStartMillis: Long) {
        fun File.deleteIfOlderThan(time: Long) {
            if (lastModified() < time && !delete()) Timber.w("Could not delete the stale cache file $this")
        }

        for (directory in DIRECTORIES) {
            File(cacheDir, directory).walk().filter { it.isFile }.forEach { it.deleteIfOlderThan(processStartMillis) }
        }
        File(cacheDir, SongSharer.ARCHIVE_DIRECTORY).listFiles().orEmpty()
            .forEach { it.deleteIfOlderThan(processStartMillis - SHARED_ARCHIVE_MAX_AGE_MILLIS) }
        cacheDir.listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith(PENDING_COVER_EXPORT_PREFIX) }
            .forEach { it.deleteIfOlderThan(processStartMillis - COVER_EXPORT_MAX_AGE_MILLIS) }
    }

    const val PENDING_COVER_EXPORT_PREFIX = "pending-cover-export-"
}
