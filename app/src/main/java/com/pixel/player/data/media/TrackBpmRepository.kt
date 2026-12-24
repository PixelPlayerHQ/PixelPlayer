package com.pixel.player.data.media

import android.util.LruCache
import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tempo source for the smart crossfade: resolves a track's BPM from its embedded tag
 * (via [TagBpmReader]) and memoizes the result — including misses — so the transition
 * scheduler pays the file read at most once per track per process.
 *
 * Tag-only by design: no audio decoding or on-device analysis ever runs here, so a call
 * costs a handful of small file seeks on a cache miss and nothing at all afterwards.
 * Tracks without a readable file on this device (cloud streams that are not downloaded) or
 * without a plausible tag value simply resolve to null and the caller falls back to the
 * standard crossfade.
 */
@Singleton
class TrackBpmRepository @Inject constructor(
    private val playbackFiles: PlaybackFileResolver,
) {

    private object NoBpm

    // Keyed by file path; values are Float (plausible tagged BPM) or NoBpm (negative cache).
    private val cache = LruCache<String, Any>(CACHE_SIZE)

    /** Tagged BPM for [mediaItem]'s local file, or null when unavailable. Never analyzes audio. */
    suspend fun bpmFor(mediaItem: MediaItem?): Float? {
        val filePath = mediaItem?.let { playbackFiles.pathOf(it) } ?: return null

        cache.get(filePath)?.let { cached ->
            return cached as? Float
        }

        val bpm = withContext(Dispatchers.IO) {
            TagBpmReader.readBpm(filePath)
        }?.takeIf { it in PLAUSIBLE_TAG_BPM_RANGE }

        cache.put(filePath, bpm ?: NoBpm)
        return bpm
    }

    /** Forgets the tempo of the file at [filePath], whose tags were just rewritten. */
    fun invalidate(filePath: String) {
        cache.remove(filePath)
    }

    private companion object {
        const val CACHE_SIZE = 512

        // Implausible tag values (mis-tagged files, unit confusion) are treated as absent
        // rather than poisoning tempo-matching.
        val PLAUSIBLE_TAG_BPM_RANGE = 40f..220f
    }
}
