package com.lostf1sh.pixelplayeross.data.loudness

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import timber.log.Timber
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decodes an audio file with the platform codecs and measures its integrated loudness.
 * Runs on the caller's thread; meant for a background worker.
 */
@Singleton
class LoudnessAnalyzer @Inject constructor() {

    private data class MeterConfig(
        val meter: LoudnessMeter,
        val channels: Int,
        val encoding: Int,
    )

    suspend fun analyze(path: String): LoudnessMeasurement? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(path)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(trackIndex)
            val baseFormat = extractor.getTrackFormat(trackIndex)
            val mime = baseFormat.getString(MediaFormat.KEY_MIME) ?: return null

            val decoder = configureDecoder(mime, extractor, trackIndex).also { codec = it }
            decoder.start()

            var config: MeterConfig? = null
            var scratch = FloatArray(0)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var stalledOutputPolls = 0

            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex) ?: return null
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        stalledOutputPolls = 0
                        config = createMeterConfig(decoder.outputFormat, path) ?: return null
                    }
                    outIndex >= 0 -> {
                        stalledOutputPolls = 0
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        if (info.size > 0 && config == null) {
                            // Some decoders never announce a format change; validate and read now.
                            config = createMeterConfig(decoder.outputFormat, path) ?: run {
                                decoder.releaseOutputBuffer(outIndex, false)
                                return null
                            }
                        }
                        val active = config
                        if (info.size > 0 && active != null) {
                            val buffer = decoder.getOutputBuffer(outIndex)
                            if (buffer != null) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                buffer.order(ByteOrder.nativeOrder())
                                val sampleCount = if (active.encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    info.size / 4
                                } else {
                                    info.size / 2
                                }
                                if (scratch.size < sampleCount) scratch = FloatArray(sampleCount)
                                if (active.encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    buffer.asFloatBuffer().get(scratch, 0, sampleCount)
                                } else {
                                    val shorts = buffer.asShortBuffer()
                                    for (i in 0 until sampleCount) scratch[i] = shorts.get(i) / 32768f
                                }
                                active.meter.addInterleaved(scratch, sampleCount / active.channels)
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                    }
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                        stalledOutputPolls++
                        if (stalledOutputPolls >= MAX_STALLED_OUTPUT_POLLS) {
                            Timber.tag(TAG).w("Loudness decoder stalled waiting for EOS on %s", path)
                            return null
                        }
                    }
                }
            }
            return config?.meter?.result()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.tag(TAG).w(e, "Loudness analysis failed for %s", path)
            return null
        } finally {
            codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
            extractor.release()
        }
    }

    /**
     * Requests float PCM so hi-res sources stay exact, falling back to default 16-bit PCM on OEM
     * decoders that reject [MediaFormat.KEY_PCM_ENCODING] during configure.
     */
    private fun configureDecoder(mime: String, extractor: MediaExtractor, trackIndex: Int): MediaCodec {
        val floatFormat = extractor.getTrackFormat(trackIndex).apply {
            setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
        }
        val first = MediaCodec.createDecoderByType(mime)
        return try {
            first.configure(floatFormat, null, null, 0)
            first
        } catch (e: Exception) {
            runCatching { first.release() }
            Timber.tag(TAG).d(e, "Float PCM configure rejected for %s; retrying with default PCM", mime)
            MediaCodec.createDecoderByType(mime).apply {
                configure(extractor.getTrackFormat(trackIndex), null, null, 0)
            }
        }
    }

    private fun createMeterConfig(format: MediaFormat, path: String): MeterConfig? {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        if (!isSupportedPcmEncoding(encoding) || rate <= 0 || channels <= 0) {
            Timber.tag(TAG).d("Unsupported PCM format (encoding=%d, rate=%d, ch=%d) for %s", encoding, rate, channels, path)
            return null
        }
        return MeterConfig(LoudnessMeter(rate, channels), channels, encoding)
    }

    internal companion object {
        const val TAG = "LoudnessAnalyzer"
        const val DEQUEUE_TIMEOUT_US = 10_000L
        const val MAX_STALLED_OUTPUT_POLLS = 200

        fun isSupportedPcmEncoding(encoding: Int): Boolean =
            encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT
    }
}
