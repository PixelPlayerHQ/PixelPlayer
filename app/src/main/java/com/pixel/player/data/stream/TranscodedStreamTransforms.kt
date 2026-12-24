package com.pixel.player.data.stream

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Makes a transcode restarted at an offset (`stream?timeOffset=`) read like the continuation of
 * the original Ogg stream: the restarted stream's header pages (granule 0: OpusHead, OpusTags) are
 * dropped and every audio page's granule position is moved by [granuleOffset], so the player's
 * granule-based seeking and position stay on the original timeline. Page CRCs are recomputed.
 * Pages up to [afterGranule] on that timeline were served before the restart and are dropped too.
 *
 * With a [granuleOffset] of 0 the stream is the original one and its pages stay as they are.
 * Only whole pages are handed out; [onPage] gets each one when its turn comes, with its granule
 * position or null when no packet ends on it. Anything that isn't an Ogg page is passed through
 * unchanged from that point on.
 */
class OggGranuleOffsetInputStream(
    input: InputStream,
    private val granuleOffset: Long,
    private val afterGranule: Long = 0L,
    private val onPage: (page: ByteArray, granule: Long?) -> Unit = { _, _ -> }
) : FilterInputStream(input) {

    private var page: ByteArray = ByteArray(0)
    private var pagePos = 0
    private var inLeadingPages = granuleOffset > 0L
    private var passThrough = false
    private var ended = false

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (pagePos >= page.size) {
            if (passThrough) return super.read(b, off, len)
            if (ended || !loadNextPage()) return -1
        }
        val count = minOf(len, page.size - pagePos)
        System.arraycopy(page, pagePos, b, off, count)
        pagePos += count
        return count
    }

    override fun skip(n: Long): Long {
        var skipped = 0L
        val buffer = ByteArray(8 * 1024)
        while (skipped < n) {
            val read = read(buffer, 0, minOf(buffer.size.toLong(), n - skipped).toInt())
            if (read == -1) break
            skipped += read
        }
        return skipped
    }

    override fun available(): Int = page.size - pagePos

    override fun markSupported(): Boolean = false

    /** Loads the next page to emit; false at the end (or when switching to pass-through). */
    private fun loadNextPage(): Boolean {
        while (true) {
            val header = ByteArray(OGG_HEADER_SIZE)
            val headerRead = readUpTo(header, 0, OGG_HEADER_SIZE)
            if (headerRead < OGG_HEADER_SIZE) {
                ended = true
                return false
            }
            if (!isCapturePattern(header)) {
                // Not Ogg after all: emit what was read and pass the rest through untouched.
                page = header
                pagePos = 0
                passThrough = true
                return true
            }
            val segmentCount = header[26].toInt() and 0xFF
            val lacing = ByteArray(segmentCount)
            if (readUpTo(lacing, 0, segmentCount) < segmentCount) {
                ended = true
                return false
            }
            val bodySize = lacing.sumOf { it.toInt() and 0xFF }
            val full = ByteArray(OGG_HEADER_SIZE + segmentCount + bodySize)
            System.arraycopy(header, 0, full, 0, OGG_HEADER_SIZE)
            System.arraycopy(lacing, 0, full, OGG_HEADER_SIZE, segmentCount)
            if (readUpTo(full, OGG_HEADER_SIZE + segmentCount, bodySize) < bodySize) {
                ended = true
                return false
            }
            val granule = readLongLe(full, GRANULE_OFFSET)
            val hasGranule = granule != NO_GRANULE
            // Leading Ogg Opus headers (OpusHead + OpusTags) end on granule 0, and a multi-page
            // OpusTags packet carries -1 on intermediate continuation pages before its final 0.
            if (inLeadingPages && (!hasGranule || granule == 0L || granule + granuleOffset <= afterGranule)) continue
            inLeadingPages = false
            if (hasGranule && granuleOffset > 0L) {
                writeLongLe(full, GRANULE_OFFSET, granule + granuleOffset)
                writeCrc(full)
            }
            page = full
            pagePos = 0
            onPage(full, if (hasGranule) granule + granuleOffset else null)
            return true
        }
    }

    private fun readUpTo(buffer: ByteArray, offset: Int, length: Int): Int {
        var total = 0
        while (total < length) {
            val read = `in`.read(buffer, offset + total, length - total)
            if (read == -1) break
            total += read
        }
        return total
    }

    companion object {
        private const val OGG_HEADER_SIZE = 27
        private const val GRANULE_OFFSET = 6
        private const val CRC_OFFSET = 22
        private const val END_OF_STREAM_FLAG: Byte = 0x04

        /** On a page that no packet ends on. */
        private const val NO_GRANULE = -1L

        /** The size of the largest possible page. */
        const val MAX_PAGE_SIZE = OGG_HEADER_SIZE + 255 + 255 * 255

        /** Ogg Opus granules count 48 kHz samples, whatever the source rate. */
        const val OPUS_GRANULE_RATE = 48_000L

        private val CRC_TABLE = IntArray(256) { index ->
            var crc = index shl 24
            repeat(8) {
                crc = if (crc and 0x80000000.toInt() != 0) (crc shl 1) xor 0x04C11DB7 else crc shl 1
            }
            crc
        }

        private fun isCapturePattern(header: ByteArray): Boolean =
            header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()

        private fun readLongLe(bytes: ByteArray, offset: Int): Long {
            var value = 0L
            for (i in 7 downTo 0) value = (value shl 8) or (bytes[offset + i].toLong() and 0xFF)
            return value
        }

        private fun writeLongLe(bytes: ByteArray, offset: Int, value: Long) {
            for (i in 0 until 8) bytes[offset + i] = (value ushr (8 * i)).toByte()
        }

        /** A page without audio that ends a stream at [granule]. */
        fun endPage(granule: Long): ByteArray {
            val page = ByteArray(OGG_HEADER_SIZE)
            "OggS".forEachIndexed { index, char -> page[index] = char.code.toByte() }
            page[5] = END_OF_STREAM_FLAG
            writeLongLe(page, GRANULE_OFFSET, granule)
            writeCrc(page)
            return page
        }

        /** Ogg's CRC-32 (polynomial 0x04C11DB7, no reflection) over the page with a zeroed CRC field. */
        internal fun writeCrc(page: ByteArray) {
            for (i in 0 until 4) page[CRC_OFFSET + i] = 0
            var crc = 0
            for (byte in page) {
                crc = (crc shl 8) xor CRC_TABLE[((crc ushr 24) xor (byte.toInt() and 0xFF)) and 0xFF]
            }
            for (i in 0 until 4) page[CRC_OFFSET + i] = (crc ushr (8 * i)).toByte()
        }
    }
}

/**
 * Drops a leading ID3v2 tag. A transcode restarted at an offset begins with the encoder's tag,
 * which in the middle of the original stream would only be noise for the MP3 extractor.
 */
class LeadingId3StrippingInputStream(input: InputStream) : FilterInputStream(input) {
    private var checked = false
    private var pending: ByteArray = ByteArray(0)
    private var pendingPos = 0

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!checked) stripTag()
        if (pendingPos < pending.size) {
            val count = minOf(len, pending.size - pendingPos)
            System.arraycopy(pending, pendingPos, b, off, count)
            pendingPos += count
            return count
        }
        return super.read(b, off, len)
    }

    override fun markSupported(): Boolean = false

    private fun stripTag() {
        checked = true
        val header = ByteArray(ID3_HEADER_SIZE)
        var read = 0
        while (read < ID3_HEADER_SIZE) {
            val count = `in`.read(header, read, ID3_HEADER_SIZE - read)
            if (count == -1) break
            read += count
        }
        val isId3 = read == ID3_HEADER_SIZE &&
            header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()
        if (!isId3) {
            pending = header.copyOf(read)
            return
        }
        val hasFooter = header[5].toInt() and 0x10 != 0
        var tagSize = 0L
        for (i in 6..9) tagSize = (tagSize shl 7) or (header[i].toLong() and 0x7F)
        if (hasFooter) tagSize += ID3_HEADER_SIZE
        var remaining = tagSize
        while (remaining > 0) {
            val skipped = `in`.skip(remaining)
            if (skipped <= 0) {
                if (`in`.read() == -1) throw IOException("Stream ended inside its ID3 tag")
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }

    private companion object {
        const val ID3_HEADER_SIZE = 10
    }
}
