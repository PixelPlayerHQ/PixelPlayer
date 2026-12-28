package com.pixel.player.data.loudness

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.pixel.player.data.media.AudioWindow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import timber.log.Timber
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

/** What decoding a file for its loudness led to. */
sealed interface LoudnessAnalysis {
    data class Measured(val loudness: LoudnessMeasurement) : LoudnessAnalysis

    /** Another try would end the same: no audio track, a sample format nothing reads, or silence. */
    data object Unmeasurable : LoudnessAnalysis

    /** Reading or decoding failed, which may work another time. */
    data object Failed : LoudnessAnalysis
}

/**
 * Decodes an audio file with the platform codecs and measures its integrated loudness.
 * Runs on the caller's thread; meant for a background worker.
 */
@Singleton
class LoudnessAnalyzer @Inject constructor() {

    private data class MeterConfig(
        val meters: LoudnessWindows,
        val channels: Int,
        val encoding: Int,
    )

    suspend fun analyze(path: String): LoudnessAnalysis = analyze(path, listOf(null)).single()

    /**
     * Measures every one of [windows] in a single pass over the file, and returns their results in
     * the same order. A null window is the whole file.
     */
    suspend fun analyze(path: String, windows: List<AudioWindow?>): List<LoudnessAnalysis> {
        fun all(analysis: LoudnessAnalysis) = List(windows.size) { analysis }
        if (windows.isEmpty()) return emptyList()
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(path)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return all(LoudnessAnalysis.Unmeasurable)
            extractor.selectTrack(trackIndex)
            LoudnessWindows.startUs(windows)?.let { extractor.seekTo(it, MediaExtractor.SEEK_TO_PREVIOUS_SYNC) }
            val trackFormat = extractor.getTrackFormat(trackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return all(LoudnessAnalysis.Unmeasurable)
            // Formats the extractor decodes itself (WAV, FLAC) only say here how their samples are stored.
            val defaultEncoding = trackFormat.pcmEncoding ?: AudioFormat.ENCODING_PCM_16BIT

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
                        val buffer = decoder.getInputBuffer(inIndex) ?: return all(LoudnessAnalysis.Failed)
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
                        config = createMeterConfig(decoder.outputFormat, defaultEncoding, path, windows)
                            ?: return all(LoudnessAnalysis.Unmeasurable)
                    }
                    outIndex >= 0 -> {
                        stalledOutputPolls = 0
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        if (info.size > 0 && config == null) {
                            // Some decoders never announce a format change; validate and read now.
                            config = createMeterConfig(decoder.outputFormat, defaultEncoding, path, windows) ?: run {
                                decoder.releaseOutputBuffer(outIndex, false)
                                return all(LoudnessAnalysis.Unmeasurable)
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
                                active.meters.add(scratch, sampleCount / active.channels, info.presentationTimeUs)
                            }
                            if (active.meters.isPast(info.presentationTimeUs)) outputDone = true
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                    }
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                        stalledOutputPolls++
                        if (stalledOutputPolls >= MAX_STALLED_OUTPUT_POLLS) {
                            Timber.tag(TAG).w("Loudness decoder stalled waiting for EOS on %s", path)
                            return all(LoudnessAnalysis.Failed)
                        }
                    }
                }
            }
            // Nothing at all came out of the decoder.
            val results = config?.meters?.results() ?: return all(LoudnessAnalysis.Failed)
            if (LoudnessAnalysis.Failed in results) {
                Timber.tag(TAG).w("Decoder returned broken samples for %s", path)
            }
            return results
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.tag(TAG).w(e, "Loudness analysis failed for %s", path)
            return all(LoudnessAnalysis.Failed)
        } finally {
            codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
            extractor.release()
        }
    }

    /**
     * Requests float PCM so hi-res sources stay exact, falling back to default 16-bit PCM on OEM
     * decoders that reject [MediaFormat.KEY_PCM_ENCODING] during configure. The raw decoder must
     * keep the track's own encoding: it passes samples through and would only relabel them.
     */
    private fun configureDecoder(mime: String, extractor: MediaExtractor, trackIndex: Int): MediaCodec {
        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            return MediaCodec.createDecoderByType(mime).configuredOrReleased(extractor.getTrackFormat(trackIndex))
        }
        val floatFormat = extractor.getTrackFormat(trackIndex).apply {
            setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
        }
        val first = MediaCodec.createDecoderByType(mime)
        return try {
            first.configuredOrReleased(floatFormat)
        } catch (e: Exception) {
            Timber.tag(TAG).d(e, "Float PCM configure rejected for %s; retrying with default PCM", mime)
            MediaCodec.createDecoderByType(mime).configuredOrReleased(extractor.getTrackFormat(trackIndex))
        }
    }

    private fun MediaCodec.configuredOrReleased(format: MediaFormat): MediaCodec = try {
        configure(format, null, null, 0)
        this
    } catch (e: Exception) {
        release()
        throw e
    }

    private val MediaFormat.pcmEncoding: Int?
        get() = if (containsKey(MediaFormat.KEY_PCM_ENCODING)) getInteger(MediaFormat.KEY_PCM_ENCODING) else null

    private fun createMeterConfig(
        format: MediaFormat,
        defaultEncoding: Int,
        path: String,
        windows: List<AudioWindow?>,
    ): MeterConfig? {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val encoding = format.pcmEncoding ?: defaultEncoding
        if (!isSupportedPcmEncoding(encoding) || rate <= 0 || channels <= 0) {
            Timber.tag(TAG).d("Unsupported PCM format (encoding=%d, rate=%d, ch=%d) for %s", encoding, rate, channels, path)
            return null
        }
        return MeterConfig(LoudnessWindows(windows, rate, channels), channels, encoding)
    }

    internal companion object {
        const val TAG = "LoudnessAnalyzer"
        const val DEQUEUE_TIMEOUT_US = 10_000L
        const val MAX_STALLED_OUTPUT_POLLS = 200

        fun isSupportedPcmEncoding(encoding: Int): Boolean =
            encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT
    }
}
