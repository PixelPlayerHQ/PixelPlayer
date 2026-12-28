package com.pixel.player.data.loudness

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** One measured song. [sizeBytes] and [lastModified] tell a rewritten file from the measured one. */
@Serializable
data class LoudnessEntry(
    val songId: String,
    val path: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val albumId: Long,
    val integratedLufs: Double,
    val gatedBlocks: Int,
    /** The part of the file that was measured, for a track of a CUE sheet. */
    val windowStartMs: Long? = null,
    val windowEndMs: Long? = null,
) {
    fun matches(file: File): Boolean = file.length() == sizeBytes && file.lastModified() == lastModified

    val isWholeFile: Boolean get() = windowStartMs == null

    val measurement: LoudnessMeasurement get() = LoudnessMeasurement(integratedLufs, gatedBlocks)
}

/**
 * A song the scan does not need to decode again while the file stays the same: it carries its
 * own ReplayGain tags, has nothing to measure, or failed too often.
 */
@Serializable
data class SkippedSong(
    val songId: String,
    val sizeBytes: Long,
    val lastModified: Long,
    /** How many scans failed to decode it; 0 when there is no point in trying. */
    val failedAttempts: Int = 0,
    /** The part of the file that was tried, for a track of a CUE sheet. */
    val windowStartMs: Long? = null,
    val windowEndMs: Long? = null,
) {
    fun matches(file: File): Boolean = file.length() == sizeBytes && file.lastModified() == lastModified

    /** The failure may have been a passing one, such as a codec the system had no room for. */
    val isWorthRetrying: Boolean get() = failedAttempts in 1 until MAX_FAILED_ATTEMPTS

    private companion object {
        const val MAX_FAILED_ATTEMPTS = 3
    }
}

@Serializable
internal data class LoudnessCacheFile(
    /** Files of the first version do not name it. */
    val version: Int = 1,
    val tracks: List<LoudnessEntry> = emptyList(),
    val skipped: List<SkippedSong> = emptyList(),
    /** Album id to integrated loudness, present only once every song of the album is measured. */
    val albums: Map<Long, Double> = emptyMap(),
) {
    companion object {
        /** 2: 16-bit FLAC and WAV files can be measured, which version 1 skipped as unreadable. */
        const val CURRENT_VERSION = 2
    }
}

/** ReplayGain values derived from measured loudness. */
data class MeasuredGain(val trackGainDb: Float, val albumGainDb: Float?)

/**
 * Measured loudness of songs without ReplayGain tags, kept in a small JSON file next to the
 * app data (not in Room). Reads come from memory; [load] must have run (off the main thread)
 * before they return anything.
 */
@Singleton
class LoudnessStore internal constructor(private val file: File) {

    @Inject
    constructor(@ApplicationContext context: Context) :
        this(File(File(context.filesDir, "loudness"), "loudness_cache.json"))

    private val json = Json { ignoreUnknownKeys = true }
    private val byId = ConcurrentHashMap<String, LoudnessEntry>()
    private val byPath = ConcurrentHashMap<String, LoudnessEntry>()
    private val albumLufs = ConcurrentHashMap<Long, Double>()
    private val skipped = ConcurrentHashMap<String, SkippedSong>()
    private val lock = Any()
    private val writeLock = Any()

    @Volatile
    private var loaded = false

    private val _measuredCount = MutableStateFlow(0)
    val measuredCount: StateFlow<Int> = _measuredCount.asStateFlow()

    fun load() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            if (file.exists()) {
                runCatching { json.decodeFromString<LoudnessCacheFile>(file.readText()) }
                    .onSuccess { cache ->
                        cache.tracks.forEach(::index)
                        albumLufs.putAll(cache.albums)
                        if (cache.version == LoudnessCacheFile.CURRENT_VERSION) {
                            cache.skipped.forEach { skipped[it.songId] = it }
                        }
                    }
                    .onFailure { Timber.tag(TAG).w(it, "Discarding unreadable loudness cache") }
            }
            loaded = true
            _measuredCount.value = byId.size
        }
    }

    fun entryForSong(songId: String): LoudnessEntry? = byId[songId]

    fun skippedSong(songId: String): SkippedSong? = skipped[songId]

    fun markSkipped(song: SkippedSong) {
        synchronized(lock) {
            byId.remove(song.songId)?.let { byPath.remove(it.path, it) }
            skipped[song.songId] = song
            _measuredCount.value = byId.size
        }
    }

    /**
     * Gain from the measured loudness of the file at [path], or null when it was not measured.
     * The tracks of a CUE sheet share one file, so theirs are found by [cueSongId].
     */
    fun gainFor(path: String, cueSongId: String? = null): MeasuredGain? {
        val entry = (if (cueSongId == null) byPath[path] else byId[cueSongId]?.takeIf { it.path == path })
            ?: return null
        val album = albumLufs[entry.albumId]
        return MeasuredGain(
            trackGainDb = entry.measurement.replayGainDb,
            albumGainDb = album?.let { LoudnessMeasurement(it, 0).replayGainDb },
        )
    }

    fun put(entry: LoudnessEntry) {
        synchronized(lock) {
            byId[entry.songId]?.let { previous -> byPath.remove(previous.path, previous) }
            index(entry)
            skipped.remove(entry.songId)
            _measuredCount.value = byId.size
        }
    }

    /**
     * Drops songs that left the library, and moves those whose tags put them in another album.
     * [albumIds] has the album of every library song by song id.
     */
    fun updateSongs(albumIds: Map<String, Long>) {
        synchronized(lock) {
            byId.values.toList().forEach { entry ->
                val albumId = albumIds[entry.songId]
                if (albumId == null) {
                    byId.remove(entry.songId)
                    byPath.remove(entry.path, entry)
                } else if (albumId != entry.albumId) {
                    index(entry.copy(albumId = albumId))
                }
            }
            skipped.keys.retainAll(albumIds.keys)
            _measuredCount.value = byId.size
        }
    }

    fun replaceAlbumLoudness(albums: Map<Long, Double>) {
        synchronized(lock) {
            albumLufs.clear()
            albumLufs.putAll(albums)
        }
    }

    private fun index(entry: LoudnessEntry) {
        byId[entry.songId] = entry
        if (entry.isWholeFile) byPath[entry.path] = entry
    }

    fun entries(): Collection<LoudnessEntry> = byId.values

    /** Writes the cache atomically: a crash mid-write leaves the previous file intact. */
    fun save() {
        synchronized(writeLock) {
            val snapshot = synchronized(lock) {
                LoudnessCacheFile(
                    version = LoudnessCacheFile.CURRENT_VERSION,
                    tracks = byId.values.toList(),
                    skipped = skipped.values.toList(),
                    albums = HashMap(albumLufs),
                )
            }
            runCatching {
                val parent = file.parentFile
                parent?.mkdirs()
                val temp = File.createTempFile("${file.name}.", ".tmp", parent)
                try {
                    temp.writeText(json.encodeToString(LoudnessCacheFile.serializer(), snapshot))
                    if (!temp.renameTo(file)) {
                        file.delete()
                        check(temp.renameTo(file)) { "Could not replace ${file.name}" }
                    }
                } catch (e: Exception) {
                    temp.delete()
                    throw e
                }
            }.onFailure { Timber.tag(TAG).w(it, "Failed to save loudness cache") }
        }
    }

    private companion object {
        const val TAG = "LoudnessStore"
    }
}
