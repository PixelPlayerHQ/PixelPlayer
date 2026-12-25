package com.pixel.player.data.media

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Whether [edited], a tagged copy of [original], still holds exactly its audio. The tag libraries
 * can cut the copy short on a full disk without reporting it, or leave an MP4's chunk offsets
 * pointing at the wrong bytes; such a copy must never replace the song. An
 * [AudioContainer.UNKNOWN] file cannot be checked and passes.
 */
@Throws(IOException::class)
internal fun holdsSameAudio(original: File, edited: File, container: AudioContainer): Boolean = when (container) {
    AudioContainer.UNKNOWN -> edited.length() > 0
    AudioContainer.OGG_OPUS, AudioContainer.OGG_VORBIS -> holdsSameOggAudio(original, edited)
    AudioContainer.OGG_OTHER -> false
    else -> RandomAccessFile(original, "r").use { originalInput ->
        RandomAccessFile(edited, "r").use { editedInput ->
            val expected = AudioLayout.of(originalInput, container)
            val actual = AudioLayout.of(editedInput, container)
            expected != null && actual != null &&
                expected.chunkPositions == actual.chunkPositions &&
                expected.parts.size == actual.parts.size &&
                expected.parts.indices.all { sameBytes(originalInput, expected.parts[it], editedInput, actual.parts[it]) }
        }
    }
}

/** A stretch of a file. */
private data class FilePart(val start: Long, val length: Long) {
    val end: Long get() = start + length
}

/** Where a file keeps what a decoder reads; everything else is tags, padding or an index. */
private class AudioLayout(
    val parts: List<FilePart>,
    /**
     * For MP4, the media box and the position in it that every stored offset points at: they count
     * from the start of the file, so a writer has to correct them when tags in front of them grow.
     */
    val chunkPositions: List<Pair<Int, Long>> = emptyList()
) {
    companion object {
        /** The layout of [file], or null when it is damaged. */
        fun of(file: RandomAccessFile, container: AudioContainer): AudioLayout? = when (container) {
            AudioContainer.MP3 -> file.partBetweenTags(file.endOfLeadingId3Tags())?.let { AudioLayout(listOf(it)) }
            AudioContainer.FLAC -> flac(file)
            AudioContainer.MP4 -> mp4(file)
            AudioContainer.WAV -> iff(file, bigEndian = false)
            AudioContainer.AIFF -> iff(file, bigEndian = true)
            else -> null
        }

        private fun flac(file: RandomAccessFile): AudioLayout? {
            var position = file.endOfLeadingId3Tags()
            val header = ByteArray(4)
            if (file.readAt(position, header) < header.size || !header.hasAscii(0, "fLaC")) return null
            position += header.size
            val kept = mutableListOf<Pair<Int, FilePart>>()
            do {
                if (file.readAt(position, header) < header.size) return null
                val type = header[0].toInt() and 0x7F
                val length = header.uInt24(1)
                position += header.size
                if (type in FLAC_AUDIO_BLOCKS) kept += type to FilePart(position, length)
                position += length
            } while (header[0].toInt() and 0x80 == 0)
            val frames = file.partBetweenTags(position) ?: return null
            // Writers may reorder the blocks.
            return AudioLayout(kept.sortedBy { it.first }.map { it.second } + frames)
        }

        private fun mp4(file: RandomAccessFile): AudioLayout? {
            val boxes = file.mp4TopLevelBoxes()
            val media = boxes.filter { it.type == "mdat" || it.type == "moof" }
            // In a song that was cut off, offsets also point behind the end of its last box.
            fun positionInMedia(offset: Long): Pair<Int, Long> {
                val index = media.indexOfLast { it.start <= offset }
                return if (index < 0) -1 to offset else index to offset - media[index].start
            }

            val chunks = mutableListOf<Pair<Int, Long>>()
            fun collect(parent: FilePart): Boolean {
                for (box in file.mp4Boxes(parent.start, parent.end) ?: return false) {
                    when (box.type) {
                        in MP4_PARENTS_OF_OFFSETS -> if (!collect(box.content)) return false
                        "stco", "co64" -> {
                            val offsets = file.chunkOffsets(box) ?: return false
                            offsets.mapTo(chunks, ::positionInMedia)
                        }
                        "tfhd" -> {
                            val fields = ByteArray(16)
                            file.readAt(box.contentStart, fields)
                            // The lowest flag says that a base offset follows the track id.
                            if (fields[3].toInt() and 1 != 0) chunks += positionInMedia(fields.uInt64(8))
                        }
                    }
                }
                return true
            }
            boxes.filter { !it.isCutOff && (it.type == "moov" || it.type == "moof") }
                .forEach { if (!collect(it.content)) return null }
            // Comparing a cut-off end too means that a copy which lost its own end is still noticed.
            return AudioLayout(boxes.filter { it.type == "mdat" || it.isCutOff }.map { it.content }, chunks)
        }

        private fun iff(file: RandomAccessFile, bigEndian: Boolean): AudioLayout? {
            val header = ByteArray(8)
            val parts = mutableListOf<FilePart>()
            var position = 12L
            while (file.readAt(position, header) == header.size) {
                val size = if (bigEndian) header.uInt32(4) else java.lang.Long.reverseBytes(header.uInt32(4)) ushr 32
                val content = FilePart(position + header.size, size)
                if (IFF_AUDIO_CHUNKS.any { header.hasAscii(0, it) }) {
                    // A recorder that never filled the size in: whatever follows counts as audio.
                    if (content.end > file.length()) return null
                    parts += content
                }
                position = content.end + (size and 1)
            }
            return AudioLayout(parts).takeIf { parts.isNotEmpty() }
        }

        /** From [start] to the tags some programs append: ID3v1, APE and Lyrics3. */
        private fun RandomAccessFile.partBetweenTags(start: Long): FilePart? {
            var end = length()
            val buffer = ByteArray(128)
            while (end - start > buffer.size) {
                readAt(end - buffer.size, buffer)
                val tagSize = when {
                    buffer.hasAscii(0, "TAG") -> buffer.size.toLong()
                    // "LYRICS200" follows the six digits of the size.
                    buffer.hasAscii(119, "LYRICS200") ->
                        String(buffer, 113, 6, Charsets.US_ASCII).toLongOrNull()?.plus(15) ?: 0L
                    buffer.hasAscii(96, "APETAGEX") -> {
                        val hasHeader = buffer[96 + 23].toInt() and 0x80 != 0
                        (java.lang.Long.reverseBytes(buffer.uInt32(96 + 12)) ushr 32) + if (hasHeader) 32 else 0
                    }
                    else -> 0L
                }
                if (tagSize <= 0 || end - tagSize < start) break
                end -= tagSize
            }
            return FilePart(start, end - start).takeIf { it.length > 0 }
        }

        /** STREAMINFO, APPLICATION, SEEKTABLE and CUESHEET. */
        private val FLAC_AUDIO_BLOCKS = setOf(0, 2, 3, 5)
        private val MP4_PARENTS_OF_OFFSETS = setOf("trak", "mdia", "minf", "stbl", "traf")
        private val IFF_AUDIO_CHUNKS = listOf("fmt ", "data", "COMM", "SSND")
    }
}

/**
 * A box of an MP4 file; its content is what follows the header. A box that [isCutOff] has an
 * impossible size, and its content reaches the end of what holds it.
 */
internal class Mp4Box(
    val type: String,
    val start: Long,
    val contentStart: Long,
    val contentLength: Long,
    val isCutOff: Boolean
)

private val Mp4Box.content: FilePart get() = FilePart(contentStart, contentLength)

/** The boxes that fill the bytes from [start] to [end], or null when they do not fit together. */
internal fun RandomAccessFile.mp4Boxes(start: Long, end: Long): List<Mp4Box>? =
    readMp4Boxes(start, end).takeIf { boxes -> boxes.none { it.isCutOff } }

/**
 * The boxes of a whole MP4 file. The last one is cut off when a download was interrupted, or when
 * a program appended something that is no box, such as an ID3v1 tag.
 */
internal fun RandomAccessFile.mp4TopLevelBoxes(): List<Mp4Box> = readMp4Boxes(0, length())

private fun RandomAccessFile.readMp4Boxes(start: Long, end: Long): List<Mp4Box> {
    val boxes = mutableListOf<Mp4Box>()
    val header = ByteArray(16)
    var position = start
    while (position + 8 <= end) {
        val available = end - position
        readAt(position, header)
        val hasLongSize = header.uInt32(0) == 1L && available >= header.size
        val headerSize = if (hasLongSize) 16 else 8
        val size = when {
            hasLongSize -> header.uInt64(8)
            header.uInt32(0) == 0L -> available
            else -> header.uInt32(0)
        }
        val fits = size in headerSize..available
        boxes += Mp4Box(
            type = String(header, 4, 4, Charsets.ISO_8859_1),
            start = position,
            contentStart = position + headerSize,
            contentLength = (if (fits) size else available) - headerSize,
            isCutOff = !fits
        )
        if (!fits) break
        position += size
    }
    return boxes
}

private fun RandomAccessFile.chunkOffsets(box: Mp4Box): List<Long>? {
    val head = ByteArray(8)
    if (readAt(box.contentStart, head) < head.size) return null
    val count = head.uInt32(4)
    val width = if (box.type == "co64") 8 else 4
    if (count * width > box.contentLength - head.size) return null
    val table = ByteArray((count * width).toInt())
    if (readAt(box.contentStart + head.size, table) < table.size) return null
    return List(count.toInt()) { index ->
        if (width == 4) table.uInt32(index * 4) else table.uInt64(index * 8)
    }
}

private fun sameBytes(first: RandomAccessFile, firstPart: FilePart, second: RandomAccessFile, secondPart: FilePart): Boolean {
    if (firstPart.length != secondPart.length) return false
    val firstBuffer = ByteArray(64 * 1024)
    val secondBuffer = ByteArray(firstBuffer.size)
    var done = 0L
    while (done < firstPart.length) {
        val wanted = minOf(firstPart.length - done, firstBuffer.size.toLong()).toInt()
        if (first.readAt(firstPart.start + done, firstBuffer) < wanted) return false
        if (second.readAt(secondPart.start + done, secondBuffer) < wanted) return false
        for (index in 0 until wanted) if (firstBuffer[index] != secondBuffer[index]) return false
        done += wanted
    }
    return true
}

internal fun ByteArray.uInt32(offset: Int): Long =
    (0 until 4).fold(0L) { total, index -> total shl 8 or (this[offset + index].toLong() and 0xFF) }

private fun ByteArray.uInt64(offset: Int): Long = uInt32(offset) shl 32 or uInt32(offset + 4)

private fun ByteArray.uInt24(offset: Int): Long =
    (0 until 3).fold(0L) { total, index -> total shl 8 or (this[offset + index].toLong() and 0xFF) }
