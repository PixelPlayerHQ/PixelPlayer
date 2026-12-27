package com.pixel.player.data.service.player.visualizer

import androidx.media3.common.C
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Test

class PcmRingTest {

    private val window = FloatArray(8)

    @Test
    fun theWindowIsCenteredOnTheRequestedMoment() {
        val ring = PcmRing(byteCapacity = 1 shl 12)
        // At 1 kHz every sample is one millisecond, so sample n holds the value n.
        ring.writeRamp(first = 0, count = 100, timeUs = 0)
        ring.writeRamp(first = 100, count = 100, timeUs = 100_000)

        assertThat(ring.read(centerUs = 100_000, window)).isEqualTo(RATE)
        assertThat(window.steps()).isEqualTo((96..103).toList())
    }

    @Test
    fun audioThatIsNotHeardYetIsNotShown() {
        val ring = PcmRing(byteCapacity = 1 shl 12)
        ring.writeRamp(first = 0, count = 100, timeUs = 500_000)

        assertThat(ring.read(centerUs = 499_000, window)).isEqualTo(0)
        assertThat(ring.read(centerUs = 550_000, window)).isEqualTo(RATE)
    }

    @Test
    fun theWindowSurvivesTheEndOfTheBuffer() {
        val ring = PcmRing(byteCapacity = 256)
        repeat(20) { ring.writeRamp(first = it * 30, count = 30, timeUs = it * 30_000L) }

        assertThat(ring.read(centerUs = 540_000, window)).isEqualTo(RATE)
        assertThat(window.steps()).isEqualTo((536..543).toList())
    }

    @Test
    fun overwrittenAudioIsNotRead() {
        val ring = PcmRing(byteCapacity = 256)
        repeat(20) { ring.writeRamp(first = it * 30, count = 30, timeUs = it * 30_000L) }

        assertThat(ring.read(centerUs = 100_000, window)).isEqualTo(0)
    }

    @Test
    fun aSeekDropsWhatWasWrittenBefore() {
        val ring = PcmRing(byteCapacity = 1 shl 12)
        ring.writeRamp(first = 0, count = 100, timeUs = 0)
        ring.flush()
        assertThat(ring.read(centerUs = 50_000, window)).isEqualTo(0)

        ring.writeRamp(first = 500, count = 100, timeUs = 20_000)
        assertThat(ring.read(centerUs = 20_000, window)).isEqualTo(RATE)
        // Nothing of the old position in front of the new one.
        assertThat(window.steps()).isEqualTo(listOf(0, 0, 0, 0, 500, 501, 502, 503))
    }

    @Test
    fun aStoppedStreamGoesSilentInsteadOfFreezing() {
        val ring = PcmRing(byteCapacity = 1 shl 12)
        ring.writeRamp(first = 0, count = 100, timeUs = 0)

        assertThat(ring.read(centerUs = 150_000, window)).isEqualTo(RATE)
        assertThat(ring.read(centerUs = 300_000, window)).isEqualTo(0)
    }

    @Test
    fun formatsAreMixedToMonoAndHighRatesReduced() {
        val ring = PcmRing(byteCapacity = 1 shl 16)
        val stereo = ByteBuffer.allocateDirect(1_000 * 2 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(1_000) { stereo.putFloat(0.75f).putFloat(0.25f) }
        stereo.flip()

        ring.write(stereo, 0, 96_000, 2, C.ENCODING_PCM_FLOAT)

        assertThat(stereo.remaining()).isEqualTo(8_000)
        assertThat(ring.read(centerUs = 5_000, window)).isEqualTo(48_000)
        window.forEach { assertThat(it).isWithin(1e-6f).of(0.5f) }
    }

    @Test
    fun signedAndPackedSamplesKeepTheirSign() {
        val bytes24 = byteArrayOf(0, 0, 0xC0.toByte()) // -0.5 in 24 bit little endian
        val source = ByteBuffer.allocateDirect(3 * 64).order(ByteOrder.LITTLE_ENDIAN)
        repeat(64) { source.put(bytes24) }
        source.flip()
        val ring = PcmRing(byteCapacity = 1 shl 12)

        ring.write(source, 0, RATE, 1, C.ENCODING_PCM_24BIT)

        assertThat(ring.read(centerUs = 32_000, window)).isEqualTo(RATE)
        window.forEach { assertThat(it).isWithin(1e-6f).of(-0.5f) }
    }

    private fun PcmRing.writeRamp(first: Int, count: Int, timeUs: Long) {
        val buffer = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) buffer.putShort((first + i).toShort())
        buffer.flip()
        write(buffer, timeUs, RATE, 1, C.ENCODING_PCM_16BIT)
    }

    private fun FloatArray.steps(): List<Int> = map { Math.round(it * 32_768f) }

    private companion object {
        const val RATE = 1_000
    }
}
