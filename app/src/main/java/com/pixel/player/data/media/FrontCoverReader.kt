package com.pixel.player.data.media

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Base64

/**
 * Finds the cover in files that say what each of their pictures shows: FLAC, ID3v2 (MP3) and
 * Vorbis comments (Ogg, Opus).
 *
 * Tag libraries hand over every picture of a file at once, which a scanned booklet turns into
 * hundreds of megabytes. This reads what stands in front of each picture, passes over the data and
 * then loads a single one.
 */
internal object FrontCoverReader {

    /** Larger than any sensible cover; a bigger one is not loaded. */
    private const val MAX_COVER_BYTES = 20 * 1024 * 1024

    private const val FRONT_COVER_TYPE = 3
    private const val OTHER_TYPE = 0

    /** An ID3 picture that is only the address of an image. */
    private const val LINK_MIME_TYPE = "-->"

    private const val FLAC_PICTURE_BLOCK = 6
    private const val MAX_TEXT_LENGTH = 64

    private class Picture(val type: Int, val mimeType: String, val data: Section)

    /** Whether [file] has a tag that is read here, so that no tag library has to look for its cover. */
    fun supports(file: File): Boolean = try {
        open(file) { it.text(3) in setOf("ID3", "fLa", "Ogg") }
    } catch (_: IOException) {
        false
    }

    /**
     * The picture marked as the front cover, or the first one when none is. Null when there is no
     * picture, when it has more than [maxBytes], and when the tag is damaged or in an unusual form.
     */
    fun read(file: File, maxBytes: Int = MAX_COVER_BYTES): AudioMetadataArtwork? = try {
        try {
            read(file, maxBytes, hasSynchsafeFrameSizes = true)
        } catch (_: MalformedTagException) {
            // iTunes stored the frame sizes of ID3v2.4 the way ID3v2.3 does.
            read(file, maxBytes, hasSynchsafeFrameSizes = false)
        }
    } catch (_: IOException) {
        null
    }

    private fun read(file: File, maxBytes: Int, hasSynchsafeFrameSizes: Boolean): AudioMetadataArtwork? {
        // Going through the whole tag first also shows that it was understood.
        val types = open(file) { input -> pictures(input, hasSynchsafeFrameSizes).map { it.type }.toList() }
        if (types.isEmpty()) return null
        val index = types.indexOf(FRONT_COVER_TYPE).coerceAtLeast(0)
        return open(file) { input ->
            val picture = pictures(input, hasSynchsafeFrameSizes).elementAt(index)
            if (picture.data.remaining > maxBytes) return@open null
            AudioMetadataArtwork(picture.data.readRest(), picture.mimeType.takeIf { '/' in it })
        }
    }

    private inline fun <T> open(file: File, block: (Section) -> T): T =
        file.inputStream().buffered().use { block(Section(it, file.length())) }

    /** The pictures in file order. The data of each can only be read before the next is asked for. */
    private fun pictures(input: Section, hasSynchsafeFrameSizes: Boolean): Sequence<Picture> = sequence {
        var magic = input.text(3)
        if (magic == "ID3") {
            id3Pictures(input, hasSynchsafeFrameSizes)
            // Some taggers put an ID3 tag in front of a FLAC file.
            magic = if (input.remaining > 3) input.text(3) else ""
        }
        when (magic) {
            "fLa" -> flacPictures(input)
            "Ogg" -> oggPictures(input)
        }
    }.filter { it.mimeType != LINK_MIME_TYPE }

    private suspend fun SequenceScope<Picture>.flacPictures(input: Section) {
        input.discard(1) // The rest of "fLaC"
        do {
            val header = input.byte()
            val length = (input.byte() shl 16) or (input.byte() shl 8) or input.byte()
            val block = input.section(length)
            if (header and 0x7F == FLAC_PICTURE_BLOCK) yield(flacPicture(block))
            block.discard()
        } while (header and 0x80 == 0)
    }

    /** The form FLAC gives a picture, which Vorbis comments use as well. */
    private fun flacPicture(input: Section): Picture {
        val type = input.int()
        val mimeType = input.section(input.int()).run { text(MAX_TEXT_LENGTH).also { discard() } }
        input.section(input.int()).discard() // Description
        input.discard(16) // Width, height, color depth, number of colors
        return Picture(type, mimeType, input.section(input.int()))
    }

    private suspend fun SequenceScope<Picture>.id3Pictures(input: Section, hasSynchsafeFrameSizes: Boolean) {
        val version = input.byte()
        input.discard(1) // Revision
        val flags = input.byte()
        val stored = input.section(input.synchsafeInt())
        if (version !in 2..4) throw MalformedTagException()
        // ID3v2.4 marks the frames this applies to instead.
        val tag = if (flags and 0x80 != 0 && version < 4) stored.withoutUnsynchronization() else stored
        if (flags and 0x40 != 0) {
            when (version) {
                2 -> throw MalformedTagException() // A compressed tag
                3 -> tag.section(tag.int()).discard()
                else -> tag.section(tag.synchsafeInt() - 4).discard()
            }
        }

        while (true) {
            val first = tag.read()
            if (first <= 0) break // The end, or the padding before it
            val id = first.toChar() + tag.text(if (version == 2) 2 else 3)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) throw MalformedTagException()
            val size = when {
                version == 2 -> (tag.byte() shl 16) or (tag.byte() shl 8) or tag.byte()
                version == 4 && hasSynchsafeFrameSizes -> tag.synchsafeInt()
                else -> tag.int()
            }
            if (version > 2) tag.discard(1) // Status flags
            val formatFlags = if (version > 2) tag.byte() else 0
            val frame = tag.section(size)
            if (id == "APIC" || id == "PIC") yield(id3Picture(frame, version, formatFlags))
            frame.discard()
        }
        stored.discard()
    }

    private fun id3Picture(frame: Section, version: Int, formatFlags: Int): Picture {
        var content = frame
        if (version == 3) {
            if (formatFlags and 0xC0 != 0) throw MalformedTagException() // Compressed or encrypted
            if (formatFlags and 0x20 != 0) content.discard(1) // Group
        } else if (version == 4) {
            if (formatFlags and 0x0C != 0) throw MalformedTagException() // Compressed or encrypted
            if (formatFlags and 0x40 != 0) content.discard(1) // Group
            if (formatFlags and 0x01 != 0) content.discard(4) // Size without unsynchronization
            if (formatFlags and 0x02 != 0) content = content.withoutUnsynchronization()
        }

        val encoding = content.byte()
        val mimeType = if (version == 2) content.text(3) else content.textUntil('\u0000')
        val type = content.byte()
        val isUtf16 = encoding == 1 || encoding == 2
        do { // Description
            val character = if (isUtf16) (content.byte() shl 8) or content.byte() else content.byte()
        } while (character != 0)
        return Picture(type, mimeType, content)
    }

    private suspend fun SequenceScope<Picture>.oggPictures(input: Section) {
        val fileLength = input.remaining
        val packets = OggPackets(input)
        packets.skipPacket() // The identification header
        val comments = Section(packets, fileLength)
        val magic = when (comments.byte()) {
            0x03 -> "vorbis"
            'O'.code -> "pusTags"
            else -> throw MalformedTagException()
        }
        if (comments.text(magic.length) != magic) throw MalformedTagException()

        comments.section(comments.littleEndianInt()).discard() // Vendor
        repeat(comments.littleEndianInt()) {
            val comment = comments.section(comments.littleEndianInt())
            when (comment.textUntil('=').uppercase()) {
                "METADATA_BLOCK_PICTURE" -> yield(flacPicture(comment.base64Decoded()))
                // The form used before, an image without any description.
                "COVERART" -> yield(Picture(OTHER_TYPE, mimeType = "", comment.base64Decoded()))
            }
            comment.discard()
        }
    }

    private fun Section.base64Decoded(): Section {
        val decodedSize = remaining * 3 / 4
        return Section(Base64.getDecoder().wrap(buffered()), decodedSize)
    }

    private class MalformedTagException : IOException()

    /**
     * The next [remaining] bytes of [source], or fewer where the size after decoding is not known.
     * A length read from the file can never lead out of the section it stands in.
     */
    private class Section(private val source: InputStream, remaining: Long) : InputStream() {
        var remaining = remaining
            private set

        override fun read(): Int {
            if (remaining <= 0L) return -1
            return source.read().also { if (it >= 0) remaining-- }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (remaining <= 0L) return -1
            return source.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
                .also { if (it > 0) remaining -= it }
        }

        override fun skip(count: Long): Long {
            if (count <= 0L || remaining <= 0L) return 0L
            return source.skip(minOf(count, remaining)).also { remaining -= it }
        }

        fun section(size: Int): Section {
            if (size < 0 || size > remaining) throw MalformedTagException()
            return Section(this, size.toLong())
        }

        /** Passes over [count] bytes, or over the rest of the section. */
        fun discard(count: Long = remaining) {
            var left = count
            while (left > 0L) {
                val skipped = skip(left)
                if (skipped > 0L) {
                    left -= skipped
                } else {
                    if (read() < 0) return
                    left--
                }
            }
        }

        fun byte(): Int = read().also { if (it < 0) throw EOFException() }

        fun int(): Int = (byte() shl 24) or (byte() shl 16) or (byte() shl 8) or byte()

        fun littleEndianInt(): Int = Integer.reverseBytes(int())

        /** An ID3 size, which leaves out the highest bit of each byte. */
        fun synchsafeInt(): Int {
            val value = int()
            if (value and 0x80808080.toInt() != 0) throw MalformedTagException()
            return (value shr 24 shl 21) or (value shr 16 and 0x7F shl 14) or
                (value shr 8 and 0x7F shl 7) or (value and 0x7F)
        }

        /** Up to [length] characters of Latin-1 text. */
        fun text(length: Int): String = String(readUpTo(length), Charsets.ISO_8859_1)

        /** The text in front of [end], or its beginning when it is longer than any that matters here. */
        fun textUntil(end: Char): String = buildString {
            while (length < MAX_TEXT_LENGTH) {
                val character = read()
                if (character < 0 || character == end.code) break
                append(character.toChar())
            }
        }

        fun readRest(): ByteArray = readUpTo(remaining.toInt())

        private fun readUpTo(count: Int): ByteArray {
            val bytes = ByteArray(minOf(count.toLong(), remaining).toInt())
            var filled = 0
            while (filled < bytes.size) {
                val read = read(bytes, filled, bytes.size - filled)
                if (read < 0) return bytes.copyOf(filled)
                filled += read
            }
            return bytes
        }

        /** ID3 puts a zero after every 0xFF so that a tag never looks like audio; this drops it again. */
        fun withoutUnsynchronization(): Section {
            val stored = this
            val restored = object : InputStream() {
                private var isAfterFf = false

                override fun read(): Int {
                    var byte = stored.read()
                    if (isAfterFf && byte == 0) byte = stored.read()
                    isAfterFf = byte == 0xFF
                    return byte
                }
            }
            return Section(restored, remaining)
        }
    }

    /**
     * The packets of the first stream in an Ogg file. A packet is cut into segments of up to 255
     * bytes, a shorter one being its last, and goes on over as many pages as it needs.
     */
    private class OggPackets(private val file: Section) : InputStream() {
        /** The "Ogg" at the start of the file was already read to recognize it. */
        private var isPageOpen = true
        private var streamSerial: Int? = null
        private var segmentSizes = ByteArray(0)
        private var nextSegment = 0
        private var segmentRemaining = 0
        private var isLastSegment = false

        /** Goes on to the next packet. */
        fun skipPacket() {
            while (moveToData()) segmentRemaining -= skipInFile(segmentRemaining)
            isLastSegment = false
        }

        override fun read(): Int {
            if (!moveToData()) return -1
            segmentRemaining--
            return file.byte()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (!moveToData()) return -1
            val read = file.read(buffer, offset, minOf(length, segmentRemaining))
            if (read < 0) throw EOFException()
            segmentRemaining -= read
            return read
        }

        override fun skip(count: Long): Long {
            if (count <= 0L || !moveToData()) return 0L
            return skipInFile(minOf(count, segmentRemaining.toLong()).toInt())
                .also { segmentRemaining -= it }
                .toLong()
        }

        private fun skipInFile(count: Int): Int {
            if (file.remaining < count) throw EOFException()
            file.discard(count.toLong())
            return count
        }

        /** Whether the current packet has more bytes, which then follow in the file. */
        private fun moveToData(): Boolean {
            while (segmentRemaining == 0) {
                if (isLastSegment) return false
                while (nextSegment == segmentSizes.size) openPage()
                segmentRemaining = segmentSizes[nextSegment++].toInt() and 0xFF
                isLastSegment = segmentRemaining < 255
            }
            return true
        }

        private fun openPage() {
            if (!isPageOpen && file.text(3) != "Ogg") throw MalformedTagException()
            isPageOpen = false
            if (file.byte() != 'S'.code) throw MalformedTagException()
            file.discard(10) // Version, flags, position
            val serial = file.int()
            file.discard(8) // Page number, checksum
            val sizes = ByteArray(file.byte()) { file.byte().toByte() }
            if (serial == (streamSerial ?: serial.also { streamSerial = it })) {
                segmentSizes = sizes
                nextSegment = 0
            } else {
                file.discard(sizes.sumOf { (it.toInt() and 0xFF).toLong() })
            }
        }
    }
}
