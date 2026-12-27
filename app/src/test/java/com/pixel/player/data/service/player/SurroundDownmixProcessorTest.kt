package com.pixel.player.data.service.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.SurroundDownmixLevel
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SurroundDownmixProcessorTest {

    @Test
    fun queueInput_reusesDrainedPcm16BufferWithoutReturningOldSamples() {
        val processor = SurroundDownmixProcessor()
        processor.configure(AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT))
        processor.queueInput(shortBufferOf(100, 200, 0, 0, 0, 0))
        val first = processor.getOutput()
        assertThat(readShorts(first)).containsExactly(41, 83).inOrder()
        first.position(first.limit())
        assertThat(processor.getOutput().hasRemaining()).isFalse()

        processor.queueInput(shortBufferOf(300, 400, 0, 0, 0, 0))
        val second = processor.getOutput()
        assertThat(second).isSameInstanceAs(first)
        assertThat(readShorts(second)).containsExactly(124, 166).inOrder()
    }

    @Test
    fun queueInput_growsFloatBufferThenReusesItForSmallerChunks() {
        val processor = SurroundDownmixProcessor()
        processor.configure(AudioFormat(48_000, 8, C.ENCODING_PCM_FLOAT))
        processor.queueInput(floatBufferOf(0.1f, 0.2f, 0f, 0f, 0f, 0f, 0f, 0f))
        val first = processor.getOutput()
        first.position(first.limit())

        processor.queueInput(floatBufferOf(
            0.3f, 0.4f, 0f, 0f, 0f, 0f, 0f, 0f,
            0.5f, 0.6f, 0f, 0f, 0f, 0f, 0f, 0f
        ))
        val grown = processor.getOutput()
        assertThat(grown).isNotSameInstanceAs(first)
        assertScaled71(readFloats(grown), 0.3f, 0.4f, 0.5f, 0.6f)
        grown.position(grown.limit())

        processor.queueInput(floatBufferOf(0.7f, 0.8f, 0f, 0f, 0f, 0f, 0f, 0f))
        val smaller = processor.getOutput()
        assertThat(smaller).isSameInstanceAs(grown)
        assertScaled71(readFloats(smaller), 0.7f, 0.8f)
    }

    @Test
    @Suppress("DEPRECATION")
    fun flush_discardsPendingOutputButRetainsStorageUntilReset() {
        val processor = SurroundDownmixProcessor()
        val format = AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT)
        processor.configure(format)
        processor.queueInput(shortBufferOf(100, 200, 0, 0, 0, 0))
        val first = processor.getOutput()
        first.position(first.limit())

        processor.queueInput(shortBufferOf(300, 400, 0, 0, 0, 0))
        processor.queueEndOfStream()
        processor.flush()
        assertThat(processor.getOutput().hasRemaining()).isFalse()
        assertThat(processor.isEnded()).isFalse()
        processor.queueInput(shortBufferOf(500, 600, 0, 0, 0, 0))
        val afterFlush = processor.getOutput()
        assertThat(afterFlush).isSameInstanceAs(first)
        assertThat(readShorts(afterFlush)).containsExactly(207, 249).inOrder()
        afterFlush.position(afterFlush.limit())

        processor.reset()
        assertThat(processor.isActive()).isFalse()
        processor.configure(format)
        processor.queueInput(shortBufferOf(700, 800, 0, 0, 0, 0))
        val afterReset = processor.getOutput()
        assertThat(afterReset).isNotSameInstanceAs(first)
        assertThat(readShorts(afterReset)).containsExactly(290, 331).inOrder()
    }

    @Test
    fun queueInput_downmixes51Pcm16BitToStereo() {
        val processor = SurroundDownmixProcessor()
        val outputFormat = processor.configure(AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT))

        processor.queueInput(
            shortBufferOf(
                1_000, 2_000, 3_000, 4_000, 5_000, 6_000
            )
        )

        assertThat(processor.isActive()).isTrue()
        assertThat(outputFormat.channelCount).isEqualTo(2)
        assertThat(readShorts(processor.getOutput()))
            .containsExactly(2_757, 3_464)
            .inOrder()
    }

    @Test
    fun queueInput_downmixes71FloatToStereo() {
        val processor = SurroundDownmixProcessor()
        val outputFormat = processor.configure(AudioFormat(48_000, 8, C.ENCODING_PCM_FLOAT))

        processor.queueInput(
            floatBufferOf(
                0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f, 0.8f
            )
        )

        assertThat(processor.isActive()).isTrue()
        assertThat(outputFormat.channelCount).isEqualTo(2)

        val output = readFloats(processor.getOutput())
        assertThat(output).hasSize(2)
        assertThat(output[0]).isWithin(1e-6f).of((0.1f + 0.707f * (0.3f + 0.5f + 0.7f)) / 3.121f)
        assertThat(output[1]).isWithin(1e-6f).of((0.2f + 0.707f * (0.3f + 0.6f + 0.8f)) / 3.121f)
    }

    @Test
    fun queueInput_keepsChannelsAtFullScaleWithinFullScale() {
        for (channels in listOf(6, 8)) {
            val processor = SurroundDownmixProcessor()
            processor.configure(AudioFormat(48_000, channels, C.ENCODING_PCM_16BIT))
            for (level in listOf(32_767, 20_000, -32_768)) {
                processor.queueInput(shortBufferOf(*IntArray(channels) { level }))
                // Clipping would flatten the louder levels to the same value.
                assertThat(readShorts(processor.getOutput())).containsExactly(level, level).inOrder()
            }
        }
    }

    @Test
    fun clipSafe_isTheUnlimitedMixBitForBit() {
        val samples = doubleArrayOf(1.0, -1.0, 0.9, 0.3, 0.8, -0.7)
        val scale = 1.0 / (1.0 + 2 * 0.707)
        val left = scale * (1.0 + 0.707 * (0.9 + 0.8))
        val right = scale * (-1.0 + 0.707 * (0.9 - 0.7))

        SurroundDownmixProcessor.downmixToStereo(
            samples, 1, 6, IntArray(6) { it }, SurroundDownmixLevel.CLIP_SAFE
        )

        assertThat(samples[0]).isEqualTo(left)
        assertThat(samples[1]).isEqualTo(right)
    }

    @Test
    fun level_changesWithoutConfiguringAgain() {
        var level = SurroundDownmixLevel.CLIP_SAFE
        val processor = SurroundDownmixProcessor { level }
        processor.configure(AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT))
        val outputs = SurroundDownmixLevel.entries.map {
            level = it
            processor.queueInput(shortBufferOf(1_000, 2_000, 0, 0, 0, 0))
            readShorts(processor.getOutput())
        }

        // 0, +4.6 and +7.7 dB over 1000 / 2.414 and 2000 / 2.414.
        assertThat(outputs).containsExactly(listOf(414, 829), listOf(703, 1407), listOf(1005, 2010)).inOrder()
    }

    @Test
    fun louderLevels_neverWrapAroundOrExceedFullScale() {
        for (level in listOf(SurroundDownmixLevel.BALANCED, SurroundDownmixLevel.FULL)) {
            for (channels in listOf(6, 8)) {
                val pcm16 = SurroundDownmixProcessor { level }
                pcm16.configure(AudioFormat(48_000, channels, C.ENCODING_PCM_16BIT))
                pcm16.queueInput(shortBufferOf(*IntArray(channels) { 32_767 }, *IntArray(channels) { -32_768 }))
                val shorts = readShorts(pcm16.getOutput())
                assertThat(shorts.take(2).min()).isGreaterThan(30_000)
                assertThat(shorts.drop(2).max()).isLessThan(-30_000)

                val float = SurroundDownmixProcessor { level }
                float.configure(AudioFormat(48_000, channels, C.ENCODING_PCM_FLOAT))
                float.queueInput(floatBufferOf(*FloatArray(channels) { 1f }))
                assertThat(readFloats(float.getOutput()).max()).isAtMost(1f)
            }
        }
    }

    @Test
    fun softLimit_isIdentityBelowTheKneeAndRisesSmoothlyToFullScale() {
        for (sample in listOf(0.0, 0.1, -0.5, 0.75, -0.75)) {
            assertThat(SurroundDownmixProcessor.softLimit(sample, 1.0)).isEqualTo(sample)
        }
        val step = 1e-4
        var previous = 0.75
        for (i in 1..30_000) {
            val limited = SurroundDownmixProcessor.softLimit(0.75 + i * step, 1.0)
            assertThat(limited).isAtLeast(previous)
            assertThat(limited - previous).isAtMost(step * 1.000001)
            assertThat(limited).isAtMost(1.0)
            previous = limited
        }
        // No corner at the knee: the first step above it is as long as one below.
        assertThat(SurroundDownmixProcessor.softLimit(0.75 + step, 1.0) - 0.75).isWithin(1e-9).of(step)
        assertThat(SurroundDownmixProcessor.softLimit(-1.5, 1.0))
            .isEqualTo(-SurroundDownmixProcessor.softLimit(1.5, 1.0))
    }

    private fun assertScaled71(actual: List<Float>, vararg fronts: Float) {
        assertThat(actual).hasSize(fronts.size)
        fronts.forEachIndexed { i, front -> assertThat(actual[i]).isWithin(1e-6f).of(front / 3.121f) }
    }

    private fun shortBufferOf(vararg samples: Int): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(samples.size * Short.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
        for (sample in samples) {
            buffer.putShort(sample.toShort())
        }
        buffer.flip()
        return buffer
    }

    private fun floatBufferOf(vararg samples: Float): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(samples.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
        for (sample in samples) {
            buffer.putFloat(sample)
        }
        buffer.flip()
        return buffer
    }

    private fun readShorts(buffer: ByteBuffer): List<Int> {
        val duplicate = buffer.duplicate().order(ByteOrder.nativeOrder())
        val samples = mutableListOf<Int>()
        while (duplicate.remaining() >= Short.SIZE_BYTES) {
            samples += duplicate.short.toInt()
        }
        return samples
    }

    private fun readFloats(buffer: ByteBuffer): List<Float> {
        val duplicate = buffer.duplicate().order(ByteOrder.nativeOrder())
        val samples = mutableListOf<Float>()
        while (duplicate.remaining() >= Float.SIZE_BYTES) {
            samples += duplicate.float
        }
        return samples
    }
}
