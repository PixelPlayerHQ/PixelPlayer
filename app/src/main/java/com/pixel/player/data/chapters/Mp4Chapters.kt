package com.pixel.player.data.chapters

import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset

/**
 * Chapters of MP4 files (M4A, M4B), which Media3 does not read. There are two kinds, and many files
 * have both: a text track that the audio track refers to as its chapters (QuickTime, iTunes), and a
 * `chpl` list (Nero), which holds at most 255. The track is therefore preferred.
 *
 * Only the headers on the way there and the chapters themselves are read, never the audio. All
 * counts and sizes come from the file, so each is limited.
 */
internal object Mp4Chapters {
    private const val MAX_BOXES_PER_PARENT = 1_000
    private const val BOX_HEADER_BYTES = 8
    private const val LONG_BOX_HEADER_BYTES = 16

    /** Enough for the 200 characters that are kept of a title. */
    private const val MAX_TITLE_BYTES = 1_024
    private const val MAX_NERO_BYTES = 10 + MAX_CHAPTERS * (8 + 1 + 255)

    /** `chpl` counts in units of 100 ns. */
    private const val NERO_UNITS_PER_MS = 10_000L

    /** Longer than any song in any timescale, and short enough to add up without an overflow. */
    private const val MAX_EMPTY_EDIT = 1L shl 40
    private val TEXT_HANDLERS = setOf("text", "sbtl")

    private class Box(val type: String, val start: Long, val end: Long) {
        val size: Long get() = end - start
    }

    /** The chapters as the file lists them; see [usableChapters]. */
    @Throws(IOException::class)
    fun read(channel: FileChannel): List<SongChapter> = Reader(channel).read()

    private class Reader(private val channel: FileChannel) {
        private val fileSize = channel.size()

        fun read(): List<SongChapter> {
            val movie = Box("", 0L, fileSize).child("moov") ?: return emptyList()
            return fromTextTrack(movie).takeIf { it.size > 1 } ?: fromNeroList(movie)
        }

        private fun fromNeroList(movie: Box): List<SongChapter> {
            val list = movie.child("udta", "chpl") ?: return emptyList()
            val data = bytesAt(list.start, minOf(list.size, MAX_NERO_BYTES.toLong()).toInt())
            if (data.remaining() < 5) return emptyList()
            val version = data.get().toInt()
            data.position(data.position() + 3)
            val count = if (version == 0) {
                data.get().toInt() and 0xFF
            } else {
                // One reserved byte, then the count.
                if (data.remaining() < 5) return emptyList()
                data.get()
                data.getInt()
            }
            return buildList {
                while (size < minOf(count, MAX_CHAPTERS) && data.remaining() > Long.SIZE_BYTES) {
                    val startMs = data.getLong() / NERO_UNITS_PER_MS
                    val title = ByteArray(minOf(data.get().toInt() and 0xFF, data.remaining())).also { data.get(it) }
                    add(SongChapter(startMs, decode(title)))
                }
            }
        }

        private fun fromTextTrack(movie: Box): List<SongChapter> {
            val tracks = movie.children().filter { it.type == "trak" }
            val chapterTracks = tracks
                .filter { it.handler() == "soun" }
                .firstNotNullOfOrNull { it.child("tref", "chap") }
                ?.let { references ->
                    val ids = bytesAt(references.start, minOf(references.size, 64L).toInt())
                    List(ids.remaining() / Int.SIZE_BYTES) { ids.getInt() }
                } ?: return emptyList()
            // The other referenced track can hold a picture for each chapter.
            val track = tracks.firstOrNull { it.trackId() in chapterTracks && it.handler() in TEXT_HANDLERS }
                ?: return emptyList()
            return readSamples(track, movieTimescale = movie.child("mvhd")?.timescale() ?: 0L)
        }

        private fun Box.handler(): String? {
            val handler = child("mdia", "hdlr") ?: return null
            if (handler.size < 12) return null
            return bytesAt(handler.start + 8, 4).type()
        }

        private fun Box.trackId(): Int? {
            val header = child("tkhd") ?: return null
            val position = header.start + if (header.version() == 1) 20 else 12
            return if (position + 4 > header.end) null else bytesAt(position, 4).getInt()
        }

        /** Units per second of an `mvhd` or `mdhd` box; 0 when it is cut off. */
        private fun Box.timescale(): Long {
            if (size < 1) return 0L
            val position = start + if (version() == 1) 20 else 12
            return if (position + 4 > end) 0L else bytesAt(position, 4).unsignedInt()
        }

        private fun Box.version(): Int = bytesAt(start, 1).get().toInt()

        /** Every sample of a chapter track is the title of one chapter, shown for as long as that lasts. */
        private fun readSamples(track: Box, movieTimescale: Long): List<SongChapter> {
            val timescale = track.child("mdia", "mdhd")?.timescale() ?: return emptyList()
            if (timescale == 0L) return emptyList()

            val table = track.child("mdia", "minf", "stbl") ?: return emptyList()
            val sizes = sampleSizes(table)
            val positions = samplePositions(table, sizes)
            val starts = sampleStarts(table, positions.size)
            val count = minOf(positions.size, starts.size)
            val edit = presentationOf(track, movieTimescale)
            return (0 until count)
                // What ends before the shown part begins is not shown at all.
                .filter { index -> index == count - 1 || starts[index + 1] > edit.mediaStart }
                .map { index ->
                    val shownAfter = (starts[index] - edit.mediaStart).coerceAtLeast(0L) * 1_000L / timescale
                    SongChapter(edit.delayMs + shownAfter, titleAt(positions[index], sizes[index]))
                }
        }

        /** Shows a track from [mediaStart], in its own units, on and only after [delayMs]. */
        private class Presentation(val delayMs: Long, val mediaStart: Long)

        /** The edit list up to its first part with content; the empty ones in front delay the track. */
        private fun presentationOf(track: Box, movieTimescale: Long): Presentation {
            val list = track.child("edts", "elst")
            if (list == null || list.size < 8 || movieTimescale == 0L) return Presentation(0L, 0L)
            val isLong = list.version() == 1
            val edits = countedEntries(list, entryBytes = if (isLong) 20 else 12)
            var delay = 0L
            while (edits.hasRemaining()) {
                val duration = if (isLong) edits.getLong() else edits.unsignedInt()
                val mediaTime = if (isLong) edits.getLong() else edits.getInt().toLong()
                edits.getInt()
                if (mediaTime >= 0L) return Presentation(delay * 1_000L / movieTimescale, mediaTime)
                if (duration !in 0..MAX_EMPTY_EDIT) break
                delay += duration
            }
            return Presentation(0L, 0L)
        }

        private fun sampleSizes(table: Box): List<Long> {
            val box = table.child("stsz") ?: return emptyList()
            if (box.size < 12) return emptyList()
            val header = bytesAt(box.start + 4, 8)
            val commonSize = header.unsignedInt()
            val count = header.unsignedInt().coerceAtMost(MAX_CHAPTERS.toLong()).toInt()
            if (commonSize != 0L) return List(count) { commonSize }
            val entries = entriesAt(box, box.start + 12, count, entryBytes = 4)
            return List(entries.remaining() / 4) { entries.unsignedInt() }
        }

        private fun samplePositions(table: Box, sizes: List<Long>): List<Long> {
            val shortOffsets = table.child("stco")
            val offsetsBox = shortOffsets ?: table.child("co64") ?: return emptyList()
            val offsetBytes = if (shortOffsets != null) 4 else 8
            val offsets = countedEntries(offsetsBox, offsetBytes)
            val runs = countedEntries(table.child("stsc") ?: return emptyList(), entryBytes = 12)
            if (!runs.hasRemaining()) return emptyList()

            return buildList {
                var chunk = 1L
                runs.unsignedInt()
                var samplesPerChunk = runs.unsignedInt()
                runs.getInt()
                // The first chunk of the next run, from which on it applies.
                var nextRunChunk = if (runs.hasRemaining()) runs.unsignedInt() else Long.MAX_VALUE
                while (offsets.hasRemaining() && size < sizes.size) {
                    while (chunk >= nextRunChunk) {
                        samplesPerChunk = runs.unsignedInt()
                        runs.getInt()
                        nextRunChunk = if (runs.hasRemaining()) runs.unsignedInt() else Long.MAX_VALUE
                    }
                    var position = if (offsetBytes == 4) offsets.unsignedInt() else offsets.getLong()
                    var inChunk = 0L
                    while (inChunk < samplesPerChunk && size < sizes.size) {
                        add(position)
                        position += sizes[size - 1]
                        inChunk++
                    }
                    chunk++
                }
            }
        }

        /** Start times of the first [count] samples in units of the track's timescale. */
        private fun sampleStarts(table: Box, count: Int): List<Long> {
            val runs = countedEntries(table.child("stts") ?: return emptyList(), entryBytes = 8)
            return buildList {
                var time = 0L
                while (runs.hasRemaining() && size < count) {
                    val samples = runs.unsignedInt()
                    val duration = runs.unsignedInt()
                    var inRun = 0L
                    while (inRun < samples && size < count) {
                        add(time)
                        time += duration
                        inRun++
                    }
                }
            }
        }

        /** A sample is the length of its text in two bytes, the text, and possibly styles. */
        private fun titleAt(position: Long, size: Long): String {
            if (size < 2 || position < 0 || position > fileSize - 2) return ""
            val length = bytesAt(position, 2).getShort().toInt() and 0xFFFF
            val available = minOf(size - 2, fileSize - position - 2, MAX_TITLE_BYTES.toLong()).toInt()
            val text = bytesAt(position + 2, minOf(length, available))
            return decode(ByteArray(text.remaining()).also { text.get(it) })
        }

        /** The entries of a table that starts with version, flags and their number. */
        private fun countedEntries(box: Box, entryBytes: Int): ByteBuffer {
            if (box.size < 8) return ByteBuffer.allocate(0)
            val count = bytesAt(box.start + 4, 4).unsignedInt().coerceAtMost(MAX_CHAPTERS.toLong()).toInt()
            return entriesAt(box, box.start + 8, count, entryBytes)
        }

        /** Up to [count] whole entries, as many as [box] has room for. */
        private fun entriesAt(box: Box, position: Long, count: Int, entryBytes: Int): ByteBuffer {
            val whole = minOf(count.toLong(), (box.end - position) / entryBytes).toInt()
            return bytesAt(position, whole * entryBytes)
        }

        private fun Box.child(vararg path: String): Box? {
            var box = this
            for (type in path) box = box.children().firstOrNull { it.type == type } ?: return null
            return box
        }

        private fun Box.children(): Sequence<Box> = sequence {
            var position = start
            var count = 0
            while (position + BOX_HEADER_BYTES <= end && count++ < MAX_BOXES_PER_PARENT) {
                val header = bytesAt(position, minOf(LONG_BOX_HEADER_BYTES.toLong(), end - position).toInt())
                var size = header.unsignedInt()
                val type = header.type()
                var headerBytes = BOX_HEADER_BYTES
                if (size == 1L && header.remaining() >= Long.SIZE_BYTES) {
                    size = header.getLong()
                    headerBytes = LONG_BOX_HEADER_BYTES
                } else if (size == 0L) {
                    size = end - position
                }
                // Also stops at a size that would not move on, or that overflows.
                if (size < headerBytes || size > end - position) return@sequence
                yield(Box(type, position + headerBytes, position + size))
                position += size
            }
        }

        private fun bytesAt(position: Long, count: Int): ByteBuffer {
            val buffer = ByteBuffer.allocate(count)
            while (buffer.hasRemaining()) {
                if (channel.read(buffer, position + buffer.position()) < 0) throw EOFException()
            }
            buffer.flip()
            return buffer
        }

        private fun ByteBuffer.unsignedInt(): Long = getInt().toLong() and 0xFFFFFFFFL

        private fun ByteBuffer.type(): String = String(ByteArray(4).also { get(it) }, Charsets.ISO_8859_1)
    }

    /** UTF-8, or UTF-16 when it starts with a byte order mark. */
    private fun decode(bytes: ByteArray): String {
        val charset: Charset = when {
            bytes.size < 2 -> Charsets.UTF_8
            bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            else -> return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        }
        return String(bytes, charset).removePrefix("\uFEFF")
    }
}
