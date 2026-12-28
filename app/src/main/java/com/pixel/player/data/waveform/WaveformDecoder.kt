package com.pixel.player.data.waveform

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.pixel.player.data.media.AudioWindow
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import timber.log.Timber

/**
 * Decodes a whole audio file with MediaExtractor + MediaCodec and reduces it to a [Waveform].
 * Blocking and CPU heavy: call it on a background dispatcher. Checks for cancellation between codec
 * buffers, so cancelling the calling coroutine stops the decode within a few milliseconds.
 */
@Singleton
class WaveformDecoder @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /** With a [window], only that part of the file is decoded and drawn. */
    suspend fun decode(
        uri: Uri,
        window: AudioWindow? = null,
        bucketCount: Int = Waveform.DEFAULT_BUCKET_COUNT
    ): Waveform? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(trackIndex)
            if (window != null) {
                extractor.seekTo(window.startMs * 1_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            val sampleRate = inputFormat.getIntegerOrNull(MediaFormat.KEY_SAMPLE_RATE) ?: return null

            val decoder = MediaCodec.createDecoderByType(mime).also { codec = it }
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            // 20 ms chunks: fine enough for any bucket count we draw, small enough for hour-long files.
            val accumulator = WaveformAccumulator(chunkFrames = max(1, sampleRate / 50))
            val pcm = PcmReader(
                channelCount = inputFormat.getIntegerOrNull(MediaFormat.KEY_CHANNEL_COUNT) ?: 2,
                encoding = AudioFormat.ENCODING_PCM_16BIT,
                sampleRate = sampleRate
            )
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var stalledOutputPolls = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                // Queue every free input buffer without waiting, then wait only for output: blocking
                // on both sides made the loop sleep through most of the decode.
                while (!inputDone) {
                    val inputIndex = decoder.dequeueInputBuffer(0)
                    if (inputIndex < 0) break
                    val inputBuffer = decoder.getInputBuffer(inputIndex) ?: return null
                    val size = extractor.readSampleData(inputBuffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
                val outputIndex = decoder.dequeueOutputBuffer(info, OUTPUT_TIMEOUT_US)
                when {
                    outputIndex >= 0 -> {
                        stalledOutputPolls = 0
                        if (info.size > 0) {
                            decoder.getOutputBuffer(outputIndex)?.let { buffer ->
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                if (window != null) pcm.cut(buffer, info.presentationTimeUs, window)
                                pcm.read(buffer, accumulator)
                            }
                        }
                        decoder.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        if (window != null && info.presentationTimeUs >= window.endMs * 1_000L) break
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        stalledOutputPolls = 0
                        val outputFormat = decoder.outputFormat
                        outputFormat.getIntegerOrNull(MediaFormat.KEY_CHANNEL_COUNT)?.let { pcm.channelCount = it }
                        outputFormat.getIntegerOrNull(MediaFormat.KEY_PCM_ENCODING)?.let { pcm.encoding = it }
                        outputFormat.getIntegerOrNull(MediaFormat.KEY_SAMPLE_RATE)?.let { pcm.sampleRate = it }
                    }
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                        stalledOutputPolls++
                        if (stalledOutputPolls >= MAX_STALLED_OUTPUT_POLLS) {
                            Timber.w("Waveform decoder stalled waiting for EOS on %s", uri)
                            return null
                        }
                    }
                }
            }
            return accumulator.finish(bucketCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Unsupported codec, unreadable or corrupt file: the seek bar falls back to the wavy style.
            Timber.w(e, "Waveform decode failed for %s", uri)
            return null
        } finally {
            codec?.let { decoder ->
                runCatching { decoder.stop() }
                decoder.release()
            }
            extractor.release()
        }
    }

    private fun MediaFormat.getIntegerOrNull(key: String): Int? =
        if (containsKey(key)) getInteger(key) else null

    /** Turns interleaved PCM into one amplitude (loudest channel, 0..1) per frame. */
    private class PcmReader(var channelCount: Int, var encoding: Int, var sampleRate: Int) {
        private var shorts = ShortArray(0)
        private var floats = FloatArray(0)

        /** Narrows [buffer], which starts at [startUs] of the file, to its frames inside [window]. */
        fun cut(buffer: ByteBuffer, startUs: Long, window: AudioWindow) {
            val sampleBytes = when (encoding) {
                AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                AudioFormat.ENCODING_PCM_8BIT -> 1
                else -> 2
            }
            val frameBytes = sampleBytes * channelCount.coerceAtLeast(1)
            val frames = window.framesIn(startUs, buffer.remaining() / frameBytes, sampleRate)
            val start = buffer.position()
            buffer.limit(start + (frames.last + 1) * frameBytes)
            buffer.position(start + frames.first * frameBytes)
        }

        fun read(buffer: ByteBuffer, accumulator: WaveformAccumulator) {
            val channels = channelCount.coerceAtLeast(1)
            buffer.order(ByteOrder.nativeOrder())
            when (encoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> {
                    val view = buffer.asFloatBuffer()
                    val count = view.remaining()
                    if (floats.size < count) floats = FloatArray(count)
                    view.get(floats, 0, count)
                    var index = 0
                    while (index + channels <= count) {
                        var frame = 0f
                        for (c in 0 until channels) {
                            val sample = floats[index + c]
                            if (sample.isFinite()) frame = max(frame, abs(sample))
                        }
                        accumulator.add(frame.coerceAtMost(1f))
                        index += channels
                    }
                }
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                    val frameBytes = 3 * channels
                    while (buffer.remaining() >= frameBytes) {
                        var frame = 0
                        for (c in 0 until channels) {
                            val b0 = buffer.get().toInt() and 0xFF
                            val b1 = buffer.get().toInt() and 0xFF
                            val b2 = buffer.get().toInt()
                            frame = max(frame, abs((b2 shl 16) or (b1 shl 8) or b0))
                        }
                        accumulator.add(frame / 8_388_608f)
                    }
                }
                AudioFormat.ENCODING_PCM_32BIT -> {
                    val view = buffer.asIntBuffer()
                    while (view.remaining() >= channels) {
                        var frame = 0L
                        for (c in 0 until channels) frame = max(frame, abs(view.get().toLong()))
                        accumulator.add(frame / 2_147_483_648f)
                    }
                }
                AudioFormat.ENCODING_PCM_8BIT -> {
                    while (buffer.remaining() >= channels) {
                        var frame = 0
                        for (c in 0 until channels) frame = max(frame, abs((buffer.get().toInt() and 0xFF) - 128))
                        accumulator.add(frame / 128f)
                    }
                }
                else -> {
                    val view = buffer.asShortBuffer()
                    val count = view.remaining()
                    if (shorts.size < count) shorts = ShortArray(count)
                    view.get(shorts, 0, count)
                    var index = 0
                    while (index + channels <= count) {
                        var frame = 0
                        for (c in 0 until channels) frame = max(frame, abs(shorts[index + c].toInt()))
                        accumulator.add(frame / 32_768f)
                        index += channels
                    }
                }
            }
        }
    }

    private companion object {
        const val OUTPUT_TIMEOUT_US = 5_000L
        const val MAX_STALLED_OUTPUT_POLLS = 400
    }
}
