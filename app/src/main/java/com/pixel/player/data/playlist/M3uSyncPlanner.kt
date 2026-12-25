package com.pixel.player.data.playlist

import kotlinx.serialization.Serializable

/** Both sides of a playlist as they were when they last said the same. */
@Serializable
data class M3uSyncCheckpoint(
    val appHash: String,
    val fileHash: String,
    /** See [M3uAppSide.playlistHash]. */
    val playlistHash: String,
)

internal data class M3uAppSide(
    /** Of the file the playlist would be written to now, which leaves [missingSongIds] out. */
    val contentHash: String,
    /** Of the playlist's name and song ids, which are the same whether the library has the songs or not. */
    val playlistHash: String,
    /** Songs the library doesn't have: deleted, or on a memory card or server that is away. */
    val missingSongIds: Set<String> = emptySet(),
)

internal data class M3uFileSide(
    val hash: String,
    /** Whether every entry was matched to exactly one song. */
    val isFullyMatched: Boolean = true,
    /** Whether name and songs are those of the playlist, however the file writes them. */
    val saysTheSame: Boolean = false,
)

/** Why a sync leaves a playlist and its file alone until the user decides. */
enum class M3uConflictReason {
    BOTH_CHANGED,

    /** The playlist changed, but some of its songs aren't in the library to write to the file. */
    MISSING_SONGS,

    /** The file changed, but some of its entries match no song, or several. */
    UNMATCHED_ENTRIES,

    /** The folder no longer has the file. */
    FILE_DELETED,

    /** The user deleted the playlist, but the file isn't the one the app last saw. */
    PLAYLIST_DELETED,

    /** Several files name the same playlist. */
    DUPLICATE_FILES,

    /** The file names a playlist that isn't synced, such as one of a server. */
    ID_IN_USE,
    UNREADABLE_FILE,
}

internal sealed interface M3uSyncStep {
    data object Keep : M3uSyncStep
    data object Export : M3uSyncStep
    data object Import : M3uSyncStep

    /** The playlist was deleted in the app, so its file goes too. */
    data object RemoveFile : M3uSyncStep

    /** Neither side is left. */
    data object Forget : M3uSyncStep
    data class Conflict(val reason: M3uConflictReason) : M3uSyncStep
}

internal object M3uSyncPlanner {
    /**
     * What to do with a playlist and its file, either of which can be missing. Whatever would
     * overwrite something this app never saw is a [M3uSyncStep.Conflict].
     *
     * @param checkpoint Null when the two were never in sync.
     * @param leftOutSongIds Missing songs the user agreed to leave out of the file.
     * @param isDeletedInApp Whether the user deleted the playlist, rather than it being gone.
     */
    fun decide(
        app: M3uAppSide?,
        file: M3uFileSide?,
        checkpoint: M3uSyncCheckpoint?,
        leftOutSongIds: Set<String> = emptySet(),
        isDeletedInApp: Boolean = false,
    ): M3uSyncStep {
        if (app == null) {
            return when {
                file == null -> M3uSyncStep.Forget
                isDeletedInApp && file.hash == checkpoint?.fileHash -> M3uSyncStep.RemoveFile
                isDeletedInApp -> M3uSyncStep.Conflict(M3uConflictReason.PLAYLIST_DELETED)
                file.isFullyMatched -> M3uSyncStep.Import
                else -> M3uSyncStep.Conflict(M3uConflictReason.UNMATCHED_ENTRIES)
            }
        }
        val lacksSongs = !leftOutSongIds.containsAll(app.missingSongIds)
        if (file == null) {
            return when {
                checkpoint != null -> M3uSyncStep.Conflict(M3uConflictReason.FILE_DELETED)
                lacksSongs -> M3uSyncStep.Conflict(M3uConflictReason.MISSING_SONGS)
                else -> M3uSyncStep.Export
            }
        }
        // Independently edited sides can converge on the exact same representation.
        if (!lacksSongs && app.contentHash == file.hash) return M3uSyncStep.Keep
        if (checkpoint == null) return M3uSyncStep.Conflict(M3uConflictReason.BOTH_CHANGED)

        // Songs that are away change what would be written, but not the playlist itself.
        val appChanged = if (lacksSongs) {
            app.playlistHash != checkpoint.playlistHash
        } else {
            app.contentHash != checkpoint.appHash
        }
        val fileChanged = file.hash != checkpoint.fileHash
        return when {
            appChanged && fileChanged ->
                if (file.saysTheSame) M3uSyncStep.Keep else M3uSyncStep.Conflict(M3uConflictReason.BOTH_CHANGED)
            appChanged ->
                if (lacksSongs) M3uSyncStep.Conflict(M3uConflictReason.MISSING_SONGS) else M3uSyncStep.Export
            fileChanged ->
                if (file.isFullyMatched) M3uSyncStep.Import else M3uSyncStep.Conflict(M3uConflictReason.UNMATCHED_ENTRIES)
            else -> M3uSyncStep.Keep
        }
    }
}
