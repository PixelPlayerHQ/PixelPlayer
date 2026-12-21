package com.lostf1sh.pixelplayeross.data.stream


/**
 * Shared data class for bulk sync operations across cloud music repositories.
 */
data class BulkSyncResult(
    val playlistCount: Int,
    val syncedSongCount: Int,
    val failedPlaylistCount: Int
)

/**
 * Shared utility functions for cloud music repositories.
 */
object CloudMusicUtils {

    /**
     * Servers report a track without a disc tag as disc 0. Album screens treat a missing disc as
     * disc 1, so 0 is stored as null to keep those tracks in the first disc group.
     */
    fun normalizeDiscNumber(rawDiscNumber: Int): Int? = rawDiscNumber.takeIf { it > 0 }
}
