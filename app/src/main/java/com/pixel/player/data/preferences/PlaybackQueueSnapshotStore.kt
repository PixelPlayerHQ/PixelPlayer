package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.PlaybackQueueState
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Keeps the playback queue across process deaths in two files, so that saving the position does
 * not write thousands of songs again. [queueFile] holds a whole [PlaybackQueueSnapshot] and is
 * written when its songs change. The state file next to it holds what changed since, and counts
 * only while it names the queue that is in [queueFile].
 */
internal class PlaybackQueueSnapshotStore(
    private val queueFile: File,
    private val json: Json,
    private val dataStore: DataStore<Preferences>,
) {
    private val stateFile = queueFile.resolveSibling(STATE_FILE_NAME)
    private val mutex = Mutex()
    private var isLoaded = false

    /** What the two files hold together. */
    private var saved: PlaybackQueueSnapshot? = null

    suspend fun load(): PlaybackQueueSnapshot? = mutex.withLock { loadLocked() }

    suspend fun save(snapshot: PlaybackQueueSnapshot?) {
        mutex.withLock {
            loadLocked()
            saveLocked(snapshot)
        }
    }

    /** Replaces the saved queue, if there is one, with what [transform] makes of it. */
    suspend fun update(transform: (PlaybackQueueSnapshot) -> PlaybackQueueSnapshot?) {
        mutex.withLock {
            loadLocked()?.let { saveLocked(transform(it)) }
        }
    }

    private suspend fun loadLocked(): PlaybackQueueSnapshot? {
        if (!isLoaded) {
            withContext(Dispatchers.IO) {
                saved = if (queueFile.isFile) readFiles() else importFromPreferences()
                isLoaded = true
            }
        }
        return saved
    }

    private fun readFiles(): PlaybackQueueSnapshot? {
        val queue = decode<PlaybackQueueSnapshot> { queueFile.readText() } ?: return null
        val state = decode<PlaybackQueueState> { stateFile.readText() }
            ?.takeIf { it.queueId == queue.queueId }
            ?: return queue
        return queue.copy(
            currentMediaId = state.currentMediaId,
            currentIndex = state.currentIndex,
            currentPositionMs = state.currentPositionMs,
            playWhenReady = state.playWhenReady,
            repeatMode = state.repeatMode,
            shuffleEnabled = state.shuffleEnabled,
            savedAtEpochMs = state.savedAtEpochMs,
            isClosed = state.isClosed,
            radioSeedId = state.radioSeedId,
        )
    }

    /** The first versions kept the queue in the settings DataStore. */
    private suspend fun importFromPreferences(): PlaybackQueueSnapshot? {
        val raw = runCatching { dataStore.data.first()[LEGACY_KEY] }.getOrNull() ?: return null
        val snapshot = decode<PlaybackQueueSnapshot> { raw }
        runCatching {
            if (snapshot != null) queueFile.replaceWith(raw)
            dataStore.edit { it.remove(LEGACY_KEY) }
        }
        return snapshot
    }

    private suspend fun saveLocked(snapshot: PlaybackQueueSnapshot?) = withContext(Dispatchers.IO) {
        val previous = saved
        if (snapshot == null || snapshot.items.isEmpty()) {
            queueFile.delete()
            stateFile.delete()
            saved = null
            return@withContext
        }
        // A file from before the queue was named has to be written once more to get its name.
        val queueId = if (previous != null && previous.items == snapshot.items) previous.queueId else null
        if (previous == null || queueId == null) {
            val queue = snapshot.copy(queueId = UUID.randomUUID().toString())
            queueFile.replaceWith(json.encodeToString(queue))
            stateFile.delete()
            saved = queue
            return@withContext
        }
        val state = snapshot.stateOf(queueId)
        val previousState = previous.stateOf(queueId).copy(savedAtEpochMs = state.savedAtEpochMs)
        // While music plays the time matters by itself: it tells how long ago playback was cut off.
        if (state.playWhenReady || state != previousState) stateFile.replaceWith(json.encodeToString(state))
        // Taking the new list as well lets the next comparison end at once.
        saved = snapshot.copy(queueId = queueId)
    }

    private fun PlaybackQueueSnapshot.stateOf(queueId: String) = PlaybackQueueState(
        queueId = queueId,
        currentMediaId = currentMediaId,
        currentIndex = currentIndex,
        currentPositionMs = currentPositionMs,
        playWhenReady = playWhenReady,
        repeatMode = repeatMode,
        shuffleEnabled = shuffleEnabled,
        savedAtEpochMs = savedAtEpochMs,
        isClosed = isClosed,
        radioSeedId = radioSeedId,
    )

    /** Null for a missing or damaged file: a queue that cannot be read must not stop playback. */
    private inline fun <reified T> decode(read: () -> String): T? =
        runCatching { json.decodeFromString<T>(read()) }.getOrNull()

    /** Replaces the file in one step; the sync keeps a battery running out from leaving it empty. */
    private fun File.replaceWith(content: String) {
        parentFile?.mkdirs()
        val temporary = resolveSibling("$name.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(content.toByteArray())
                output.fd.sync()
            }
            if (!temporary.renameTo(this)) writeText(content)
        } finally {
            temporary.delete()
        }
    }

    private companion object {
        const val STATE_FILE_NAME = "playback_queue_state.json"
        val LEGACY_KEY = stringPreferencesKey("playback_queue_snapshot_v1")
    }
}
