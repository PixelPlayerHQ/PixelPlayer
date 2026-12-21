package com.lostf1sh.pixelplayeross.data.waveform

import androidx.compose.runtime.Immutable

/**
 * Loudness outline of a track: [peaks] and [rms] hold one value per time bucket, each normalized to
 * 0..1 against the loudest bucket of the same series. Never mutate the arrays after construction.
 */
@Immutable
class Waveform(val peaks: FloatArray, val rms: FloatArray) {
    init {
        require(peaks.size == rms.size) { "peaks and rms must have the same bucket count" }
    }

    val bucketCount: Int get() = peaks.size

    override fun equals(other: Any?): Boolean =
        other is Waveform && peaks.contentEquals(other.peaks) && rms.contentEquals(other.rms)

    override fun hashCode(): Int = 31 * peaks.contentHashCode() + rms.contentHashCode()

    companion object {
        /** Bucket count stored on disk; renderers resample it to however many bars fit. */
        const val DEFAULT_BUCKET_COUNT = 200
    }
}

/** What the waveform seek bar can show for the current song. */
sealed interface WaveformState {
    /** Being read from the cache or decoded; draw a flat placeholder. */
    data object Loading : WaveformState

    /** No local audio to decode (cloud stream without a download) or decoding failed. */
    data object Unavailable : WaveformState

    data class Ready(val waveform: Waveform) : WaveformState
}
