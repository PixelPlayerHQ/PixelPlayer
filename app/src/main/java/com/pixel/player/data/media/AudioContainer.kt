package com.pixel.player.data.media

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * What an audio file really is, whatever its name says: many files carry the wrong extension
 * (an M4A saved as .mp3 by a downloader), and writing ID3 tags into an MP4 destroys it. The tag
 * libraries pick their parser by extension, so an edit works on a copy named
 * [canonicalExtension].
 */
internal enum class AudioContainer(val canonicalExtension: String, val tagFamily: MetadataTagFamily) {
    MP3("mp3", MetadataTagFamily.ID3),
    MP4("m4a", MetadataTagFamily.MP4),
    FLAC("flac", MetadataTagFamily.VORBIS),
    OGG_OPUS("opus", MetadataTagFamily.VORBIS),
    OGG_VORBIS("ogg", MetadataTagFamily.VORBIS),
    WAV("wav", MetadataTagFamily.ID3),
    AIFF("aiff", MetadataTagFamily.ID3),

    /** Ogg with another codec, such as Speex or FLAC. */
    OGG_OTHER("ogg", MetadataTagFamily.UNSUPPORTED),
    UNKNOWN("", MetadataTagFamily.UNSUPPORTED);

    companion object {
        /** The container of [file], told from its first bytes. */
        @Throws(IOException::class)
        fun of(file: File): AudioContainer = RandomAccessFile(file, "r").use { input ->
            val head = ByteArray(HEAD_BYTES)
            val length = input.readAt(0, head)
            when {
                // Some taggers put an ID3v2 tag in front of a FLAC stream.
                head.hasAscii(0, "ID3") -> {
                    val magic = ByteArray(4)
                    input.readAt(input.endOfLeadingId3Tags(), magic)
                    if (magic.hasAscii(0, "fLaC")) FLAC else MP3
                }
                length >= 2 && head[0] == 0xFF.toByte() && (head[1].toInt() and 0xE0) == 0xE0 -> MP3
                head.hasAscii(4, "ftyp") -> MP4
                head.hasAscii(0, "fLaC") -> FLAC
                head.hasAscii(0, "OggS") -> oggCodec(head)
                head.hasAscii(0, "RIFF") && head.hasAscii(8, "WAVE") -> WAV
                head.hasAscii(0, "FORM") && (head.hasAscii(8, "AIFF") || head.hasAscii(8, "AIFC")) -> AIFF
                else -> UNKNOWN
            }
        }

        private fun oggCodec(firstPage: ByteArray): AudioContainer {
            val body = OGG_HEADER_BYTES + (firstPage[OGG_HEADER_BYTES - 1].toInt() and 0xFF)
            return when {
                firstPage.hasAscii(body, OPUS_HEAD) -> OGG_OPUS
                firstPage.hasAscii(body, VORBIS_HEAD) -> OGG_VORBIS
                else -> OGG_OTHER
            }
        }

        private const val HEAD_BYTES = 512
        private const val OGG_HEADER_BYTES = 27
    }
}

internal const val OPUS_HEAD = "OpusHead"
internal const val VORBIS_HEAD = "\u0001vorbis"

/** Whether the bytes at [offset] are the characters of [text]. */
internal fun ByteArray.hasAscii(offset: Int, text: String): Boolean =
    offset >= 0 && offset + text.length <= size && text.indices.all { this[offset + it] == text[it].code.toByte() }

/** Fills [buffer] from [position] on as far as the file reaches; returns the number of bytes read. */
internal fun RandomAccessFile.readAt(position: Long, buffer: ByteArray): Int {
    if (position >= length()) return 0
    seek(position)
    var total = 0
    while (total < buffer.size) {
        val read = read(buffer, total, buffer.size - total)
        if (read < 0) break
        total += read
    }
    return total
}

/** The offset behind the ID3v2 tags at the start of the file and the zero bytes that pad them. */
internal fun RandomAccessFile.endOfLeadingId3Tags(): Long {
    var position = 0L
    val header = ByteArray(10)
    while (readAt(position, header) == header.size && header.hasAscii(0, "ID3")) {
        val size = (6..9).fold(0L) { total, index -> (total shl 7) or (header[index].toLong() and 0x7F) }
        val hasFooter = header[5].toInt() and 0x10 != 0
        position = skipZeros(position + header.size + size + if (hasFooter) header.size else 0)
    }
    return position
}

private fun RandomAccessFile.skipZeros(from: Long): Long {
    val chunk = ByteArray(4096)
    var position = from
    while (true) {
        val read = readAt(position, chunk)
        for (index in 0 until read) if (chunk[index] != 0.toByte()) return position + index
        if (read < chunk.size) return position + read
        position += read
    }
}
