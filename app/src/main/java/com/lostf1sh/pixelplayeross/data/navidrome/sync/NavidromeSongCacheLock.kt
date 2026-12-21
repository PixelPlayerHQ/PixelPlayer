package com.lostf1sh.pixelplayeross.data.navidrome.sync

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
     * Runs [write] for [serverKey]'s songs after bumping its revision. Fails when the account
     * changed (logout, new login) since the sync started, so a late sync never refills a cleared cache.
     */
    suspend fun <T> write(serverKey: String, write: suspend () -> T): T = mutex.withLock {
        check(currentServerKey() == serverKey) { "The Navidrome / Subsonic account changed during sync" }
        // Bumped first so a write that outlives the bump can't leave the unified library looking current.
        stateStore.update(serverKey) { it.copy(songCacheRevision = it.songCacheRevision + 1) }
        write()
    }

    /**
     * Runs a metadata-only write for [serverKey] under [mutex] without bumping `songCacheRevision`,
     * failing if the account changed (e.g. logout raced with an in-flight sync).
     */
    suspend fun <T> withAccountGuard(serverKey: String, block: suspend () -> T): T = mutex.withLock {
        check(currentServerKey() == serverKey) { "The Navidrome / Subsonic account changed during sync" }
        block()
    }
}
