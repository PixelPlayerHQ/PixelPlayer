package com.pixel.player.data.backup.restore

import android.content.Context
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.module.BackupModuleHandler
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Snapshots of the sections a restore overwrites, and which of them it has got to. They are on
 * disk so that a restore whose process died, or whose rollback failed, can still be undone at the
 * next app start, and so that large sections don't have to fit in memory.
 */
@Singleton
class RestoreJournal @Inject constructor(
    @ApplicationContext private val context: Context,
    private val handlers: Map<BackupSection, @JvmSuppressWildcards BackupModuleHandler>,
    private val pendingStore: PendingRestoreStore
) {
    private val directory: File
        get() = directoryIn(context)

    /**
     * The sections that a restore has touched and that were neither finished nor put back: by the
     * current restore, one the process died in, or one whose rollback failed.
     */
    val startedSections: List<BackupSection>
        get() = BackupSection.entries.filter { startedFile(it).exists() }

    /**
     * Takes the snapshots. Nothing may be overwritten before this returns. A section that is still
     * started keeps the snapshot it has, because what it holds now is a failed restore.
     */
    suspend fun begin(sections: Collection<BackupSection>) {
        discardUnstarted()
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create $directory")
        val started = startedSections
        sections.filterNot { it in started }.forEach { section ->
            val handler = handlers[section] ?: return@forEach
            FileOutputStream(snapshotFile(section)).use { out ->
                val writer = out.bufferedWriter()
                handler.snapshot(writer)
                writer.flush()
                out.fd.sync()
            }
            pendingStore.copyTo(section, pendingDirectory(section))
        }
    }

    /** Must be called before anything of [section] is overwritten. */
    fun markStarted(section: BackupSection) {
        FileOutputStream(startedFile(section)).use { it.fd.sync() }
    }

    /**
     * The songs of YouTube Music that the restore of the [startedSections] has put in the library,
     * or was about to. No section's snapshot has them.
     */
    val addedSongIds: List<String>
        get() = addedSongsFile().takeIf { it.exists() }?.readLines().orEmpty()

    /** Must be called before the songs are added. */
    fun markAdded(songIds: List<String>) {
        if (songIds.isEmpty()) return
        FileOutputStream(addedSongsFile()).use { out ->
            out.write(songIds.joinToString("\n").toByteArray())
            out.fd.sync()
        }
    }

    /** The [addedSongIds] are out of the library again. */
    fun forgetAdded() {
        addedSongsFile().delete()
    }

    /**
     * Puts every started section back. Returns whether all of them succeeded. One that failed stays
     * started with its snapshot, which is the only copy of its data, for the next attempt.
     */
    suspend fun rollBack(): Boolean {
        startedSections.forEach { section ->
            try {
                snapshotFile(section).bufferedReader().use { handlers.getValue(section).rollback(it) }
                pendingStore.copyFrom(section, pendingDirectory(section))
                forget(section)
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Rollback failed for ${section.key}")
            }
        }
        discardUnstarted()
        return startedSections.isEmpty()
    }

    /** All [sections] are restored; they won't be rolled back anymore. */
    fun finish(sections: Collection<BackupSection>) {
        if (sections.containsAll(startedSections)) {
            // One step, so that a process killed in here doesn't leave some of them to roll back.
            val finished = File(context.noBackupFilesDir, FINISHED_DIRECTORY_NAME)
            finished.deleteRecursively()
            if (directory.renameTo(finished)) {
                finished.deleteRecursively()
                return
            }
        }
        forgetAdded()
        sections.forEach(::forget)
        discardUnstarted()
    }

    /** Deletes the snapshots of sections that weren't touched. */
    fun discardUnstarted() {
        val started = startedSections
        if (started.isEmpty()) {
            directory.deleteRecursively()
        } else {
            BackupSection.entries.filterNot { it in started }.forEach(::forget)
        }
    }

    private fun forget(section: BackupSection) {
        // First: a started section must have its snapshot.
        startedFile(section).delete()
        snapshotFile(section).delete()
        pendingDirectory(section).deleteRecursively()
    }

    private fun startedFile(section: BackupSection) = File(directory, "${section.key}$STARTED_SUFFIX")

    private fun snapshotFile(section: BackupSection) = File(directory, "${section.key}.json")

    private fun pendingDirectory(section: BackupSection) = File(directory, "${section.key}.pending")

    private fun addedSongsFile() = File(directory, "youtube_songs.added")

    companion object {
        private const val TAG = "RestoreJournal"
        private const val DIRECTORY_NAME = "restore_journal"
        private const val FINISHED_DIRECTORY_NAME = "restore_journal_finished"
        private const val STARTED_SUFFIX = ".started"

        /** Whether a restore still has to be undone, without building the backup classes. Reads the disk. */
        fun isInterrupted(context: Context): Boolean =
            directoryIn(context).list().orEmpty().any { it.endsWith(STARTED_SUFFIX) }

        // Not backed up by Android: the snapshots only describe this install.
        private fun directoryIn(context: Context) = File(context.noBackupFilesDir, DIRECTORY_NAME)
    }
}
