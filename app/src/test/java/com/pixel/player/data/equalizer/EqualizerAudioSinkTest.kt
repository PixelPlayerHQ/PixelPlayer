package com.pixel.player.data.equalizer

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.SurroundDownmixLevel
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class EqualizerAudioSinkTest {

    private val forwarded = mutableListOf<ByteBuffer>()
    private val delegate = mockk<AudioSink>(relaxed = true)
    private val settings = MutableStateFlow(AudioEffectsSettings())
    private val sink = EqualizerAudioSink(delegate, settings)

    @Test
    fun neutralSettings_forwardTheDecoderBufferItself() {
        acceptEveryBuffer()
        sink.configure(pcmFormat(C.ENCODING_PCM_16BIT), 0, null)
        val input = pcm16(1_000, -1_000)

        assertThat(sink.handleBuffer(input, 0, 1)).isTrue()

        assertThat(forwarded.single()).isSameInstanceAs(input)
    }

    @Test
    fun activeEffects_forwardAProcessedCopyAndConsumeTheInput() {
        acceptEveryBuffer()
        settings.value = AudioEffectsSettings(equalizerEnabled = true, bandLevelsDb = List(10) { -15 })
        sink.configure(pcmFormat(C.ENCODING_PCM_16BIT), 0, null)
        val input = pcm16(*ShortArray(512) { 10_000 })

        assertThat(sink.handleBuffer(input, 0, 1)).isTrue()

        assertThat(forwarded.single()).isNotSameInstanceAs(input)
        assertThat(forwarded.single().remaining()).isEqualTo(512 * 2)
        assertThat(input.hasRemaining()).isFalse()
    }

    @Test
    fun reusedOutputBuffer_acceptsAnInputLargerThanThePreviousOne() {
        acceptEveryBuffer()
        settings.value = AudioEffectsSettings(loudnessEnabled = true, loudnessGainMb = 600)
        sink.configure(pcmFormat(C.ENCODING_PCM_16BIT), 0, null)

        for (frames in listOf(512, 4, 64)) {
            assertThat(sink.handleBuffer(pcm16(*ShortArray(frames * 2) { 100 }), 0, 1)).isTrue()
            assertThat(forwarded.last().remaining()).isEqualTo(frames * 2 * 2)
        }
    }

    @Test
    fun rejectedBuffer_isRetriedWithTheSameProcessedCopy() {
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            forwarded += firstArg<ByteBuffer>()
            forwarded.size > 1
        }
        settings.value = AudioEffectsSettings(loudnessEnabled = true, loudnessGainMb = 600)
        sink.configure(pcmFormat(C.ENCODING_PCM_16BIT), 0, null)
        val input = pcm16(100, 200, 300, 400)

        assertThat(sink.handleBuffer(input, 0, 1)).isFalse()
        val firstAttempt = bytesOf(forwarded[0])
        assertThat(sink.handleBuffer(input, 0, 1)).isTrue()

        assertThat(forwarded[1]).isSameInstanceAs(forwarded[0])
        assertThat(bytesOf(forwarded[1])).isEqualTo(firstAttempt)
    }

    @Test
    fun encodedInput_isNeverTouched() {
        acceptEveryBuffer()
        settings.value = AudioEffectsSettings(loudnessEnabled = true, loudnessGainMb = 1000)
        sink.configure(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setChannelCount(2).setSampleRate(48_000).build(), 0, null)
        val input = ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4))

        sink.handleBuffer(input, 0, 1)

        assertThat(forwarded.single()).isSameInstanceAs(input)
    }

    @Test
    fun everyPcmEncoding_roundTripsBitExactlyWhenTheSignalIsUnchanged() {
        acceptEveryBuffer()
        // Widening leaves mono (L == R) content alone, so the active chain must reproduce it exactly.
        settings.value = AudioEffectsSettings(virtualizerEnabled = true, virtualizerStrength = 1000)
        val encodings = listOf(
            C.ENCODING_PCM_8BIT,
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_16BIT_BIG_ENDIAN,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN,
            C.ENCODING_PCM_FLOAT,
            C.ENCODING_PCM_DOUBLE,
        )
        for (encoding in encodings) {
            forwarded.clear()
            sink.configure(pcmFormat(encoding), 0, null)
            val bytes = monoStereoFrames(encoding)

            sink.handleBuffer(ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder()), 0, 1)

            assertThat(bytesOf(forwarded.single())).isEqualTo(bytes)
        }
    }

    @Test
    fun bigEndianInput_isForwardedMarkedLittleEndianLikeSinksRequire() {
        acceptEveryBuffer()
        settings.value = AudioEffectsSettings(virtualizerEnabled = true, virtualizerStrength = 1000)
        val encodings = listOf(
            C.ENCODING_PCM_16BIT_BIG_ENDIAN,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN,
        )
        for (encoding in encodings) {
            sink.configure(pcmFormat(encoding), 0, null)
            val bytes = monoStereoFrames(encoding)

            // The second buffer reuses the first one's storage.
            repeat(2) {
                forwarded.clear()
                sink.handleBuffer(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN), 0, 1)

                assertThat(forwarded.single().order()).isEqualTo(ByteOrder.LITTLE_ENDIAN)
                assertThat(bytesOf(forwarded.single())).isEqualTo(bytes)
            }
        }
    }

    @Test
    fun nonFiniteSamples_doNotMuteTheirChannelAfterwards() {
        acceptEveryBuffer()
        settings.value = AudioEffectsSettings(equalizerEnabled = true, bandLevelsDb = List(10) { -3 })
        for (encoding in listOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_DOUBLE)) {
            for (broken in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
                sink.flush()
                sink.configure(pcmFormat(encoding), 0, null)

                sink.handleBuffer(floatingPcm(encoding, listOf(0.1, 0.1, broken, 0.1, 0.1, 0.1)), 0, 1)
                sink.handleBuffer(floatingPcm(encoding, stereoSine(frames = 8_192)), 0, 1)

                val output = readFloatingPcm(encoding, forwarded.last())
                assertThat(output.all { it.isFinite() }).isTrue()
                val settled = output.takeLast(256)
                assertThat(settled.maxOf { abs(it) }).isGreaterThan(0.1)
                // Only the left channel was broken; by now it plays the same as the right one again.
                for (i in settled.indices step 2) assertThat(settled[i]).isWithin(1e-3).of(settled[i + 1])
            }
        }
    }

    @Test
    fun surroundDownmix_happensBeforeTheStereoEffects() {
        acceptEveryBuffer()
        settings.value = AudioEffectsSettings(crossfeedEnabled = true, crossfeedLevel = CrossfeedLevel.STRONG)
        val downmixing = EqualizerAudioSink(delegate, settings, downmixSurround = true)
        downmixing.configure(pcmFormat(C.ENCODING_PCM_16BIT, channels = 6), 0, null)
        verify { delegate.configure(match { it.channelCount == 2 }, 0, null) }
        val frames = 4_800
        val frontLeftOnly = ShortArray(frames * 6) { i ->
            if (i % 6 == 0) (10_000 * sin(2 * PI * 100 * (i / 6) / 48_000)).roundToInt().toShort() else 0
        }

        downmixing.handleBuffer(pcm16(*frontLeftOnly), 0, 1)

        val output = shortsOf(forwarded.single())
        assertThat(output).hasLength(frames * 2)
        // Only crossfeed can bring the front left channel to the right ear.
        assertThat(output.filterIndexed { i, _ -> i % 2 == 1 }.maxOf { abs(it.toInt()) }).isGreaterThan(500)
    }

    @Test
    fun surroundDownmix_followsTheDecodersChannelOrder() {
        acceptEveryBuffer()
        val downmixing = EqualizerAudioSink(delegate, settings, downmixSurround = true)
        val androidOrder = pcm16(1_000, 2_000, 3_000, 4_000, 5_000, 6_000)
        // Vorbis: left, centre, right, surround left, surround right, bass.
        val vorbisOrder = pcm16(1_000, 3_000, 2_000, 5_000, 6_000, 4_000)

        downmixing.configure(pcmFormat(C.ENCODING_PCM_16BIT, channels = 6), 0, null)
        downmixing.handleBuffer(androidOrder, 0, 1)
        val expected = shortsOf(forwarded.last())
        downmixing.configure(pcmFormat(C.ENCODING_PCM_16BIT, channels = 6), 0, intArrayOf(0, 2, 1, 5, 3, 4))
        downmixing.handleBuffer(vorbisOrder, 0, 1)

        assertThat(expected).hasLength(2)
        assertThat(shortsOf(forwarded.last())).isEqualTo(expected)
    }

    @Test
    fun surroundDownmix_followsTheLevelWhilePlaying() {
        acceptEveryBuffer()
        var level = SurroundDownmixLevel.CLIP_SAFE
        val downmixing = EqualizerAudioSink(delegate, settings, downmixSurround = true, downmixLevel = { level })
        downmixing.configure(pcmFormat(C.ENCODING_PCM_16BIT, channels = 6), 0, null)

        downmixing.handleBuffer(pcm16(1_000, 2_000, 0, 0, 0, 0), 0, 1)
        assertThat(shortsOf(forwarded.last())).isEqualTo(shortArrayOf(414, 829))
        level = SurroundDownmixLevel.FULL
        downmixing.handleBuffer(pcm16(1_000, 2_000, 0, 0, 0, 0), 0, 1)
        assertThat(shortsOf(forwarded.last())).isEqualTo(shortArrayOf(1_005, 2_010))
    }

    private fun acceptEveryBuffer() {
        every { delegate.handleBuffer(any(), any(), any()) } answers {
            forwarded += firstArg<ByteBuffer>()
            true
        }
    }

    private fun stereoSine(frames: Int): List<Double> =
        List(frames * 2) { i -> 0.25 * sin(2 * PI * 1_000 * (i / 2) / 48_000) }

    private fun floatingPcm(encoding: Int, samples: List<Double>): ByteBuffer {
        val isFloat = encoding == C.ENCODING_PCM_FLOAT
        return ByteBuffer.allocateDirect(samples.size * if (isFloat) 4 else 8).order(ByteOrder.LITTLE_ENDIAN).apply {
            for (sample in samples) if (isFloat) putFloat(sample.toFloat()) else putDouble(sample)
            flip()
        }
    }

    private fun readFloatingPcm(encoding: Int, buffer: ByteBuffer): List<Double> {
        val pcm = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val isFloat = encoding == C.ENCODING_PCM_FLOAT
        return List(pcm.remaining() / if (isFloat) 4 else 8) { if (isFloat) pcm.getFloat().toDouble() else pcm.getDouble() }
    }

    private fun shortsOf(buffer: ByteBuffer): ShortArray {
        val pcm = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        return ShortArray(pcm.remaining() / 2) { pcm.getShort() }
    }

    private fun pcmFormat(encoding: Int, channels: Int = 2): Format = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setPcmEncoding(encoding)
        .setChannelCount(channels)
        .setSampleRate(48_000)
        .build()

    private fun pcm16(vararg samples: Short): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder()).apply {
            samples.forEach { putShort(it) }
            flip()
        }

    private fun pcm16(vararg samples: Int): ByteBuffer = pcm16(*ShortArray(samples.size) { samples[it].toShort() })

    /** Four stereo frames with identical channels, written raw in [encoding]'s own layout. */
    private fun monoStereoFrames(encoding: Int): ByteArray {
        val frameValues = listOf(0x12, -0x34, 0x56, -0x78)
        val out = java.io.ByteArrayOutputStream()
        for (value in frameValues) repeat(2) {
            val sample: ByteArray = when (encoding) {
                C.ENCODING_PCM_8BIT -> byteArrayOf((value + 128).toByte())
                C.ENCODING_PCM_16BIT -> le(value * 0x101, 2)
                C.ENCODING_PCM_16BIT_BIG_ENDIAN -> le(value * 0x101, 2).reversedArray()
                C.ENCODING_PCM_24BIT -> le(value * 0x10101, 3)
                C.ENCODING_PCM_24BIT_BIG_ENDIAN -> le(value * 0x10101, 3).reversedArray()
                C.ENCODING_PCM_32BIT -> le(value * 0x1010101, 4)
                C.ENCODING_PCM_32BIT_BIG_ENDIAN -> le(value * 0x1010101, 4).reversedArray()
                C.ENCODING_PCM_FLOAT ->
                    ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putFloat(value / 200f).array()
                else -> ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putDouble(value / 200.0).array()
            }
            out.write(sample)
        }
        return out.toByteArray()
    }

    private fun le(value: Int, bytes: Int): ByteArray = ByteArray(bytes) { (value shr (8 * it)).toByte() }

    private fun bytesOf(buffer: ByteBuffer): ByteArray {
        val copy = buffer.duplicate()
        return ByteArray(copy.remaining()).also { copy.get(it) }
    }
}
