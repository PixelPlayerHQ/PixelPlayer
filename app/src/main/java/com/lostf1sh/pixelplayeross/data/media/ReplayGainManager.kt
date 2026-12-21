package com.lostf1sh.pixelplayeross.data.media

import android.os.ParcelFileDescriptor
import com.kyant.taglib.TagLib
import com.lostf1sh.pixelplayeross.data.loudness.LoudnessStore
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow

/**
 * Reads ReplayGain metadata from audio files and computes volume multipliers.
 *
 * Supports standard tags:
 * - REPLAYGAIN_TRACK_GAIN (e.g. "-6.54 dB")
 * - REPLAYGAIN_ALBUM_GAIN (e.g. "-8.20 dB")
 *
 * The gain is converted to a linear volume multiplier: 10^(gainDb / 20)
 * and clamped to [0.0, 1.0] to avoid clipping.
 *
 * Songs without a track gain tag fall back to the loudness measured by the background scan
 * ([LoudnessStore]) while [useMeasuredLoudness] is on.
 */
@Singleton
class ReplayGainManager @Inject constructor(
    private val loudnessStore: LoudnessStore,
) {

    /** Mirrors "Analyze loudness of untagged songs". */
    @Volatile
    var useMeasuredLoudness: Boolean = false

    private val cache = object : LinkedHashMap<String, ReplayGainValues?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, ReplayGainValues?>) = size > 200
    }

    companion object {
        private const val TAG = "ReplayGainManager"

        private val TRACK_GAIN_KEYS = listOf(
            "REPLAYGAIN_TRACK_GAIN",
            "REPLAYGAIN_TRACK_GAIN_DB",
            "R128_TRACK_GAIN"
        )

        private val ALBUM_GAIN_KEYS = listOf(
            "REPLAYGAIN_ALBUM_GAIN",
            "REPLAYGAIN_ALBUM_GAIN_DB",
            "R128_ALBUM_GAIN"
        )

        const val DEFAULT_PRE_AMP_DB = 0.0f
    }

    data class ReplayGainValues(
        val trackGainDb: Float? = null,
        val albumGainDb: Float? = null
    )

    /**
     * Reads ReplayGain tags from the audio file at the given path.
     * Returns null if the file can't be read or no RG tags are found.
     */
    /**
     * Returns the cached ReplayGain values for the given path without triggering an IO read.
     * Returns null if the file has not been read yet.
     */
    fun getCachedReplayGain(filePath: String): ReplayGainValues? {
        if (filePath.isBlank()) return null
        return withMeasuredFallback(filePath, synchronized(cache) { cache[filePath] })
    }

    fun readReplayGain(filePath: String): ReplayGainValues? {
        if (filePath.isBlank()) return null
        if (useMeasuredLoudness) loudnessStore.load()
        return withMeasuredFallback(filePath, readTagReplayGain(filePath))
    }

    private fun readTagReplayGain(filePath: String): ReplayGainValues? {
        synchronized(cache) {
            if (cache.containsKey(filePath)) {
                Timber.tag(TAG).d("Cache hit for ${File(filePath).name}")
                return cache[filePath]
            }
        }

        val file = File(filePath)
        if (!file.exists() || !file.canRead()) return null

        return try {
            readTags(file).also { values ->
                values?.let {
                    Timber.tag(TAG).d("ReplayGain for ${file.name}: track=${it.trackGainDb}dB, album=${it.albumGainDb}dB")
                }
                synchronized(cache) { cache[filePath] = values }
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to read ReplayGain from: $filePath")
            null
        }
    }

    /**
     * Tags only, bypassing the playback cache and the measured fallback: how the loudness scan
     * tells untagged songs apart without evicting what playback needs.
     */
    fun readTagReplayGainUncached(file: File): ReplayGainValues? = try {
        readTags(file)
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "Failed to read ReplayGain from: ${file.path}")
        null
    }

    private fun readTags(file: File): ReplayGainValues? =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            val propertyMap = TagLib.getMetadata(fd.detachFd(), readPictures = false)?.propertyMap
                ?: return null
            val trackGain = extractGainValue(propertyMap, TRACK_GAIN_KEYS)
            val albumGain = extractGainValue(propertyMap, ALBUM_GAIN_KEYS)
            if (trackGain == null && albumGain == null) null
            else ReplayGainValues(trackGainDb = trackGain, albumGainDb = albumGain)
        }

    private fun withMeasuredFallback(filePath: String, tagged: ReplayGainValues?): ReplayGainValues? {
        if (!useMeasuredLoudness || tagged?.trackGainDb != null) return tagged
        val measured = loudnessStore.gainFor(filePath) ?: return tagged
        return ReplayGainValues(
            trackGainDb = measured.trackGainDb,
            albumGainDb = tagged?.albumGainDb ?: measured.albumGainDb,
        )
    }

    /**
     * Converts a dB gain value to a linear volume multiplier, clamped to [0, 1].
     * Negative gain values reduce volume (which is the common case for loud tracks).
     * Positive gain values would increase volume but we cap at 1.0 to prevent clipping.
     */
    fun gainDbToVolume(gainDb: Float, preAmpDb: Float = DEFAULT_PRE_AMP_DB): Float {
        val totalGainDb = gainDb + preAmpDb
        val linear = 10f.pow(totalGainDb / 20f)
        return linear.coerceIn(0f, 2f)
    }

    /**
     * Returns the volume multiplier for a track given its ReplayGain values and the selected mode.
     * Falls back to: track -> album -> 1.0 (no adjustment)
     */
    fun getVolumeMultiplier(
        values: ReplayGainValues?,
        useAlbumGain: Boolean = false,
        preAmpDb: Float = DEFAULT_PRE_AMP_DB
    ): Float {
        if (values == null) return 1f

        val gainDb = if (useAlbumGain) {
            values.albumGainDb ?: values.trackGainDb
        } else {
            values.trackGainDb ?: values.albumGainDb
        }

        return if (gainDb != null) {
            gainDbToVolume(gainDb, preAmpDb)
        } else {
            1f
        }
    }

    private fun extractGainValue(propertyMap: Map<String, Array<String>>, keys: List<String>): Float? {
        for (key in keys) {
            val rawValue = propertyMap[key]?.firstOrNull() ?: continue
            return parseGainString(rawValue)
        }
        return null
    }

    /**
     * Parses a ReplayGain string like "-6.54 dB" or "+3.21 dB" into a Float.
     * Handles variants with or without "dB" suffix and various whitespace.
     */
    private fun parseGainString(raw: String): Float? {
        val cleaned = raw.trim()
            .replace(Regex("[dD][bB]"), "")
            .trim()
        return cleaned.toFloatOrNull()
    }
}
