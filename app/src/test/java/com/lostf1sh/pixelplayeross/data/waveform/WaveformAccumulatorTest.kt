package com.lostf1sh.pixelplayeross.data.waveform

import com.google.common.truth.Truth.assertThat
import kotlin.math.sqrt
import org.junit.jupiter.api.Test

class WaveformAccumulatorTest {

    @Test
    fun `reduce takes the loudest peak and the mean energy of each bucket's chunks`() {
        val waveform = WaveformAccumulator.reduce(
            chunkPeaks = floatArrayOf(0.2f, 0.4f, 0.1f, 0.8f),
            chunkMeanSquares = floatArrayOf(0.04f, 0.12f, 0.01f, 0.49f),
            chunkCount = 4,
            bucketCount = 2
        )

        assertThat(waveform.peaks.toList()).containsExactly(0.5f, 1f).inOrder()
        val firstRms = sqrt((0.04 + 0.12) / 2).toFloat()
        val secondRms = sqrt((0.01 + 0.49) / 2).toFloat()
        assertThat(waveform.rms[0]).isWithin(1e-5f).of(firstRms / secondRms)
        assertThat(waveform.rms[1]).isWithin(1e-5f).of(1f)
    }

    @Test
    fun `an uneven split still covers every chunk, so a loud ending lands in the last bucket`() {
        val peaks = FloatArray(10).also { it[9] = 1f }

        val waveform = WaveformAccumulator.reduce(peaks, peaks.copyOf(), chunkCount = 10, bucketCount = 3)

        assertThat(waveform.peaks.toList()).containsExactly(0f, 0f, 1f).inOrder()
    }

    @Test
    fun `fewer chunks than buckets repeat chunks instead of leaving empty buckets`() {
        val waveform = WaveformAccumulator.reduce(
            chunkPeaks = floatArrayOf(0.5f, 1f),
            chunkMeanSquares = floatArrayOf(0.25f, 1f),
            chunkCount = 2,
            bucketCount = 4
        )

        assertThat(waveform.peaks.toList()).containsExactly(0.5f, 0.5f, 1f, 1f).inOrder()
        assertThat(waveform.rms.toList()).containsExactly(0.5f, 0.5f, 1f, 1f).inOrder()
    }

    @Test
    fun `reduce ignores unused capacity past chunkCount`() {
        val waveform = WaveformAccumulator.reduce(
            chunkPeaks = floatArrayOf(0.5f, 0.25f, 9f, 9f),
            chunkMeanSquares = floatArrayOf(0.25f, 0.0625f, 9f, 9f),
            chunkCount = 2,
            bucketCount = 2
        )

        assertThat(waveform.peaks.toList()).containsExactly(1f, 0.5f).inOrder()
    }

    @Test
    fun `silence stays at zero instead of dividing by zero`() {
        val accumulator = WaveformAccumulator(chunkFrames = 4)
        repeat(40) { accumulator.add(0f) }

        val waveform = accumulator.finish(bucketCount = 5)!!

        assertThat(waveform.peaks.toList()).containsExactly(0f, 0f, 0f, 0f, 0f)
        assertThat(waveform.rms.toList()).containsExactly(0f, 0f, 0f, 0f, 0f)
    }

    @Test
    fun `finish keeps a trailing partial chunk`() {
        val accumulator = WaveformAccumulator(chunkFrames = 2)
        listOf(0.5f, 0.5f, 1f, 1f, 0.25f).forEach(accumulator::add)

        val waveform = accumulator.finish(bucketCount = 3)!!

        assertThat(waveform.peaks.toList()).containsExactly(0.5f, 1f, 0.25f).inOrder()
        assertThat(waveform.rms.toList()).containsExactly(0.5f, 1f, 0.25f).inOrder()
    }

    @Test
    fun `chunk storage grows past its initial capacity`() {
        val accumulator = WaveformAccumulator(chunkFrames = 1)
        repeat(10_000) { accumulator.add(if (it == 9_999) 1f else 0.5f) }

        val waveform = accumulator.finish(bucketCount = 2)!!

        assertThat(waveform.peaks.toList()).containsExactly(0.5f, 1f).inOrder()
    }

    @Test
    fun `finish without audio returns null`() {
        assertThat(WaveformAccumulator(chunkFrames = 8).finish()).isNull()
    }

    @Test
    fun `resample averages down and repeats up`() {
        assertThat(WaveformAccumulator.resample(floatArrayOf(1f, 3f, 5f, 7f), 2).toList())
            .containsExactly(2f, 6f).inOrder()
        assertThat(WaveformAccumulator.resample(floatArrayOf(1f, 2f), 4).toList())
            .containsExactly(1f, 1f, 2f, 2f).inOrder()
    }
}
