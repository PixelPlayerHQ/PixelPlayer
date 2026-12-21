package com.lostf1sh.pixelplayeross.data.navidrome.playback

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** A play to submit with `scrobble(submission=true, time=timeMs)`. */
data class PendingScrobble(val songId: String, val timeMs: Long)

/** What a flush does with one queued scrobble after trying to send it. */
enum class ScrobbleSendOutcome {
    /** Accepted: remove it. */
    SENT,
    /** Refused for good (unknown song, endpoint missing): remove it without retrying. */
    DROPPED,
    /** Not reachable now: keep it and everything after it for the next flush. */
    RETRY_LATER
}

/**
 * Plays that couldn't be submitted yet, one file per server account (named by a hash of the
 * account key), so they survive restarts and go to the server they were played from. Not part of
 * backups: restoring them on another device would count the plays twice.
 */
@Singleton
class NavidromeScrobbleQueue internal constructor(private val directory: () -> File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this({ File(context.filesDir, DIRECTORY_NAME) })

    private val mutex = Mutex()
    private val cache = HashMap<String, MutableList<PendingScrobble>>()

    suspend fun enqueue(accountKey: String, scrobble: PendingScrobble) = mutex.withLock {
        val items = load(accountKey)
        items += scrobble
        if (items.size > MAX_PENDING) {
            items.sortBy { it.timeMs }
            repeat(items.size - MAX_PENDING) { items.removeAt(0) }
        }
        save(accountKey, items)
    }

    suspend fun hasPending(accountKey: String): Boolean = mutex.withLock { load(accountKey).isNotEmpty() }

    suspend fun pending(accountKey: String): List<PendingScrobble> = mutex.withLock { load(accountKey).toList() }

    /** Drops any queued scrobbles for [accountKey] from memory and disk, as removing its account does. */
    suspend fun clear(accountKey: String) = mutex.withLock {
        cache.remove(accountKey)
        withContext(Dispatchers.IO) { fileFor(accountKey).delete() }
    }

    /**
     * Sends [accountKey]'s queued plays oldest first, each with its original play time, until one
     * has to wait. Holding the lock keeps two flushes from sending the same play.
     */
    suspend fun flush(accountKey: String, send: suspend (PendingScrobble) -> ScrobbleSendOutcome) = mutex.withLock {
        val items = load(accountKey)
        if (items.isEmpty()) return@withLock
        items.sortBy { it.timeMs }
        while (items.isNotEmpty()) {
            if (send(items.first()) == ScrobbleSendOutcome.RETRY_LATER) break
            items.removeAt(0)
            // Saved per item: a process death mid-flush must not resend what the server already has.
            save(accountKey, items)
        }
    }

    private suspend fun load(accountKey: String): MutableList<PendingScrobble> {
        cache[accountKey]?.let { return it }
        val items = withContext(Dispatchers.IO) {
            val file = fileFor(accountKey)
            if (!file.isFile) return@withContext mutableListOf()
            runCatching {
                val array = JSONArray(file.readText())
                MutableList(array.length()) { index ->
                    val obj = array.getJSONObject(index)
                    PendingScrobble(obj.getString(KEY_ID), obj.getLong(KEY_TIME))
                }
            }.getOrElse { error ->
                Timber.w(error, "Discarding unreadable Subsonic scrobble queue")
                mutableListOf()
            }
        }
        cache[accountKey] = items
        return items
    }

    private suspend fun save(accountKey: String, items: List<PendingScrobble>) = withContext(Dispatchers.IO) {
        val file = fileFor(accountKey)
        if (items.isEmpty()) {
            file.delete()
            return@withContext
        }
        val json = JSONArray().apply {
            items.forEach { put(JSONObject().put(KEY_ID, it.songId).put(KEY_TIME, it.timeMs)) }
        }.toString()
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json)
        if (!temp.renameTo(file)) {
            file.writeText(json)
            temp.delete()
        }
    }

    private fun fileFor(accountKey: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(accountKey.toByteArray(Charsets.UTF_8))
        val name = digest.take(16).joinToString("") { "%02x".format(it) }
        return File(directory(), "$name.json")
    }

    private companion object {
        const val DIRECTORY_NAME = "subsonic_scrobble_queue"
        const val KEY_ID = "id"
        const val KEY_TIME = "time"
        /** About a month of heavy offline listening; older plays go first. */
        const val MAX_PENDING = 2_000
    }
}
