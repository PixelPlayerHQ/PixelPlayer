package com.pixel.player.data.offline

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides whether downloads still fit on the device. Several run at once, so each claims what it
 * has yet to write, and [RESERVED_BYTES] stay free for the system, other apps and the database.
 */
@Singleton
class DownloadStorage internal constructor(private val usableBytes: () -> Long) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this({ CloudOfflineRepository.downloadDirectory(context).usableSpace })

    private val claims = HashMap<String, Long>()

    /** True when even the reserve is used up, whatever the running downloads still have to write. */
    val isFull: Boolean get() = usableBytes() < RESERVED_BYTES

    /** Whether [bytes] more fit next to what the running downloads still have to write. */
    @Synchronized
    fun hasRoomFor(bytes: Long): Boolean = fits(bytes, claims.values.sum())

    /**
     * Sets aside the [bytes] that [downloadId] still has to write, 0 when their number is unknown.
     * Repeated while it is written; false once they no longer fit.
     */
    @Synchronized
    fun claim(downloadId: String, bytes: Long): Boolean {
        claims.remove(downloadId)
        if (!fits(bytes, claims.values.sum())) return false
        claims[downloadId] = bytes
        return true
    }

    @Synchronized
    fun release(downloadId: String) {
        claims.remove(downloadId)
    }

    private fun fits(bytes: Long, claimed: Long): Boolean =
        usableBytes() - claimed - bytes >= RESERVED_BYTES

    internal companion object {
        const val RESERVED_BYTES = 300L * 1024L * 1024L
    }
}
