package com.pixel.player.data.media

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

/** An Ogg file whose headers do not follow the Opus or Vorbis mapping, so its tags cannot be edited. */
internal class UnsupportedOggException(message: String) : IOException(message)

/**
 * Writes [source], an Ogg Opus or Ogg Vorbis file, to [target] with its comments changed by
 * [edit]. Only the pages of the comment header (and the Vorbis setup header next to it) are built
 * anew. Every audio page is copied as it is, one at a time, apart from its sequence number and
 * checksum when the header takes a different number of pages; so the audio, its timestamps and
 * further streams chained behind the first one stay intact, whatever the length of the file.
 */
@Throws(IOException::class)
internal fun rewriteOggComments(source: File, target: File, edit: (VorbisComments) -> Unit) {
    FileInputStream(source).use { input ->
        FileOutputStream(target).buffered(OGG_MAX_PAGE_BYTES).use { output ->
            val pages = OggPageReader(input)
            val headers = OggHeaders.read(pages, output)

            val comments = VorbisComments.parse(headers.comments, headers.isOpus)
            edit(comments)
            val packets = if (headers.isOpus) listOf(comments.toPacket()) else listOf(comments.toPacket(), headers.setup)
            val written = writeOggHeaderPages(
                packets = packets,
                serial = headers.serial,
                firstSequence = headers.identificationSequence + 1,
                endsStream = headers.endsStream,
                output = output
            )

            val shift = written - headers.pageCount
            var streamEnded = headers.endsStream
            while (pages.next()) {
                if (shift != 0 && !streamEnded && pages.isPage && pages.serial == headers.serial) {
                    pages.renumber(pages.sequence + shift)
                }
                // A chained stream numbers its own pages from 0.
                if (pages.isPage && pages.serial == headers.serial && pages.isLastOfStream) streamEnded = true
                pages.copyTo(output)
            }
        }
    }
}

/**
 * Whether [edited] holds the same pages behind its headers as [original]: the same packets, split
 * the same way, with the same timestamps, each page numbered in order and with a valid checksum.
 */
@Throws(IOException::class)
internal fun holdsSameOggAudio(original: File, edited: File): Boolean =
    FileInputStream(original).use { originalInput ->
        FileInputStream(edited).use { editedInput ->
            val expected = OggPageReader(originalInput)
            val actual = OggPageReader(editedInput)
            val originalHeaders = OggHeaders.read(expected)
            val editedHeaders = OggHeaders.read(actual)
            if (!originalHeaders.identificationPage.contentEquals(editedHeaders.identificationPage)) return false
            if (!originalHeaders.setup.contentEquals(editedHeaders.setup)) return false
            val shift = editedHeaders.pageCount - originalHeaders.pageCount
            var streamEnded = originalHeaders.endsStream
            while (expected.next()) {
                if (!actual.next()) return false
                val isRenumbered = shift != 0 && !streamEnded &&
                    expected.isPage && expected.serial == originalHeaders.serial
                if (!expected.hasSameBytesAs(actual, exceptNumbering = isRenumbered)) return false
                if (isRenumbered && (actual.sequence != expected.sequence + shift || !actual.hasValidChecksum())) return false
                if (isRenumbered && expected.isLastOfStream) streamEnded = true
            }
            return !actual.next()
        }
    }

/**
 * The comment header of an Opus or Vorbis stream. Comments an edit does not touch keep their
 * bytes, order and letter case.
 */
internal class VorbisComments private constructor(
    private val magic: ByteArray,
    private val vendor: ByteArray,
    private val entries: MutableList<Entry>,
    /** What follows the comments: the Vorbis framing bit, or data an Opus encoder asks to keep. */
    private val trailer: ByteArray
) : TagFields {

    private class Entry(val bytes: ByteArray) {
        private val separator = bytes.indexOf('='.code.toByte())
        val name: String = if (separator < 0) "" else String(bytes, 0, separator, Charsets.US_ASCII)
        val value: String get() = String(bytes, separator + 1, bytes.size - separator - 1, Charsets.UTF_8)

        constructor(name: String, value: String) : this("$name=$value".toByteArray(Charsets.UTF_8))

        fun isCalled(name: String) = this.name.equals(name, ignoreCase = true)
    }

    override val names: Collection<String>
        get() = entries.mapTo(LinkedHashSet()) { it.name }.apply { remove("") }

    override fun get(name: String): List<String> = entries.filter { it.isCalled(name) }.map { it.value }

    override fun set(name: String, values: List<String>) {
        val position = entries.indexOfFirst { it.isCalled(name) }
        entries.removeAll { it.isCalled(name) }
        entries.addAll(if (position < 0) entries.size else position, values.map { Entry(name, it) })
    }

    /** Replaces the front cover and keeps the other pictures, or removes them all for null. */
    fun setCover(cover: ByteArray?, mimeType: String, width: Int, height: Int) {
        val pictures = entries.filter { it.isCalled(PICTURE) || it.isCalled(LEGACY_PICTURE) }
        val position = entries.indexOfFirst { it in pictures }.takeIf { it >= 0 } ?: entries.size
        entries.removeAll { it in pictures }
        val kept = if (cover == null) {
            emptyList()
        } else {
            val block = encodePictureBlock(cover, mimeType, width, height)
            withFrontCover(pictures, Entry(PICTURE, block)) { it.pictureType() }
        }
        entries.addAll(position, kept)
        if (kept.none { it.isCalled(LEGACY_PICTURE) }) this[LEGACY_PICTURE_MIME] = emptyList()
    }

    fun toPacket(): ByteArray = ByteArrayOutputStream().apply {
        write(magic)
        writeSized(vendor)
        writeInt32(entries.size)
        entries.forEach { writeSized(it.bytes) }
        write(trailer)
    }.toByteArray()

    private fun Entry.pictureType(): Int? {
        if (!isCalled(PICTURE)) return null
        // The picture type is the first 32-bit number of the block.
        val head = runCatching { Base64.getDecoder().decode(value.trim().take(8)) }.getOrNull() ?: return null
        return if (head.size < 4) null else head.take(4).fold(0) { type, byte -> (type shl 8) or (byte.toInt() and 0xFF) }
    }

    companion object {
        private const val PICTURE = "METADATA_BLOCK_PICTURE"
        private const val LEGACY_PICTURE = "COVERART"
        private const val LEGACY_PICTURE_MIME = "COVERARTMIME"

        /** Reads the comments in [packet]; damaged ones fail instead of being written back shortened. */
        @Throws(IOException::class)
        fun parse(packet: ByteArray, isOpus: Boolean): VorbisComments {
            val magic = if (isOpus) OPUS_TAGS else VORBIS_COMMENT
            if (!packet.hasAscii(0, magic)) throw UnsupportedOggException("No comment header where one belongs")
            var position = magic.length

            fun int32(): Int {
                if (position + 4 > packet.size) throw IOException("The comment header is cut off")
                val value = (0..3).fold(0) { total, index ->
                    total or ((packet[position + index].toInt() and 0xFF) shl (8 * index))
                }
                position += 4
                return value
            }

            fun sized(): ByteArray {
                val size = int32()
                if (size < 0 || size > packet.size - position) throw IOException("The comment header is damaged")
                position += size
                return packet.copyOfRange(position - size, position)
            }

            val vendor = sized()
            val count = int32()
            // Every comment takes at least its four length bytes.
            if (count < 0 || count > (packet.size - position) / 4) throw IOException("The comment header is damaged")
            val entries = MutableList(count) { Entry(sized()) }
            val rest = packet.copyOfRange(position, packet.size)
            val trailer = when {
                !isOpus -> byteArrayOf(1)
                // RFC 7845: only data that starts with an odd byte is to be kept, the rest is padding.
                rest.isNotEmpty() && rest[0].toInt() and 1 == 1 -> rest
                else -> ByteArray(0)
            }
            return VorbisComments(magic.toByteArray(Charsets.ISO_8859_1), vendor, entries, trailer)
        }

        private fun encodePictureBlock(image: ByteArray, mimeType: String, width: Int, height: Int): String {
            val block = ByteArrayOutputStream(image.size + 64)
            DataOutputStream(block).run {
                writeInt(PICTURE_TYPE_FRONT_COVER)
                mimeType.toByteArray(Charsets.US_ASCII).let { writeInt(it.size); write(it) }
                COVER_DESCRIPTION.toByteArray(Charsets.UTF_8).let { writeInt(it.size); write(it) }
                writeInt(width)
                writeInt(height)
                writeInt(0) // Color depth: unknown.
                writeInt(0) // Palette size: not indexed.
                writeInt(image.size)
                write(image)
            }
            return Base64.getEncoder().encodeToString(block.toByteArray())
        }

        private fun ByteArrayOutputStream.writeSized(bytes: ByteArray) {
            writeInt32(bytes.size)
            write(bytes)
        }

        private fun ByteArrayOutputStream.writeInt32(value: Int) {
            for (shift in 0..24 step 8) write(value ushr shift)
        }
    }
}

internal const val COVER_DESCRIPTION = "Front Cover"
private const val OPUS_TAGS = "OpusTags"
private const val VORBIS_COMMENT = "\u0003vorbis"
private const val VORBIS_SETUP = "\u0005vorbis"

/** The header packets of the first stream in a file, read up to the page its audio starts on. */
private class OggHeaders(
    val isOpus: Boolean,
    val serial: Int,
    val identificationPage: ByteArray,
    val identificationSequence: Int,
    val comments: ByteArray,
    /** The Vorbis setup header; empty for Opus, which has none. */
    val setup: ByteArray,
    /** The pages [comments] and [setup] take up. */
    val pageCount: Int,
    val endsStream: Boolean
) {
    companion object {
        /** Reads the headers, copying the first page and the pages of other streams in between to [output]. */
        fun read(pages: OggPageReader, output: OutputStream? = null): OggHeaders {
            if (!pages.next() || !pages.isPage) throw UnsupportedOggException("Not an Ogg file")
            val isOpus = pages.bodyStartsWith(OPUS_HEAD)
            if (!isOpus && !pages.bodyStartsWith(VORBIS_HEAD)) throw UnsupportedOggException("Neither Opus nor Vorbis")
            val serial = pages.serial
            val identificationPage = pages.copyOfPage()
            val identificationSequence = pages.sequence
            output?.write(identificationPage)

            val packets = List(if (isOpus) 1 else 2) { ByteArrayOutputStream() }
            var completed = 0
            var pageCount = 0
            var endsStream = false
            while (completed < packets.size) {
                if (!pages.next()) throw IOException("The file ends inside its headers")
                if (!pages.isPage || pages.serial != serial) {
                    output?.let(pages::copyTo)
                    continue
                }
                pageCount++
                endsStream = pages.isLastOfStream
                pages.forEachSegment { bytes, offset, length ->
                    if (completed == packets.size) throw UnsupportedOggException("Audio shares a page with the headers")
                    packets[completed].write(bytes, offset, length)
                    if (packets[completed].size() > MAX_HEADER_BYTES) throw IOException("The headers are too large")
                    if (length < OGG_SEGMENT_BYTES) completed++
                }
            }
            val setup = if (isOpus) ByteArray(0) else packets[1].toByteArray()
            if (!isOpus && !setup.hasAscii(0, VORBIS_SETUP)) throw UnsupportedOggException("No setup header")
            return OggHeaders(
                isOpus, serial, identificationPage, identificationSequence,
                packets[0].toByteArray(), setup, pageCount, endsStream
            )
        }

        private const val MAX_HEADER_BYTES = 64 shl 20
    }
}

/** Lays [packets] out on as few pages as possible and returns how many it wrote. */
private fun writeOggHeaderPages(
    packets: List<ByteArray>,
    serial: Int,
    firstSequence: Int,
    endsStream: Boolean,
    output: OutputStream
): Int {
    // A packet is split into 255-byte segments; one shorter than that, possibly empty, ends it.
    val segments = packets.sumOf { it.size / OGG_SEGMENT_BYTES + 1 }
    val pageCount = (segments + OGG_MAX_SEGMENTS - 1) / OGG_MAX_SEGMENTS
    var packet = 0
    var offset = 0
    repeat(pageCount) { index ->
        val page = ByteArrayOutputStream(OGG_MAX_PAGE_BYTES)
        val lacing = ByteArrayOutputStream(OGG_MAX_SEGMENTS)
        val continuesPacket = offset > 0
        var completesPacket = false
        while (lacing.size() < OGG_MAX_SEGMENTS && packet < packets.size) {
            val length = minOf(packets[packet].size - offset, OGG_SEGMENT_BYTES)
            lacing.write(length)
            page.write(packets[packet], offset, length)
            offset += length
            if (length < OGG_SEGMENT_BYTES) {
                completesPacket = true
                packet++
                offset = 0
            }
        }
        var flags = 0
        if (continuesPacket) flags = flags or OGG_CONTINUED
        if (endsStream && index == pageCount - 1) flags = flags or OGG_LAST_PAGE
        val bytes = ByteArray(OGG_HEADER_BYTES) + lacing.toByteArray() + page.toByteArray()
        "OggS".forEachIndexed { position, char -> bytes[position] = char.code.toByte() }
        bytes[5] = flags.toByte()
        // Headers have timestamp 0; -1 marks a page on which no packet ends.
        if (!completesPacket) bytes.fill(-1, 6, 14)
        bytes.putInt32(14, serial)
        bytes.putInt32(18, firstSequence + index)
        bytes[26] = lacing.size().toByte()
        bytes.putInt32(22, oggChecksum(bytes, 0, bytes.size))
        output.write(bytes)
    }
    return pageCount
}

/**
 * Steps through an Ogg file without loading it. Bytes that are not a complete page, such as a
 * tag some program appended or a last page that was cut off, are passed on as they are with
 * [isPage] false.
 */
private class OggPageReader(private val input: InputStream) {
    private val buffer = ByteArray(4 * OGG_MAX_PAGE_BYTES)
    private var start = 0
    private var end = 0
    private var length = 0

    var isPage = false
        private set

    val flags: Int get() = buffer[start + 5].toInt()
    val isLastOfStream: Boolean get() = flags and OGG_LAST_PAGE != 0
    val serial: Int get() = buffer.int32(start + 14)
    val sequence: Int get() = buffer.int32(start + 18)
    private val segmentCount: Int get() = buffer[start + 26].toInt() and 0xFF

    fun next(): Boolean {
        start += length
        fill()
        if (start == end) return false
        val pageLength = pageLengthAt(start)
        isPage = pageLength > 0
        length = if (isPage) pageLength else lengthOfJunk()
        return true
    }

    fun copyTo(output: OutputStream) = output.write(buffer, start, length)

    fun copyOfPage(): ByteArray = buffer.copyOfRange(start, start + length)

    fun bodyStartsWith(text: String): Boolean = buffer.hasAscii(start + OGG_HEADER_BYTES + segmentCount, text)

    inline fun forEachSegment(action: (bytes: ByteArray, offset: Int, length: Int) -> Unit) {
        var offset = start + OGG_HEADER_BYTES + segmentCount
        for (index in 0 until segmentCount) {
            val segment = buffer[start + OGG_HEADER_BYTES + index].toInt() and 0xFF
            action(buffer, offset, segment)
            offset += segment
        }
    }

    fun renumber(sequence: Int) {
        buffer.putInt32(start + 18, sequence)
        buffer.putInt32(start + 22, 0)
        buffer.putInt32(start + 22, oggChecksum(buffer, start, length))
    }

    fun hasValidChecksum(): Boolean {
        val stored = buffer.int32(start + 22)
        buffer.putInt32(start + 22, 0)
        val actual = oggChecksum(buffer, start, length)
        buffer.putInt32(start + 22, stored)
        return stored == actual
    }

    /** Whether both stand on the same bytes; [exceptNumbering] leaves out a page's sequence number and checksum. */
    fun hasSameBytesAs(other: OggPageReader, exceptNumbering: Boolean): Boolean {
        if (isPage != other.isPage || length != other.length) return false
        for (index in 0 until length) {
            if (exceptNumbering && index in 18 until 26) continue
            if (buffer[start + index] != other.buffer[other.start + index]) return false
        }
        return true
    }

    private fun pageLengthAt(position: Int): Int {
        if (end - position < OGG_HEADER_BYTES || !buffer.hasAscii(position, "OggS")) return 0
        val segments = buffer[position + 26].toInt() and 0xFF
        var total = OGG_HEADER_BYTES + segments
        if (end - position < total) return 0
        for (index in 0 until segments) total += buffer[position + OGG_HEADER_BYTES + index].toInt() and 0xFF
        return if (end - position < total) 0 else total
    }

    private fun lengthOfJunk(): Int {
        for (position in start + 1..end - 4) if (buffer.hasAscii(position, "OggS")) return position - start
        // The last bytes may be the beginning of the next page, unless the file ends here.
        return if (end - start < OGG_MAX_PAGE_BYTES) end - start else end - start - 3
    }

    /** Makes sure a whole page is in the buffer, or whatever is left of the file. */
    private fun fill() {
        if (end - start >= OGG_MAX_PAGE_BYTES) return
        buffer.copyInto(buffer, 0, start, end)
        end -= start
        start = 0
        while (end < buffer.size) {
            val read = input.read(buffer, end, buffer.size - end)
            if (read < 0) break
            end += read
        }
    }
}

private const val OGG_HEADER_BYTES = 27
private const val OGG_SEGMENT_BYTES = 255
private const val OGG_MAX_SEGMENTS = 255
private const val OGG_MAX_PAGE_BYTES = OGG_HEADER_BYTES + OGG_MAX_SEGMENTS + OGG_MAX_SEGMENTS * OGG_SEGMENT_BYTES
private const val OGG_CONTINUED = 0x01
private const val OGG_LAST_PAGE = 0x04

private fun ByteArray.int32(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or
        ((this[offset + 1].toInt() and 0xFF) shl 8) or
        ((this[offset + 2].toInt() and 0xFF) shl 16) or
        ((this[offset + 3].toInt() and 0xFF) shl 24)

private fun ByteArray.putInt32(offset: Int, value: Int) {
    for (index in 0..3) this[offset + index] = (value ushr (8 * index)).toByte()
}

/** Ogg's CRC-32: polynomial 0x04C11DB7, most significant bit first, no inversion. */
private val OGG_CHECKSUM_TABLE = IntArray(256) { index ->
    (0 until 8).fold(index shl 24) { value, _ -> if (value < 0) (value shl 1) xor 0x04C11DB7 else value shl 1 }
}

private fun oggChecksum(bytes: ByteArray, offset: Int, length: Int): Int {
    var checksum = 0
    for (index in offset until offset + length) {
        checksum = (checksum shl 8) xor OGG_CHECKSUM_TABLE[(checksum ushr 24) xor (bytes[index].toInt() and 0xFF)]
    }
    return checksum
}
