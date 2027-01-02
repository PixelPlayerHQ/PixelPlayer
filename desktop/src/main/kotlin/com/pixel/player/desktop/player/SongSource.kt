package com.pixel.player.desktop.player

import com.pixel.player.desktop.engine.SongStream
import com.pixel.player.desktop.model.Track

/** Where the player gets its songs from. It asks while others wait for it, so nothing here may take time. */
interface SongSource {
    fun open(track: Track): SongFile

    /** False for a song that would not play now. The player goes on to the next one without trying. */
    fun isAvailable(track: Track): Boolean

    /** Whether the song is on this computer, so that it can be prepared without anybody having asked for it. */
    fun isHere(track: Track): Boolean

    /** Called with what plays and what comes after it whenever either changes. */
    fun use(current: Track?, next: Track?)
}

class SongFile(val path: String, val stream: SongStream? = null)

/** Songs that are all files on this computer. */
object LocalSongs : SongSource {
    override fun open(track: Track) = SongFile(track.path)
    override fun isAvailable(track: Track) = true
    override fun isHere(track: Track) = true
    override fun use(current: Track?, next: Track?) = Unit
}
