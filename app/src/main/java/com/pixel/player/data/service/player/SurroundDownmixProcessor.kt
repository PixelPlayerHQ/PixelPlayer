@file:Suppress("DEPRECATION")
package com.pixel.player.data.service.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import com.pixel.player.data.preferences.SurroundDownmixLevel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh
import kotlin.math.withSign

/**
 * An [AudioProcessor] that downmixes 5.1 (6-channel) and 7.1 (8-channel) surround audio
 * to stereo (2-channel) PCM with the ITU-R BS.775 coefficients.
 *
 * Downmix matrix, where `s` is 1 over the sum of the coefficients in the row:
 * ```
 *   L = s·(FL + 0.707·FC + 0.707·SL [+ 0.707·SBL])
 *   R = s·(FR + 0.707·FC + 0.707·SR [+ 0.707·SBR])
 * ```
 * The scale keeps the mix within full scale however loud the channels are, at the price of a
 * lower level than a stereo recording has. The other [SurroundDownmixLevel]s raise the mix, and
 * [softLimit] rounds off the peaks that would then exceed full scale. The LFE channel is left out,
 * as the recommendation allows: it carries effects at +10 dB that stereo speakers cannot play.
 *
 * FFmpeg output channel order assumed:
 * - 5.1: FL, FR, FC, LFE, SL, SR
 * - 7.1: FL, FR, FC, LFE, SL, SR, SBL, SBR
 *
 * This processor is only active for 6-channel or 8-channel 16-bit or float PCM input.
 * All other formats are passed through without modification.
 *
 * @param level how loud the mix is; read for every buffer.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class SurroundDownmixProcessor(
    private val level: () -> SurroundDownmixLevel = { SurroundDownmixLevel.CLIP_SAFE }
) : AudioProcessor {

    companion object {
        /** Centre and surround channels, relative to the front ones: 1/√2. */
        private const val COEFF_SURROUND = 0.707

        private const val SCALE_51 = 1.0 / (1.0 + 2 * COEFF_SURROUND)
        private const val SCALE_71 = 1.0 / (1.0 + 3 * COEFF_SURROUND)

        /** Where [softLimit] starts, relative to full scale. */
        private const val LIMITER_KNEE = 0.75

        /** Largest supported surround layout (7.1). */
        private const val MAX_SUPPORTED_CHANNELS = 8

        // Left channels; the right one follows each of them.
        private const val FRONT = 0
        private const val CENTRE = 2
        private const val SIDE = 4
        private const val BACK = 6

        private val NATURAL_ORDER = IntArray(MAX_SUPPORTED_CHANNELS) { it }

        /** Whether [channelCount] is a layout with a stereo downmix: 5.1 or 7.1. */
        fun canDownmix(channelCount: Int): Boolean = channelCount == 6 || channelCount == 8

        /**
         * Applies the same matrix to [frames] interleaved frames of [samples] in place, leaving
         * stereo frames at the start of the array.
         *
         * @param channelCount samples per input frame.
         * @param layout position of each channel, in the order above, inside an input frame.
         * @param level how loud the mix is, for samples whose full scale is 1.
         */
        fun downmixToStereo(
            samples: DoubleArray,
            frames: Int,
            channelCount: Int,
            layout: IntArray,
            level: SurroundDownmixLevel = SurroundDownmixLevel.CLIP_SAFE,
        ) = downmix(
            samples,
            frames,
            channelCount,
            layout,
            hasBackChannels = layout.size == MAX_SUPPORTED_CHANNELS,
            level = level,
            fullScale = 1.0,
        )

        /**
         * Leaves a sample below the knee as it is and bends a louder one towards [fullScale],
         * which it never exceeds. The curve has no step or corner at the knee.
         */
        internal fun softLimit(sample: Double, fullScale: Double): Double {
            val knee = LIMITER_KNEE * fullScale
            val magnitude = abs(sample)
            if (magnitude <= knee) return sample
            val headroom = fullScale - knee
            return (knee + headroom * tanh((magnitude - knee) / headroom)).withSign(sample)
        }

        private fun downmix(
            samples: DoubleArray,
            frames: Int,
            channelCount: Int,
            layout: IntArray,
            hasBackChannels: Boolean,
            level: SurroundDownmixLevel,
            fullScale: Double,
        ) {
            val clipSafeScale = if (hasBackChannels) SCALE_71 else SCALE_51
            val canClip = level != SurroundDownmixLevel.CLIP_SAFE
            val scale = if (canClip) clipSafeScale * level.gain else clipSafeScale
            for (frame in 0 until frames) {
                val o = frame * channelCount
                val centre = samples[o + layout[CENTRE]]
                var leftSurround = samples[o + layout[SIDE]]
                var rightSurround = samples[o + layout[SIDE + 1]]
                if (hasBackChannels) {
                    leftSurround += samples[o + layout[BACK]]
                    rightSurround += samples[o + layout[BACK + 1]]
                }
                val left = samples[o + layout[FRONT]] + COEFF_SURROUND * (centre + leftSurround)
                val right = samples[o + layout[FRONT + 1]] + COEFF_SURROUND * (centre + rightSurround)
                samples[2 * frame] = if (canClip) softLimit(scale * left, fullScale) else scale * left
                samples[2 * frame + 1] = if (canClip) softLimit(scale * right, fullScale) else scale * right
            }
        }
    }

    private var inputFormat: AudioFormat = AudioFormat.NOT_SET
    private var outputFormat: AudioFormat = AudioFormat.NOT_SET
    // Retain storage when getOutput() clears the pending output reference.
    private var reusableBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false
    private val frame = DoubleArray(MAX_SUPPORTED_CHANNELS)

    override fun configure(inputAudioFormat: AudioFormat): AudioFormat {
        val isSupported = canDownmix(inputAudioFormat.channelCount)
                && (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT)

        return if (isSupported) {
            inputFormat = inputAudioFormat
            outputFormat = AudioFormat(
                inputAudioFormat.sampleRate,
                2,
                inputAudioFormat.encoding
            )
            outputFormat
        } else {
            inputFormat = AudioFormat.NOT_SET
            outputFormat = AudioFormat.NOT_SET
            inputAudioFormat
        }
    }

    override fun isActive(): Boolean = outputFormat != AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!isActive()) return

        val channelCount = inputFormat.channelCount
        val isFloat = inputFormat.encoding == C.ENCODING_PCM_FLOAT
        val sampleBytes = if (isFloat) Float.SIZE_BYTES else Short.SIZE_BYTES
        val frameCount = inputBuffer.remaining() / (channelCount * sampleBytes)
        outputBuffer = ensureOutputBuffer(frameCount * 2 * sampleBytes)

        val level = level()
        val fullScale = if (isFloat) 1.0 else Short.MAX_VALUE.toDouble()
        val input = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        repeat(frameCount) {
            for (i in 0 until channelCount) {
                frame[i] = if (isFloat) input.getFloat().toDouble() else input.getShort().toDouble()
            }
            downmix(
                frame,
                frames = 1,
                channelCount,
                NATURAL_ORDER,
                hasBackChannels = channelCount == 8,
                level = level,
                fullScale = fullScale,
            )
            for (i in 0..1) {
                if (isFloat) outputBuffer.putFloat(frame[i].toFloat()) else outputBuffer.putShort(frame[i].roundToInt().toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        outputBuffer.flip()
    }

    private fun ensureOutputBuffer(requiredCapacity: Int): ByteBuffer {
        if (reusableBuffer.capacity() < requiredCapacity) {
            reusableBuffer = ByteBuffer.allocateDirect(requiredCapacity).order(ByteOrder.nativeOrder())
        } else {
            reusableBuffer.clear()
        }
        return reusableBuffer
    }

    override fun getOutput(): ByteBuffer {
        val pending = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return pending
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === AudioProcessor.EMPTY_BUFFER

    override fun queueEndOfStream() { inputEnded = true }

    @Deprecated("Media3 AudioProcessor now prefers flush(StreamMetadata); kept for interface compatibility")
    @Suppress("DEPRECATION")
    override fun flush() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
    }

    override fun reset() {
        flush()
        reusableBuffer = AudioProcessor.EMPTY_BUFFER
        inputFormat = AudioFormat.NOT_SET
        outputFormat = AudioFormat.NOT_SET
    }
}
