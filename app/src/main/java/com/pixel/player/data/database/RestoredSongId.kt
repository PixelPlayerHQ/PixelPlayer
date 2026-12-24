package com.pixel.player.data.database

private const val RESTORED_SONG_ID_PREFIX = "restored:"

/**
 * The song id that restored records are kept under while the library has no song for them: the id
 * their song had in the backup, marked so that it names no song here. Bookmarks move to their song
 * from the bookmarks screen, and plays once a scan has brought it.
 */
fun restoredSongId(backupSongId: String): String = RESTORED_SONG_ID_PREFIX + backupSongId

fun isRestoredSongId(songId: String): Boolean = songId.startsWith(RESTORED_SONG_ID_PREFIX)

/** The backup's song id that [songId] keeps, or null when it isn't a [restoredSongId]. */
fun backupSongIdOf(songId: String): String? =
    if (isRestoredSongId(songId)) songId.removePrefix(RESTORED_SONG_ID_PREFIX) else null
