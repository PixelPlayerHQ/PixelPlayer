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

    suspend fun analyze(path: String): LoudnessMeasurement? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(path)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(trackIndex)
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            // Float keeps hi-res sources exact; decoders that ignore the request return 16-bit.
            inputFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)

            val decoder = MediaCodec.createDecoderByType(mime).also { codec = it }
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            var meter: LoudnessMeter? = null
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var channels = 0
            var scratch = FloatArray(0)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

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
                        val format = decoder.outputFormat
                        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        if (encoding != AudioFormat.ENCODING_PCM_16BIT && encoding != AudioFormat.ENCODING_PCM_FLOAT) {
                            Timber.tag(TAG).d("Unsupported PCM encoding %d for %s", encoding, path)
                            return null
                        }
                        meter = LoudnessMeter(rate, channels)
                    }
                    outIndex >= 0 -> {
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        val activeMeter = meter
                        if (info.size > 0 && activeMeter == null) {
                            // Some decoders never announce a format change; read it now.
                            val format = decoder.outputFormat
                            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            } else {
                                AudioFormat.ENCODING_PCM_16BIT
                            }
                            meter = LoudnessMeter(format.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels)
                        }
                        val target = meter
                        if (info.size > 0 && target != null) {
                            val buffer = decoder.getOutputBuffer(outIndex)
                            if (buffer != null) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                buffer.order(ByteOrder.nativeOrder())
                                val sampleCount = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    info.size / 4
                                } else {
                                    info.size / 2
                                }
                                if (scratch.size < sampleCount) scratch = FloatArray(sampleCount)
                                if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    buffer.asFloatBuffer().get(scratch, 0, sampleCount)
                                } else {
                                    val shorts = buffer.asShortBuffer()
                                    for (i in 0 until sampleCount) scratch[i] = shorts.get(i) / 32768f
                                }
                                target.addInterleaved(scratch, sampleCount / channels)
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                    }
                }
            }
            return meter?.result()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.tag(TAG).w(e, "Loudness analysis failed for %s", path)
            return null
        } finally {
            codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
            extractor.release()
        }
    }

    private companion object {
        const val TAG = "LoudnessAnalyzer"
        const val DEQUEUE_TIMEOUT_US = 10_000L
    }
}
