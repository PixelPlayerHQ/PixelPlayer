package com.pixel.player.data.loudness

import com.pixel.player.data.media.AudioWindow

/**
 * Measures several parts of one file while it is decoded once. A null window is the whole file.
 */
internal class LoudnessWindows(
    private val windows: List<AudioWindow?>,
    private val sampleRate: Int,
    channelCount: Int,
) {
    private val meters = windows.map { LoudnessMeter(sampleRate, channelCount) }

    /** Where nothing is left to measure; the end of the file unless every window ends before it. */
    private val endUs: Long = windows.maxOf { it?.endMs?.times(1_000L) ?: Long.MAX_VALUE }

    fun isPast(positionUs: Long): Boolean = positionUs >= endUs

    /** Takes the next [frameCount] interleaved frames, which start at [positionUs] of the file. */
    fun add(samples: FloatArray, frameCount: Int, positionUs: Long) {
        for (index in windows.indices) {
            val window = windows[index]
            if (window == null) {
                meters[index].addInterleaved(samples, frameCount)
            } else {
                val frames = window.framesIn(positionUs, frameCount, sampleRate)
                if (!frames.isEmpty()) {
                    meters[index].addInterleaved(samples, frames.last - frames.first + 1, firstFrame = frames.first)
                }
            }
        }
    }

    /** One result per window, in their order. */
    fun results(): List<LoudnessAnalysis> = meters.map { meter ->
        when {
            meter.hasInvalidSamples -> LoudnessAnalysis.Failed
            else -> meter.result()?.let(LoudnessAnalysis::Measured) ?: LoudnessAnalysis.Unmeasurable
        }
    }

    companion object {
        /** Where decoding can start, or null for the beginning of the file. */
        fun startUs(windows: List<AudioWindow?>): Long? =
            windows.minOf { it?.startMs ?: 0L }.takeIf { it > 0L }?.times(1_000L)
    }
}
