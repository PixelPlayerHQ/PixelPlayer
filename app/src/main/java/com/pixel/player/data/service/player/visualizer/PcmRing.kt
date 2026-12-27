package com.pixel.player.data.service.player.visualizer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/**
 * The last PCM of one player, with the presentation time of every buffer. One thread writes and
 * one reads, without locks: the writer copies bytes and publishes counters, everything else
 * (finding the heard moment, converting, mixing to mono) is the reader's work.
 *
 * The reader notices when it was overtaken and returns nothing. In the worst case it shows one
 * wrong frame, which is no reason to make the audio thread wait.
 */
@OptIn(UnstableApi::class)
internal class PcmRing(byteCapacity: Int = BYTE_CAPACITY, private val blockCapacity: Int = BLOCK_CAPACITY) {

    private val bytes = ByteArray(byteCapacity)
    private val mask = byteCapacity - 1L

    // One entry per written buffer. A segment is a stretch without a flush or a format change.
    private val starts = LongArray(blockCapacity)
    private val lengths = IntArray(blockCapacity)
    private val timesUs = LongArray(blockCapacity)
    private val segments = LongArray(blockCapacity)
    private val rates = IntArray(blockCapacity)
    private val channels = IntArray(blockCapacity)
    private val encodings = IntArray(blockCapacity)

    // Writer only.
    private var writtenBytes = 0L
    private var segmentStart = 0L
    private var segmentRate = 0
    private var segmentChannels = 0
    private var segmentEncoding = C.ENCODING_INVALID

    /** Bytes up to here are written or being written, so older ones than the capacity are gone. */
    @Volatile
    private var claimedBytes = 0L

    @Volatile
    private var blocksWritten = 0L

    /** Blocks before this one were thrown away by a seek. */
    @Volatile
    private var firstBlock = 0L

    init {
        require(byteCapacity > 0 && byteCapacity and (byteCapacity - 1) == 0) { "Not a power of two: $byteCapacity" }
    }

    /** Copies what remains in [source], which is left as it was. */
    fun write(source: ByteBuffer, timeUs: Long, sampleRate: Int, channelCount: Int, encoding: Int) {
        val frameBytes = bytesPerSample(encoding) * channelCount
        if (frameBytes <= 0 || sampleRate <= 0) return
        val length = source.remaining() - source.remaining() % frameBytes
        if (length <= 0 || length > bytes.size) return

        if (sampleRate != segmentRate || channelCount != segmentChannels || encoding != segmentEncoding) {
            segmentStart = writtenBytes
            segmentRate = sampleRate
            segmentChannels = channelCount
            segmentEncoding = encoding
        }

        claimedBytes = writtenBytes + length
        val position = source.position()
        val offset = (writtenBytes and mask).toInt()
        val untilEnd = minOf(length, bytes.size - offset)
        source.get(bytes, offset, untilEnd)
        if (length > untilEnd) source.get(bytes, 0, length - untilEnd)
        source.position(position)

        val block = blocksWritten
        val slot = (block % blockCapacity).toInt()
        starts[slot] = writtenBytes
        lengths[slot] = length
        timesUs[slot] = timeUs
        segments[slot] = segmentStart
        rates[slot] = sampleRate
        channels[slot] = channelCount
        encodings[slot] = encoding
        writtenBytes += length
        blocksWritten = block + 1
    }

    /** After a seek the times start over; called on the writer's thread. */
    fun flush() {
        firstBlock = blocksWritten
        segmentStart = writtenBytes
    }

    /**
     * Fills [out] with mono samples centered on [centerUs] and returns their sample rate, or 0 if
     * there is no audio for that moment. Rates above [MAX_RATE] are averaged down to below it.
     * Where the segment starts or ends too close, the window moves or begins with silence.
     */
    fun read(centerUs: Long, out: FloatArray): Int {
        val written = blocksWritten
        val oldest = maxOf(firstBlock, written - blockCapacity + 1)
        if (written <= oldest) return 0
        var block = written - 1
        while (block > oldest && timesUs[slotOf(block)] > centerUs) block--
        val slot = slotOf(block)
        val sinceStartUs = centerUs - timesUs[slot]
        if (sinceStartUs < 0) return 0

        val rate = rates[slot]
        val channelCount = channels[slot]
        val encoding = encodings[slot]
        val sampleBytes = bytesPerSample(encoding)
        val frameBytes = sampleBytes * channelCount
        if (frameBytes <= 0 || rate <= 0) return 0
        val blockFrames = (lengths[slot] / frameBytes).toLong()
        val frame = sinceStartUs * rate / C.MICROS_PER_SECOND
        if (frame - blockFrames > rate * MAX_GAP_MS / 1_000) return 0

        val segment = segments[slot]
        var last = written - 1
        while (last > block && segments[slotOf(last)] != segment) last--
        val segmentEnd = starts[slotOf(last)] + lengths[slotOf(last)]

        val step = (rate + MAX_RATE - 1) / MAX_RATE
        val windowFrames = out.size.toLong() * step
        val center = starts[slot] + minOf(frame, blockFrames) * frameBytes
        val end = minOf(center + windowFrames / 2 * frameBytes, segmentEnd)
        var at = end - windowFrames * frameBytes
        val firstByte = maxOf(at, segment)
        if (firstByte < claimedBytes - bytes.size) return 0

        val scale = 1f / (step * channelCount)
        for (i in out.indices) {
            var sum = 0f
            for (n in 0 until step * channelCount) {
                if (at >= firstByte) sum += sample(at, encoding)
                at += sampleBytes
            }
            out[i] = sum * scale
        }
        val overtaken = firstByte < claimedBytes - bytes.size || blocksWritten - block >= blockCapacity
        return if (overtaken) 0 else rate / step
    }

    private fun slotOf(block: Long): Int = (block % blockCapacity).toInt()

    private fun byteAt(index: Long): Int = bytes[(index and mask).toInt()].toInt()

    private fun unsigned(index: Long): Int = byteAt(index) and 0xFF

    private fun sample(at: Long, encoding: Int): Float = when (encoding) {
        C.ENCODING_PCM_8BIT -> (unsigned(at) - 128) / 128f
        C.ENCODING_PCM_16BIT -> (unsigned(at) or (byteAt(at + 1) shl 8)) / 32_768f
        C.ENCODING_PCM_16BIT_BIG_ENDIAN -> (unsigned(at + 1) or (byteAt(at) shl 8)) / 32_768f
        C.ENCODING_PCM_24BIT ->
            (unsigned(at) or (unsigned(at + 1) shl 8) or (byteAt(at + 2) shl 16)) / 8_388_608f
        C.ENCODING_PCM_24BIT_BIG_ENDIAN ->
            (unsigned(at + 2) or (unsigned(at + 1) shl 8) or (byteAt(at) shl 16)) / 8_388_608f
        C.ENCODING_PCM_32BIT -> int32(at) / 2_147_483_648f
        C.ENCODING_PCM_32BIT_BIG_ENDIAN -> Integer.reverseBytes(int32(at)) / 2_147_483_648f
        C.ENCODING_PCM_FLOAT -> finite(Float.fromBits(int32(at)))
        C.ENCODING_PCM_DOUBLE -> finite(
            Double.fromBits((int32(at).toLong() and 0xFFFF_FFFFL) or (int32(at + 4).toLong() shl 32)).toFloat()
        )
        else -> 0f
    }

    private fun int32(at: Long): Int =
        unsigned(at) or (unsigned(at + 1) shl 8) or (unsigned(at + 2) shl 16) or (byteAt(at + 3) shl 24)

    /** A broken file may hold NaN or absurd values, which would stay in the smoothing for good. */
    private fun finite(sample: Float): Float = if (sample >= -4f && sample <= 4f) sample else 0f

    companion object {
        /** 1.3 seconds of the largest stereo format, 192 kHz float; far more of the usual ones. */
        private const val BYTE_CAPACITY = 1 shl 21
        private const val BLOCK_CAPACITY = 1_024
        const val MAX_RATE = 50_000
        /** Longer without new audio than this, and the music has stopped. */
        private const val MAX_GAP_MS = 100L

        fun bytesPerSample(encoding: Int): Int = when (encoding) {
            C.ENCODING_PCM_8BIT -> 1
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 2
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 4
            C.ENCODING_PCM_DOUBLE -> 8
            else -> 0
        }
    }
}
