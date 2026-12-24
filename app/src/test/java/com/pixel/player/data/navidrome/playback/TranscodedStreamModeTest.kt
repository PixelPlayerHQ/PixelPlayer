package com.pixel.player.data.navidrome.playback

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.stream.LeadingId3StrippingInputStream
import com.pixel.player.data.stream.OggGranuleOffsetInputStream
import okio.Buffer
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class TranscodedStreamModeTest {

    private val opus128 = NavidromeTranscodeProfile(NavidromeStreamFormat.OPUS, 128)
    private val mp3128 = NavidromeTranscodeProfile(NavidromeStreamFormat.MP3, 128)
    private val aac128 = NavidromeTranscodeProfile(NavidromeStreamFormat.AAC, 128)

    private fun decide(
        profile: NavidromeTranscodeProfile = mp3128,
        canRestart: Boolean = true,
        acceptRanges: String? = "none",
        contentType: String? = "audio/mpeg",
        duration: Double? = 200.0,
        songDurationMs: Long? = null,
        stream: ByteArray = ByteArray(0)
    ) = decideTranscodedStreamMode(
        profile = profile,
        canRestart = canRestart,
        upstreamStatus = 200,
        acceptRanges = acceptRanges,
        contentType = contentType,
        contentDurationSeconds = duration,
        songDurationMs = songDurationMs,
        measureBitRate = { container -> StreamBitRate.measure(container, Buffer().write(stream)) }
    )

    private fun seekable(mode: TranscodedStreamMode) = mode as TranscodedStreamMode.Seekable

    @Test
    fun `transcoded mp3 becomes a seekable file at the requested bitrate`() {
        val mode = seekable(decide())

        assertThat(mode.totalLength).isAtLeast(200L * 16_000)
        assertThat(mode.totalLength).isLessThan(201L * 16_000)
        assertThat(mode.restartFor(16_000L * 61 + 5)).isEqualTo(TranscodeRestart(offsetSeconds = 61))
        assertThat(mode.restartFor(100)).isNull()
        // Past the song there is only filling, which the end of the song is as good for.
        assertThat(mode.restartFor(mode.totalLength - 1)).isEqualTo(TranscodeRestart(offsetSeconds = 199))
    }

    @Test
    fun `original files and transcodes the server kept are passed through`() {
        assertThat(decide(profile = NavidromeTranscodeProfile.ORIGINAL)).isEqualTo(TranscodedStreamMode.PassThrough)
        assertThat(decide(acceptRanges = "bytes")).isEqualTo(TranscodedStreamMode.PassThrough)
        // Asked for MP3, got FLAC: the server ignored the format.
        assertThat(decide(contentType = "audio/flac")).isEqualTo(TranscodedStreamMode.PassThrough)
    }

    @Test
    fun `a server that can't start in the middle of a song serves mp3 from the start and opus without a length`() {
        val mp3 = seekable(decide(canRestart = false))
        assertThat(mp3.restartFor(16_000L * 61)).isNull()
        assertThat(mp3.answer(start = 16_000L * 61, endInclusive = null, restart = null)!!.skipBytes).isEqualTo(16_000L * 61)

        assertThat(decide(profile = opus128, contentType = "audio/ogg", canRestart = false)).isEqualTo(TranscodedStreamMode.Unsized)
        assertThat(decide(duration = null)).isEqualTo(TranscodedStreamMode.Unsized)
    }

    @Test
    fun `the library duration stands in when the server sends none`() {
        val mode = seekable(decide(duration = null, songDurationMs = 100_000))

        assertThat(mode.durationSeconds).isEqualTo(100.0)
        // It is rounded down, so the song can go on for most of a second.
        assertThat(mode.totalLength).isAtLeast(101L * 16_000)
    }

    @Test
    fun `a server-side bitrate cap is read from the frames`() {
        val capped = seekable(decide(stream = mp3Frames(count = 30, bitRateIndex = MP3_64_KBPS)))
        assertThat(capped.bytesPerSecond).isEqualTo(8_000.0)
        assertThat(capped.totalLength).isLessThan(201L * 8_000)

        // A variable bitrate that starts low must not cut the song at that rate.
        val variable = seekable(
            decide(stream = mp3Frames(count = 5, bitRateIndex = MP3_64_KBPS) + mp3Frames(count = 25, bitRateIndex = MP3_128_KBPS))
        )
        assertThat(variable.totalLength).isAtLeast(200L * 16_000)
    }

    @Test
    fun `aac streams have room for the frame headers on top of the bitrate`() {
        val framesPerSecond = 44_100 / 1_024.0
        val payload = (16_000 / framesPerSecond).toInt()
        val mode = seekable(decide(profile = aac128, contentType = "audio/aac", stream = adtsFrames(count = 1_100, size = payload + 7)))

        assertThat(mode.container).isEqualTo(TranscodedStreamContainer.ADTS)
        val songBytes = (200 * framesPerSecond).toLong() * (payload + 7)
        assertThat(mode.totalLength).isAtLeast(songBytes)
        assertThat(mode.totalLength.toDouble()).isLessThan(songBytes * 1.02)
        // The player turns a time into a byte with the average frame size, and expects that time there.
        val byteAt90Seconds = (90.5 * framesPerSecond * (payload + 7)).toLong()
        val restart = mode.restartFor(byteAt90Seconds)
        assertThat(restart?.offsetSeconds).isEqualTo(90)
        val skipped = mode.answer(byteAt90Seconds, endInclusive = null, restart = restart)!!.skipBytes
        assertThat(skipped / (framesPerSecond * (payload + 7))).isWithin(0.01).of(0.5)
    }

    @Test
    fun `a quiet beginning does not shorten an aac stream`() {
        val mode = seekable(decide(profile = aac128, contentType = "audio/aac", stream = adtsFrames(count = 1_100, size = 100)))

        assertThat(mode.totalLength).isAtLeast(200L * 16_000)
    }

    @Test
    fun `ogg streams get headroom so variable bitrate tracks are not cut`() {
        val mode = seekable(decide(profile = opus128, contentType = "audio/ogg"))

        assertThat(mode.container).isEqualTo(TranscodedStreamContainer.OGG)
        // A piano recording asked for at 128 kbps came out at 167.
        assertThat(mode.totalLength).isGreaterThan(200L * 167 * 125)
        // The mapping still spans exactly the track, so a request near the end lands inside it.
        assertThat(mode.restartFor(mode.totalLength - 1)?.offsetSeconds).isEqualTo(199)
    }

    @Test
    fun `ranges are answered from a restarted transcode or by skipping from the start`() {
        val mode = TranscodedStreamMode.Seekable(
            totalLength = 1_000,
            durationSeconds = 10.0,
            bytesPerSecond = 100.0,
            container = TranscodedStreamContainer.MP3
        )

        val fromStart = mode.answer(start = 0, endInclusive = null, restart = null)!!
        assertThat(fromStart.isPartial).isFalse()
        assertThat(fromStart.bytes).isEqualTo(1_000)
        assertThat(fromStart.contentRange).isNull()

        val restarted = mode.answer(start = 450, endInclusive = null, restart = mode.restartFor(450))!!
        assertThat(restarted.isPartial).isTrue()
        assertThat(restarted.contentRange).isEqualTo("bytes 450-999/1000")
        assertThat(restarted.bytes).isEqualTo(550)
        // Restarted at 4 s, so the first half second isn't asked for.
        assertThat(restarted.skipBytes).isEqualTo(50)
        assertThat(restarted.secondsLeft(300)).isWithin(0.001).of(2.5)

        val skipped = mode.answer(start = 50, endInclusive = 99, restart = null)!!
        assertThat(skipped.contentRange).isEqualTo("bytes 50-99/1000")
        assertThat(skipped.skipBytes).isEqualTo(50)

        assertThat(mode.answer(start = 1_000, endInclusive = null, restart = null)).isNull()
    }

    @Test
    fun `restarted ogg streams drop their headers and continue the original timeline`() {
        val input = oggPage(granule = 0, body = "OpusHead".toByteArray()) +
            oggPage(granule = 0, body = "OpusTags".toByteArray()) +
            oggPage(granule = 960, body = byteArrayOf(1, 2, 3)) +
            oggPage(granule = -1, body = byteArrayOf(4))

        val output = OggGranuleOffsetInputStream(ByteArrayInputStream(input), granuleOffset = 48_000L * 30).readBytes()

        val pages = splitPages(output)
        assertThat(pages).hasSize(2)
        assertThat(granuleOf(pages[0])).isEqualTo(48_000L * 30 + 960)
        assertThat(granuleOf(pages[1])).isEqualTo(-1L)
        assertThat(pages[0].takeLast(3)).containsExactly(1.toByte(), 2.toByte(), 3.toByte()).inOrder()
        assertThat(crcOf(pages[0])).isEqualTo(storedCrcOf(pages[0]))
    }

    @Test
    fun `restarted ogg streams drop multi-page OpusTags headers with -1 continuation granules`() {
        val input = oggPage(granule = 0, body = "OpusHead".toByteArray()) +
            oggPage(granule = -1, body = "OpusTagsPart1".toByteArray()) +
            oggPage(granule = 0, body = "OpusTagsPart2".toByteArray()) +
            oggPage(granule = 960, body = byteArrayOf(7, 8)) +
            oggPage(granule = -1, body = byteArrayOf(9))

        val output = OggGranuleOffsetInputStream(ByteArrayInputStream(input), granuleOffset = 48_000L * 10).readBytes()

        val pages = splitPages(output)
        assertThat(pages).hasSize(2)
        assertThat(granuleOf(pages[0])).isEqualTo(48_000L * 10 + 960)
        assertThat(granuleOf(pages[1])).isEqualTo(-1L)
        assertThat(pages[0].takeLast(2)).containsExactly(7.toByte(), 8.toByte()).inOrder()
    }

    @Test
    fun `restarted mp3 streams lose the encoder's ID3 tag`() {
        val tag = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, 5) +
            ByteArray(5) { 9 }
        val frames = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00)

        val output = LeadingId3StrippingInputStream(ByteArrayInputStream(tag + frames)).readBytes()

        assertThat(output).isEqualTo(frames)
        assertThat(LeadingId3StrippingInputStream(ByteArrayInputStream(frames)).readBytes()).isEqualTo(frames)
    }

    /** Constant 44.1 kHz stereo MPEG-1 Layer III frames. */
    private fun mp3Frames(count: Int, bitRateIndex: Int): ByteArray {
        val bitRate = if (bitRateIndex == MP3_64_KBPS) 64_000 else 128_000
        val frame = ByteArray(144 * bitRate / 44_100)
        frame[0] = 0xFF.toByte()
        frame[1] = 0xFB.toByte()
        frame[2] = (bitRateIndex shl 4).toByte()
        return (0 until count).fold(ByteArray(0)) { all, _ -> all + frame }
    }

    /** 44.1 kHz stereo AAC-LC frames of [size] bytes, header included. */
    private fun adtsFrames(count: Int, size: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val frame = ByteArray(size)
        frame[0] = 0xFF.toByte()
        frame[1] = 0xF1.toByte()
        frame[2] = (0x40 or (4 shl 2)).toByte()
        frame[3] = (0x80 or (size shr 11)).toByte()
        frame[4] = (size shr 3).toByte()
        frame[5] = ((size and 7 shl 5) or 0x1F).toByte()
        repeat(count) { out.write(frame) }
        return out.toByteArray()
    }

    private fun oggPage(granule: Long, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("OggS".toByteArray())
        out.write(0)
        out.write(0)
        for (i in 0 until 8) out.write((granule ushr (8 * i)).toInt() and 0xFF)
        repeat(12) { out.write(0) } // serial, sequence, CRC
        out.write(1)
        out.write(body.size)
        out.write(body)
        return out.toByteArray()
    }

    private fun splitPages(bytes: ByteArray): List<ByteArray> {
        val pages = mutableListOf<ByteArray>()
        var pos = 0
        while (pos < bytes.size) {
            val segments = bytes[pos + 26].toInt() and 0xFF
            val bodySize = (0 until segments).sumOf { bytes[pos + 27 + it].toInt() and 0xFF }
            val size = 27 + segments + bodySize
            pages += bytes.copyOfRange(pos, pos + size)
            pos += size
        }
        return pages
    }

    private fun granuleOf(page: ByteArray): Long =
        (7 downTo 0).fold(0L) { acc, i -> (acc shl 8) or (page[6 + i].toLong() and 0xFF) }

    private fun storedCrcOf(page: ByteArray): Int =
        (3 downTo 0).fold(0) { acc, i -> (acc shl 8) or (page[22 + i].toInt() and 0xFF) }

    /** Reference Ogg CRC, bit by bit. */
    private fun crcOf(page: ByteArray): Int {
        val copy = page.copyOf().also { for (i in 22..25) it[i] = 0 }
        var crc = 0
        for (byte in copy) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 24)
            repeat(8) { crc = if (crc and 0x80000000.toInt() != 0) (crc shl 1) xor 0x04C11DB7 else crc shl 1 }
        }
        return crc
    }

    private companion object {
        const val MP3_64_KBPS = 5
        const val MP3_128_KBPS = 9
    }
}
