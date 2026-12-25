package com.pixel.player.data.navidrome.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Held by every write to the cached Navidrome songs and by every unified-library rebuild, so a
 * rebuild never pairs a write's new revision with the rows from before it.
 */
internal class NavidromeSongCacheLock(
    private val stateStore: NavidromeSyncStateStore,
    private val currentServerKey: () -> String?
) {
    val mutex = Mutex()

    /** Whether [serverKey] is still the signed-in account. */
    fun isCurrentAccount(serverKey: String): Boolean = currentServerKey() == serverKey

    /**
     * Runs [write] for [serverKey]'s cached rows. Fails when the account changed (logout, new login)
     * since the sync started, so a late sync never refills a cleared cache.
     *
     * [write] calls [markSongsChanged] before it changes a row the unified library is built from.
     */
    suspend fun <T> write(serverKey: String, write: suspend () -> T): T = mutex.withLock {
        check(currentServerKey() == serverKey) { "The Navidrome / Subsonic account changed during sync" }
        write()
    }

    /**
     * Makes the next unified-library rebuild due. Only inside [write], and before the rows change:
     * a write that outlives this can't leave the unified library looking current.
     */
    fun markSongsChanged(serverKey: String) {
        stateStore.update(serverKey) { it.copy(songCacheRevision = it.songCacheRevision + 1) }
    }
}
