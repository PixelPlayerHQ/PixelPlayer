package com.lostf1sh.pixelplayeross.data.navidrome.playback

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.stream.LeadingId3StrippingInputStream
import com.lostf1sh.pixelplayeross.data.stream.OggGranuleOffsetInputStream
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class TranscodedStreamModeTest {

    private val opus128 = NavidromeTranscodeProfile(NavidromeStreamFormat.OPUS, 128)
    private val mp3128 = NavidromeTranscodeProfile(NavidromeStreamFormat.MP3, 128)

    private fun decide(
        profile: NavidromeTranscodeProfile = mp3128,
        offsetSupported: Boolean = true,
        acceptRanges: String? = "none",
        contentType: String? = "audio/mpeg",
        contentLength: Long? = null,
        duration: Double? = 200.0,
        songDurationMs: Long? = null
    ) = decideTranscodedStreamMode(
        profile = profile,
        offsetSupported = offsetSupported,
        upstreamStatus = 200,
        acceptRanges = acceptRanges,
        contentType = contentType,
        contentLength = contentLength,
        contentDurationSeconds = duration,
        songDurationMs = songDurationMs
    )

    @Test
    fun `transcoded mp3 becomes a seekable file at the requested bitrate`() {
        val mode = decide(contentLength = 200L * 128 * 128) as TranscodedStreamMode.Seekable

        assertThat(mode.totalLength).isEqualTo(200L * 16_000)
        assertThat(mode.offsetSecondsFor(16_000L * 61 + 5)).isEqualTo(61)
        assertThat(mode.offsetSecondsFor(100)).isEqualTo(0)
    }

    @Test
    fun `original files, missing offsets and raw answers are passed through`() {
        assertThat(decide(profile = NavidromeTranscodeProfile.ORIGINAL)).isEqualTo(TranscodedStreamMode.PassThrough)
        assertThat(decide(offsetSupported = false)).isEqualTo(TranscodedStreamMode.PassThrough)
        assertThat(decide(acceptRanges = "bytes")).isEqualTo(TranscodedStreamMode.PassThrough)
        // Asked for MP3, got FLAC: the server ignored the format.
        assertThat(decide(contentType = "audio/flac")).isEqualTo(TranscodedStreamMode.PassThrough)
        assertThat(decide(duration = null)).isEqualTo(TranscodedStreamMode.PassThrough)
    }

    @Test
    fun `the library duration stands in when the server sends none`() {
        val mode = decide(duration = null, songDurationMs = 100_000) as TranscodedStreamMode.Seekable

        assertThat(mode.durationSeconds).isEqualTo(100.0)
    }

    @Test
    fun `a server-side bitrate cap is read from the estimated length`() {
        // Navidrome estimates duration × kbps × 1024 / 8; here it transcodes at 96 kbps.
        assertThat(effectiveBitRateKbps(320, contentLength = 200L * 96 * 128, durationSeconds = 200.0)).isEqualTo(96)
        assertThat(effectiveBitRateKbps(128, contentLength = 200L * 128 * 128, durationSeconds = 200.0)).isEqualTo(128)
        assertThat(effectiveBitRateKbps(128, contentLength = null, durationSeconds = 200.0)).isEqualTo(128)
    }

    @Test
    fun `ogg streams get headroom so variable bitrate tracks are not cut`() {
        val mode = decide(profile = opus128, contentType = "audio/ogg") as TranscodedStreamMode.Seekable

        assertThat(mode.container).isEqualTo(TranscodedStreamContainer.OGG)
        assertThat(mode.totalLength).isGreaterThan(200L * 16_000)
        // The mapping still spans exactly the track, so a request near the end lands inside it.
        assertThat(mode.offsetSecondsFor(mode.totalLength - 1)).isEqualTo(199)
    }

    @Test
    fun `ranges are answered from a restarted transcode or by skipping from the start`() {
        val mode = TranscodedStreamMode.Seekable(totalLength = 1_000, durationSeconds = 10.0, container = TranscodedStreamContainer.MP3)

        val fromStart = mode.shape(start = 0, endInclusive = null, offsetSeconds = null)!!
        assertThat(fromStart.partial).isFalse()
        assertThat(fromStart.contentLength).isEqualTo(1_000)
        assertThat(fromStart.contentRange).isNull()

        val restarted = mode.shape(start = 450, endInclusive = null, offsetSeconds = 4)!!
        assertThat(restarted.partial).isTrue()
        assertThat(restarted.contentRange).isEqualTo("bytes 450-999/1000")
        assertThat(restarted.contentLength).isEqualTo(550)
        assertThat(restarted.skipBytes).isEqualTo(0)
        assertThat(restarted.transform).isNotNull()

        val skipped = mode.shape(start = 50, endInclusive = 99, offsetSeconds = null)!!
        assertThat(skipped.contentRange).isEqualTo("bytes 50-99/1000")
        assertThat(skipped.skipBytes).isEqualTo(50)

        assertThat(mode.shape(start = 1_000, endInclusive = null, offsetSeconds = null)).isNull()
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
}
