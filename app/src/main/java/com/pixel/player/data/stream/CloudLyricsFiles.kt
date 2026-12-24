package com.pixel.player.data.stream

import java.io.File

/**
 * Deletes the lyrics files kept in [filesDir] for [songIds]. A removed account's songs come back
 * under the same ids when it is added again, and would find their old lyrics there.
 */
internal fun deleteLyricsFiles(filesDir: File, songIds: Collection<Long>) {
    if (songIds.isEmpty()) return
    val names = songIds.mapTo(HashSet(songIds.size)) { "$it.json" }
    File(filesDir, "lyrics").listFiles()?.filter { it.name in names }?.forEach { it.delete() }
}
