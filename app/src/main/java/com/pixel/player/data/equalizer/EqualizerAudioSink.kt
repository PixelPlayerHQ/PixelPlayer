package com.pixel.player.data.equalizer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.pixel.player.data.preferences.SurroundDownmixLevel
import com.pixel.player.data.service.player.SurroundDownmixProcessor
import com.pixel.player.data.service.player.visualizer.PcmTap
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Runs [EqualizerDsp] on decoded PCM before it reaches [sink].
 *
 * Sits in front of the sink rather than in its AudioProcessor chain because DefaultAudioSink skips
 * that chain for hi-res input when float output is on, and converts to 16 bit before it otherwise.
 * Here every PCM encoding is processed at its own precision, in every output mode. While the
 * effects are neutral the decoder's buffer is forwarded as is, so output stays bit-exact.
 * Encoded input (offload, passthrough) is never touched.
 *
 * @param downmixSurround mixes 5.1 and 7.1 down to stereo before the effects, so the stereo-only
 * ones work on them too. [sink] then never sees surround.
 * @param downmixLevel how loud that mix is; read for every buffer.
 * @param visualizerTap gets a copy of the PCM that goes to [sink] while a visualizer is open.
 */
@OptIn(UnstableApi::class)
class EqualizerAudioSink(
    sink: AudioSink,
    private val settings: StateFlow<AudioEffectsSettings>,
    private val downmixSurround: Boolean = false,
    private val downmixLevel: () -> SurroundDownmixLevel = { SurroundDownmixLevel.CLIP_SAFE },
    private val visualizerTap: PcmTap? = null,
) : ForwardingAudioSink(sink) {

    private val dsp = EqualizerDsp()
    private var encoding = C.ENCODING_INVALID // ENCODING_INVALID: pass input through
    private var outputEncoding = C.ENCODING_INVALID
    private var channelCount = 0
    // Where each surround channel sits in a decoded frame; null while the channels are kept.
    private var downmixLayout: IntArray? = null
    private var samples = DoubleArray(0)
    private var processed: ByteBuffer = ByteBuffer.allocateDirect(0)

    // A sink that returns false must be handed the same buffer again, so remember what we sent.
    private var pendingInput: ByteBuffer? = null
    private var pendingForwarded: ByteBuffer? = null

    private companion object {
        // Exact powers of two in IEEE-754: multiplying by the reciprocal is bit-identical to
        // dividing while avoiding multi-cycle floating-point division on every PCM sample.
        const val INV_PCM_8 = 1.0 / 128.0
        const val INV_PCM_16 = 1.0 / 32_768.0
        const val INV_PCM_24 = 1.0 / 8_388_608.0
        const val INV_PCM_32 = 1.0 / 2_147_483_648.0
        const val MAX_FINITE_SAMPLE = Float.MAX_VALUE.toDouble()
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        val isPcm = inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW &&
            bytesPerSample(inputFormat.pcmEncoding) > 0 &&
            inputFormat.channelCount > 0
        encoding = if (isPcm) inputFormat.pcmEncoding else C.ENCODING_INVALID
        // [outputChannels] reorders the channels of decoders that do not use Android's layout.
        val layoutSize = outputChannels?.size ?: inputFormat.channelCount
        val layout = if (isPcm && downmixSurround && SurroundDownmixProcessor.canDownmix(layoutSize)) {
            outputChannels ?: IntArray(layoutSize) { it }
        } else {
            null
        }
        // A mix has values between the steps of 8 bit samples.
        outputEncoding = if (layout != null && encoding == C.ENCODING_PCM_8BIT) C.ENCODING_PCM_16BIT else encoding
        val hasNewChannels = channelCount != inputFormat.channelCount || !(layout contentEquals downmixLayout)
        channelCount = inputFormat.channelCount
        downmixLayout = layout
        if (isPcm) {
            // The first sound of a new player starts with its effects on instead of fading them in.
            dsp.update(settings.value)
            dsp.configure(inputFormat.sampleRate, if (layout != null) 2 else channelCount)
            // Surround and stereo tracks both reach the DSP as stereo, but share no history.
            if (hasNewChannels) dsp.reset()
        }
        visualizerTap?.configure(inputFormat.sampleRate, if (layout != null) 2 else channelCount, outputEncoding)
        if (layout != null) {
            val stereo = inputFormat.buildUpon().setChannelCount(2).setPcmEncoding(outputEncoding).build()
            super.configure(stereo, specifiedBufferSize, null)
        } else {
            super.configure(inputFormat, specifiedBufferSize, outputChannels)
        }
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val forwarded = if (buffer === pendingInput) {
            pendingForwarded!!
        } else {
            prepare(buffer).also { visualizerTap?.write(it, presentationTimeUs) }
        }
        pendingInput = buffer
        pendingForwarded = forwarded
        if (!super.handleBuffer(forwarded, presentationTimeUs, encodedAccessUnitCount)) return false
        pendingInput = null
        pendingForwarded = null
        if (forwarded !== buffer) buffer.position(buffer.limit())
        return true
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val positionUs = super.getCurrentPositionUs(sourceEnded)
        visualizerTap?.onPosition(positionUs)
        return positionUs
    }

    override fun flush() {
        super.flush()
        clearPending()
        visualizerTap?.flush()
    }

    override fun reset() {
        super.reset()
        clearPending()
        visualizerTap?.flush()
    }

    override fun release() {
        super.release()
        visualizerTap?.release()
    }

    private fun clearPending() {
        pendingInput = null
        pendingForwarded = null
        dsp.update(settings.value) // nothing audible is left to glide from
        dsp.reset()
    }

    private fun prepare(input: ByteBuffer): ByteBuffer {
        if (encoding == C.ENCODING_INVALID) return input
        dsp.update(settings.value)
        val layout = downmixLayout
        if (dsp.isBypassed && layout == null) return input

        val remaining = input.remaining()
        val sampleBytes = bytesPerSample(encoding)
        val frames = remaining / (sampleBytes * channelCount)
        val count = frames * channelCount
        val order = if (isBigEndian(encoding)) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        if (processed.capacity() < remaining) processed = ByteBuffer.allocateDirect(remaining)
        processed.order(order)
        processed.clear() // drop the previous buffer's limit before writing past it

        // Fast fused native NEON path: directly transforms stereo PCM16 LE direct buffers in C++
        // without allocating or copying through the Kotlin DoubleArray intermediate buffer.
        val base = input.position()
        val tailStart = count * sampleBytes
        if (encoding == C.ENCODING_PCM_16BIT &&
            layout == null &&
            ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN &&
            dsp.tryProcessPcm16StereoDirect(input, base, processed, frames)
        ) {
            for (i in tailStart until remaining) processed.put(i, input.get(base + i))
            processed.position(0)
            processed.limit(remaining)
            return processed
        }

        if (samples.size < count) samples = DoubleArray(count)

        // Read/write directly without ByteBuffer.duplicate() so the real-time audio thread
        // performs zero wrapper allocations per PCM buffer.
        val prevInputOrder = input.order()
        val restoreInputOrder = prevInputOrder != order
        if (restoreInputOrder) input.order(order)
        val outputBytes = try {
            read(input, base, count)
            if (layout != null) {
                SurroundDownmixProcessor.downmixToStereo(samples, frames, channelCount, layout, downmixLevel())
                dsp.process(samples, frames)
                write(processed, frames * 2)
                frames * 2 * bytesPerSample(outputEncoding)
            } else {
                dsp.process(samples, frames)
                write(processed, count)
                // Decoders emit whole frames; copy a stray tail verbatim rather than dropping it.
                for (i in tailStart until remaining) processed.put(i, input.get(base + i))
                remaining
            }
        } finally {
            if (restoreInputOrder) input.order(prevInputOrder)
        }

        // Sinks only take buffers marked little-endian, whatever the byte order of the samples.
        processed.order(ByteOrder.LITTLE_ENDIAN)
        processed.position(0)
        processed.limit(outputBytes)
        return processed
    }

    /**
     * Silences a sample a broken file stores as NaN, infinity or an absurdly large double. Any of
     * them would stay in the recursive filters and mute the channel until the next seek.
     */
    private fun finite(sample: Double): Double = if (abs(sample) <= MAX_FINITE_SAMPLE) sample else 0.0

    private fun read(source: ByteBuffer, base: Int, count: Int) {
        val s = samples
        when (encoding) {
            C.ENCODING_PCM_8BIT ->
                for (i in 0 until count) s[i] = ((source.get(base + i).toInt() and 0xFF) - 128) * INV_PCM_8
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN ->
                for (i in 0 until count) s[i] = source.getShort(base + (i shl 1)) * INV_PCM_16
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                val bigEndian = isBigEndian(encoding)
                for (i in 0 until count) {
                    val o = base + 3 * i
                    val low = if (bigEndian) source.get(o + 2) else source.get(o)
                    val high = if (bigEndian) source.get(o) else source.get(o + 2)
                    val bits = (high.toInt() shl 16) or
                        ((source.get(o + 1).toInt() and 0xFF) shl 8) or
                        (low.toInt() and 0xFF)
                    s[i] = bits * INV_PCM_24
                }
            }
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN ->
                for (i in 0 until count) s[i] = source.getInt(base + (i shl 2)) * INV_PCM_32
            C.ENCODING_PCM_FLOAT ->
                for (i in 0 until count) s[i] = finite(source.getFloat(base + (i shl 2)).toDouble())
            C.ENCODING_PCM_DOUBLE ->
                for (i in 0 until count) s[i] = finite(source.getDouble(base + (i shl 3)))
        }
    }

    private fun write(target: ByteBuffer, count: Int) {
        val s = samples
        when (outputEncoding) {
            C.ENCODING_PCM_8BIT ->
                for (i in 0 until count) {
                    target.put(i, ((s[i] * 128.0).roundToInt().coerceIn(-128, 127) + 128).toByte())
                }
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN ->
                for (i in 0 until count) {
                    target.putShort(i shl 1, (s[i] * 32_768.0).roundToInt().coerceIn(-32_768, 32_767).toShort())
                }
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                val bigEndian = isBigEndian(outputEncoding)
                for (i in 0 until count) {
                    val bits = (s[i] * 8_388_608.0).roundToInt().coerceIn(-8_388_608, 8_388_607)
                    val o = 3 * i
                    target.put(if (bigEndian) o + 2 else o, bits.toByte())
                    target.put(o + 1, (bits shr 8).toByte())
                    target.put(if (bigEndian) o else o + 2, (bits shr 16).toByte())
                }
            }
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN ->
                for (i in 0 until count) {
                    val bits = (s[i] * 2_147_483_648.0).roundToLong()
                        .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                    target.putInt(i shl 2, bits.toInt())
                }
            C.ENCODING_PCM_FLOAT -> for (i in 0 until count) target.putFloat(i shl 2, s[i].toFloat())
            C.ENCODING_PCM_DOUBLE -> for (i in 0 until count) target.putDouble(i shl 3, s[i])
        }
    }

    private fun isBigEndian(encoding: Int): Boolean =
        encoding == C.ENCODING_PCM_16BIT_BIG_ENDIAN ||
            encoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN ||
            encoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN

    private fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_8BIT -> 1
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 2
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 4
        C.ENCODING_PCM_DOUBLE -> 8
        else -> 0
    }
}
