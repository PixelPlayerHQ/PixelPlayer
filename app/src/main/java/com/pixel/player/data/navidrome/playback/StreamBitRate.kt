package com.pixel.player.data.navidrome.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.MpegAudioUtil
import okio.BufferedSource
import okio.ByteString.Companion.encodeUtf8

/**
 * The bitrate of a raw MP3 or ADTS stream, measured on its first frames the way the player's
 * extractor does it. Both have to come to the same number: the player turns a seek into a byte
 * position with it, and the proxy turns that position back into a time.
 *
 * @property audioStart Size of the ID3 tag before the first frame.
 * @property isConstant Whether the frames prove a constant bitrate, so it holds for the whole stream.
 */
class StreamBitRate(
    val bytesPerSecond: Double,
    val framesPerSecond: Double,
    val audioStart: Long,
    val isConstant: Boolean
) {
    companion object {
        /** Reads from [source] as much as the measurement needs; null when it holds no such frames. */
        fun measure(container: TranscodedStreamContainer, source: BufferedSource): StreamBitRate? = when (container) {
            TranscodedStreamContainer.MP3 -> measureMp3(source)
            TranscodedStreamContainer.ADTS -> measureAdts(source)
            TranscodedStreamContainer.OGG -> null
        }

        /** Mp3Extractor goes by the first frame; the others only tell whether that one is typical. */
        @OptIn(UnstableApi::class)
        private fun measureMp3(source: BufferedSource): StreamBitRate? {
            val audioStart = source.skipId3Tag()
            val header = MpegAudioUtil.Header()
            val bitRates = ArrayList<Int>(MP3_FRAMES)
            while (bitRates.size < MP3_FRAMES && source.request(4) && header.setForHeaderData(source.readInt())) {
                bitRates += header.bitrate
                val rest = header.frameSize - 4L
                if (!source.request(rest)) break
                source.skip(rest)
            }
            val bitRate = bitRates.firstOrNull() ?: return null
            return StreamBitRate(
                bytesPerSecond = bitRate / 8.0,
                framesPerSecond = header.sampleRate.toDouble() / header.samplesPerFrame,
                audioStart = audioStart,
                // Variable bitrate encoders write silence at the lowest rate.
                isConstant = bitRates.size == MP3_FRAMES && bitRate > MP3_MIN_BIT_RATE && bitRates.all { it == bitRate }
            )
        }

        /** AdtsExtractor averages the size of the first [ADTS_FRAMES] frames, as a whole number. */
        private fun measureAdts(source: BufferedSource): StreamBitRate? {
            val audioStart = source.skipId3Tag()
            var frames = 0
            var bytes = 0L
            var sampleRate = 0
            while (frames < ADTS_FRAMES && source.request(ADTS_HEADER_SIZE)) {
                val header = source.readByteArray(ADTS_HEADER_SIZE)
                val isSynced = header.unsigned(0) == 0xFF && header.unsigned(1) and 0xF6 == 0xF0
                if (!isSynced) break
                if (frames == 0) {
                    sampleRate = ADTS_SAMPLE_RATES.getOrNull(header.unsigned(2) shr 2 and 0x0F) ?: return null
                }
                val size = (header.unsigned(3) and 0x03 shl 11) or (header.unsigned(4) shl 3) or (header.unsigned(5) shr 5)
                if (size < ADTS_HEADER_SIZE) break
                frames++
                bytes += size
                val rest = size - ADTS_HEADER_SIZE
                if (!source.request(rest)) break
                source.skip(rest)
            }
            if (frames == 0) return null
            val framesPerSecond = sampleRate.toDouble() / ADTS_SAMPLES_PER_FRAME
            return StreamBitRate(
                bytesPerSecond = bytes / frames * framesPerSecond,
                framesPerSecond = framesPerSecond,
                audioStart = audioStart,
                isConstant = false
            )
        }

        private fun BufferedSource.skipId3Tag(): Long {
            if (!request(ID3_HEADER_SIZE) || !rangeEquals(0, ID3_MARK)) return 0L
            val header = readByteArray(ID3_HEADER_SIZE)
            val size = (6..9).fold(0L) { total, index -> total shl 7 or (header.unsigned(index) and 0x7F).toLong() }
            if (!request(size)) return 0L
            skip(size)
            return ID3_HEADER_SIZE + size
        }

        private fun ByteArray.unsigned(index: Int): Int = this[index].toInt() and 0xFF

        private const val MP3_FRAMES = 20
        private const val MP3_MIN_BIT_RATE = 32_000
        private const val ADTS_FRAMES = 1_000
        private const val ADTS_SAMPLES_PER_FRAME = 1_024
        private const val ID3_HEADER_SIZE = 10L
        private val ID3_MARK = "ID3".encodeUtf8()
        private val ADTS_SAMPLE_RATES =
            listOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)

        /** Every ADTS frame starts with a header of this size, on top of the bitrate asked for. */
        const val ADTS_HEADER_SIZE = 7L
    }
}
