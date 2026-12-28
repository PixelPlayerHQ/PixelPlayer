package com.pixel.player.data.offline

import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * Decides whether downloads still fit on the volume they are written to. Several run at once, so
 * each claims what it has yet to write, and [RESERVED_BYTES] stay free for the system, other apps
 * and the database.
 */
@Singleton
class DownloadStorage internal constructor(private val usableBytes: (directory: File) -> Long) {
    @Inject
    constructor() : this(File::getUsableSpace)

    private class Claim(val directory: File, val bytes: Long)

    private val claims = HashMap<String, Claim>()
    private val tracksInUse = MutableStateFlow<Set<String>>(emptySet())

    /** True when even the reserve is used up, whatever the running downloads still have to write. */
    fun isFull(directory: File): Boolean = usableBytes(directory) < RESERVED_BYTES

    /** Whether [bytes] more fit into [directory] next to what the running downloads still have to write. */
    @Synchronized
    fun hasRoomFor(bytes: Long, directory: File): Boolean = fits(bytes, directory)

    /**
     * Sets aside the [bytes] that [downloadId] still has to write, 0 when their number is unknown.
     * Repeated while it is written; false once they no longer fit.
     */
    @Synchronized
    fun claim(downloadId: String, bytes: Long, directory: File): Boolean {
        claims.remove(downloadId)
        if (!fits(bytes, directory)) return false
        claims[downloadId] = Claim(directory, bytes)
        return true
    }

    @Synchronized
    fun release(downloadId: String) {
        claims.remove(downloadId)
    }

    /**
     * Runs [block] once no other run of [downloadId] is left. A run that was paused may still write
     * its last bytes when the next one starts, which would then go on from the wrong position.
     */
    suspend fun <T> withTrack(downloadId: String, block: suspend () -> T): T {
        do {
            val inUse = tracksInUse.first { downloadId !in it }
        } while (!tracksInUse.compareAndSet(inUse, inUse + downloadId))
        try {
            return block()
        } finally {
            tracksInUse.update { it - downloadId }
        }
    }

    private fun fits(bytes: Long, directory: File): Boolean {
        val claimed = claims.values.sumOf { if (it.directory == directory) it.bytes else 0L }
        return usableBytes(directory) - claimed - bytes >= RESERVED_BYTES
    }

    internal companion object {
        const val RESERVED_BYTES = 300L * 1024L * 1024L
    }
}
