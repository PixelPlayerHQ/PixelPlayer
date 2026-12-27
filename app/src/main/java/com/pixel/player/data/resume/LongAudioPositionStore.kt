package com.pixel.player.data.resume

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where long songs were left, in a small JSON file. It holds the [maxEntries] songs played last.
 * Calls take effect in the order they were made in.
 */
@Singleton
class LongAudioPositionStore internal constructor(
    private val file: File,
    private val maxEntries: Int = MAX_ENTRIES,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.filesDir, "long_audio_positions.json"))

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    /** The song played last comes last. Null until the file was read. */
    private var positions: LinkedHashMap<String, LongAudioPosition>? = null

    suspend fun get(songId: String): LongAudioPosition? = mutex.withLock { loaded()[songId] }

    suspend fun put(position: LongAudioPosition): Unit = mutex.withLock {
        val positions = loaded()
        if (positions[position.songId] == position) return@withLock
        positions.remove(position.songId)
        positions[position.songId] = position
        while (positions.size > maxEntries) positions.remove(positions.keys.first())
        write(positions.values.toList())
    }

    suspend fun remove(songId: String): Unit = mutex.withLock {
        val positions = loaded()
        if (positions.remove(songId) != null) write(positions.values.toList())
    }

    private suspend fun loaded(): LinkedHashMap<String, LongAudioPosition> =
        positions ?: read().associateByTo(LinkedHashMap()) { it.songId }.also { positions = it }

    private suspend fun read(): List<LongAudioPosition> = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext emptyList()
        runCatching { json.decodeFromString<List<LongAudioPosition>>(file.readText()) }
            .onFailure { Timber.tag(TAG).w(it, "Discarding unreadable positions of long songs") }
            .getOrDefault(emptyList())
    }

    /** Replaces the file in one step, so that a battery running out leaves the old one. */
    private suspend fun write(positions: List<LongAudioPosition>): Unit = withContext(Dispatchers.IO) {
        val temporary = file.resolveSibling("${file.name}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(json.encodeToString(positions).toByteArray())
                output.fd.sync()
            }
            if (!temporary.renameTo(file)) throw IOException("Could not replace ${file.name}")
        } catch (e: IOException) {
            Timber.tag(TAG).w(e, "Could not save the positions of long songs")
            temporary.delete()
        }
    }

    private companion object {
        const val TAG = "LongAudioPositionStore"
        const val MAX_ENTRIES = 300
    }
}
