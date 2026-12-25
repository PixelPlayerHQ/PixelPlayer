package com.pixel.player.data.backup.module

import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import java.io.Reader
import java.io.Writer

/**
 * Backs up and restores one section.
 *
 * Payloads are JSON and can be tens of megabytes (lyrics, images), so they are streamed: large
 * sections read and write them entry by entry instead of holding one string or JSON tree. The
 * caller owns the streams and closes them.
 */
interface BackupModuleHandler {
    val section: BackupSection

    /** Writes the current app data of this section as JSON. */
    suspend fun export(out: Writer)

    /**
     * The song ids [export] names without describing the songs themselves. The archive holds the
     * metadata of all of them once, and [restore] gets it back.
     */
    suspend fun songIds(): Set<String> = emptySet()

    /** Writes the current state as JSON for [rollback]. */
    suspend fun snapshot(out: Writer)

    /**
     * Clears the existing data and restores [payload]. [songMetadata] describes the songs named by
     * their backup ids; it is empty for backups made before it existed.
     */
    suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata> = emptyMap())

    /** Puts back exactly what [snapshot] wrote. */
    suspend fun rollback(snapshot: Reader)

    /**
     * Adds those of the [waiting] records whose songs or artists the library has by now. A
     * [restore] had to keep them in the [PendingRestoreStore], because they weren't here yet. Only
     * adds: what the user changed since the restore stays. Never runs during a backup, a restore or
     * a library sync.
     */
    suspend fun applyPending(waiting: PendingRestoreStore.Records) {}
}
