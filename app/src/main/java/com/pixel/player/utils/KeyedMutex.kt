package com.pixel.player.utils

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A [Mutex] for every key, which exists only while somebody holds it or waits for it. */
internal class KeyedMutex<K : Any> {

    private class Entry {
        val mutex = Mutex()
        var holders = 0
    }

    private val entries = HashMap<K, Entry>()

    suspend fun <T> withLock(key: K, block: suspend () -> T): T {
        val entry = synchronized(entries) { entries.getOrPut(key, ::Entry).apply { holders++ } }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(entries) {
                if (--entry.holders == 0) entries.remove(key)
            }
        }
    }

    /** How many callers hold the lock of [key] or wait for it. */
    fun holdersOf(key: K): Int = synchronized(entries) { entries[key]?.holders ?: 0 }
}
