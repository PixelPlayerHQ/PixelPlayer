package com.pixel.player.data.playlist

import androidx.compose.runtime.Immutable

/** A way out of an [M3uSyncConflict]. All but [READ_FILE] and [DELETE_PLAYLIST] keep the playlist. */
enum class M3uConflictChoice {
    /** The file becomes what the playlist in the app is, without the songs the library lacks. */
    WRITE_FILE,

    /** The playlist in the app becomes what the file says, without the entries that match no song. */
    READ_FILE,

    /** The songs the library lacks leave the playlist, which is then written to the file. */
    REMOVE_MISSING_SONGS,
    DELETE_PLAYLIST,

    /** The file is renamed, so that it no longer counts as a playlist. */
    REMOVE_FILE,
}

/** A playlist and its file that a sync left as they are, because only the user knows what to keep. */
@Immutable
data class M3uSyncConflict(
    /** The playlist's id, or the address of a file no playlist in the app belongs to. */
    val key: String,
    val name: String,
    val reason: M3uConflictReason,
    val choices: List<M3uConflictChoice> = emptyList(),
    val missingSongIds: Set<String> = emptySet(),
    val unmatchedEntries: List<String> = emptyList(),
) {
    /** Whether a choice made for [seen] also holds for this one: it must not leave out more songs. */
    fun isCoveredBy(seen: M3uSyncConflict): Boolean = key == seen.key && reason == seen.reason &&
        seen.missingSongIds.containsAll(missingSongIds) &&
        seen.unmatchedEntries.toHashSet().containsAll(unmatchedEntries)
}

internal data class M3uConflictDecision(val conflict: M3uSyncConflict, val choice: M3uConflictChoice)
