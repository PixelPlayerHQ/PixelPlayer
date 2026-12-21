package com.lostf1sh.pixelplayeross.data.waveform

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Collects decoded audio in fixed-size chunks of [chunkFrames] frames, then reduces them into
 * buckets. Chunking first keeps the result right when the container reports a wrong duration
 * (common with VBR MP3): the bucket split happens only once the real frame count is known.
 *
 * Each frame contributes one amplitude in 0..1 (the loudest channel of that frame).
 */
class WaveformAccumulator(private val chunkFrames: Int) {
    init {
        require(chunkFrames > 0) { "chunkFrames must be positive" }
    }

    private var chunkPeaks = FloatArray(INITIAL_CAPACITY)
    private var chunkMeanSquares = FloatArray(INITIAL_CAPACITY)
    private var chunkCount = 0

    private var currentPeak = 0f
    private var currentSumSquares = 0.0
    private var currentFrames = 0

    fun add(amplitude: Float) {
        if (amplitude > currentPeak) currentPeak = amplitude
        currentSumSquares += amplitude * amplitude
        if (++currentFrames == chunkFrames) closeChunk()
    }

    /** Returns null when no audio was added. */
    fun finish(bucketCount: Int = Waveform.DEFAULT_BUCKET_COUNT): Waveform? {
        if (currentFrames > 0) closeChunk()
        if (chunkCount == 0) return null
        return reduce(chunkPeaks, chunkMeanSquares, chunkCount, bucketCount)
    }

    private fun closeChunk() {
        if (chunkCount == chunkPeaks.size) {
            chunkPeaks = chunkPeaks.copyOf(chunkCount * 2)
            chunkMeanSquares = chunkMeanSquares.copyOf(chunkCount * 2)
        }
        chunkPeaks[chunkCount] = currentPeak
        chunkMeanSquares[chunkCount] = (currentSumSquares / currentFrames).toFloat()
        chunkCount++
        currentPeak = 0f
        currentSumSquares = 0.0
        currentFrames = 0
    }

    companion object {
        private const val INITIAL_CAPACITY = 4096

        /**
         * Splits the first [chunkCount] chunks into [bucketCount] contiguous, near-equal ranges. A
         * bucket's peak is the loudest chunk peak in its range and its RMS is the root of the mean
         * chunk mean-square. With fewer chunks than buckets, neighbouring buckets repeat a chunk.
         * Both series are then normalized to their own maximum.
         */
        fun reduce(
            chunkPeaks: FloatArray,
            chunkMeanSquares: FloatArray,
            chunkCount: Int,
            bucketCount: Int
        ): Waveform {
            require(bucketCount > 0) { "bucketCount must be positive" }
            require(chunkCount in 1..chunkPeaks.size && chunkCount <= chunkMeanSquares.size)
            val peaks = FloatArray(bucketCount)
            val rms = FloatArray(bucketCount)
            var maxPeak = 0f
            var maxRms = 0f
            for (bucket in 0 until bucketCount) {
                val start = rangeStart(bucket, chunkCount, bucketCount)
                val end = rangeEnd(bucket, chunkCount, bucketCount)
                var peak = 0f
                var sumMeanSquares = 0.0
                for (chunk in start until end) {
                    peak = max(peak, chunkPeaks[chunk])
                    sumMeanSquares += chunkMeanSquares[chunk]
                }
                val bucketRms = sqrt(sumMeanSquares / (end - start)).toFloat()
                peaks[bucket] = peak
                rms[bucket] = bucketRms
                maxPeak = max(maxPeak, peak)
                maxRms = max(maxRms, bucketRms)
            }
            normalize(peaks, maxPeak)
            normalize(rms, maxRms)
            return Waveform(peaks, rms)
        }

        /**
         * Averages [values] down (or repeats them up) to [targetCount] entries, using the same
         * range split as [reduce]. Renderers use it to fit the stored buckets to the bars on screen.
         */
        fun resample(values: FloatArray, targetCount: Int): FloatArray {
            if (targetCount <= 0 || values.isEmpty()) return FloatArray(targetCount.coerceAtLeast(0))
            val result = FloatArray(targetCount)
            for (index in 0 until targetCount) {
                val start = rangeStart(index, values.size, targetCount)
                val end = rangeEnd(index, values.size, targetCount)
                var sum = 0f
                for (source in start until end) sum += values[source]
                result[index] = sum / (end - start)
            }
            return result
        }

        private fun rangeStart(index: Int, sourceCount: Int, targetCount: Int): Int =
            ((index.toLong() * sourceCount) / targetCount).toInt().coerceAtMost(sourceCount - 1)

        private fun rangeEnd(index: Int, sourceCount: Int, targetCount: Int): Int =
            max(
                rangeStart(index, sourceCount, targetCount) + 1,
                (((index + 1).toLong() * sourceCount) / targetCount).toInt()
            ).coerceAtMost(sourceCount)

        private fun normalize(values: FloatArray, maxValue: Float) {
            if (maxValue <= 0f) return
            for (i in values.indices) values[i] = (values[i] / maxValue).coerceIn(0f, 1f)
        }
    }
}
