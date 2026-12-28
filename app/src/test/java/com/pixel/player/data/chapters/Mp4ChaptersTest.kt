package com.pixel.player.data.chapters

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class Mp4ChaptersTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `reads a Nero list`() {
        val list = neroList(0L to "Opening", 90_500L to "Zweites Käpitel")

        assertThat(read(ftyp, moov(udta(list)))).containsExactly(
            SongChapter(0, "Opening"), SongChapter(90_500, "Zweites Käpitel")
        ).inOrder()
    }

    @Test
    fun `reads a Nero list of version 0, whose count follows at once`() {
        val body = int(0) + byteArrayOf(2) + neroEntry(0, "A") + neroEntry(1_000, "B")

        assertThat(read(moov(udta(box("chpl", body))))).containsExactly(
            SongChapter(0, "A"), SongChapter(1_000, "B")
        ).inOrder()
    }

    @Test
    fun `a Nero list that promises more than it holds gives what is there`() {
        val body = int(0x01000000) + byteArrayOf(0) + int(Int.MAX_VALUE) + neroEntry(0, "A") + neroEntry(5, "B") +
            ByteArray(8) + byteArrayOf(100, 'c'.code.toByte())

        assertThat(read(moov(udta(box("chpl", body)))).map { it.title }).containsExactly("A", "B", "c").inOrder()
    }

    @Test
    fun `reads the text track that the audio refers to, from one chunk or many`() {
        val titles = listOf("One", "Zwei ü", "Three")
        val expected = listOf(SongChapter(0, "One"), SongChapter(1_500, "Zwei ü"), SongChapter(61_500, "Three"))

        for (samplesPerChunk in 1..3) {
            for (use64Bit in listOf(false, true)) {
                val chapters = read(*textTrackFile(titles, listOf(900, 36_000, 600), samplesPerChunk, use64Bit))
                assertThat(chapters).isEqualTo(expected)
            }
        }
    }

    @Test
    fun `prefers the text track to the shorter Nero list`() {
        val file = textTrackFile(listOf("One", "Two", "Three"), listOf(600, 600, 600), extra = udta(neroList(0L to "x", 1L to "y")))

        assertThat(read(*file).map { it.title }).containsExactly("One", "Two", "Three").inOrder()
    }

    @Test
    fun `an edit list moves the chapters`() {
        fun startsWith(edits: ByteArray) = read(
            *textTrackFile(listOf("One", "Two", "Three"), listOf(600, 600, 600), extra = mvhd(1_000), edits = edits)
        ).map { it.title to it.startMs }

        assertThat(startsWith(edits(2_500 to -1, 3_000 to 0)))
            .containsExactly("One" to 2_500L, "Two" to 3_500L, "Three" to 4_500L).inOrder()
        // Starts half a second into the second chapter.
        assertThat(startsWith(edits(1_500 to 900))).containsExactly("Two" to 0L, "Three" to 500L).inOrder()

        val version1 = box("edts", box("elst", int(0x01000000), int(2), long(500), long(-1), int(0x10000), long(3_000), long(0), int(0x10000)))
        assertThat(startsWith(version1)).containsExactly("One" to 500L, "Two" to 1_500L, "Three" to 2_500L).inOrder()
    }

    @Test
    fun `a text track nobody refers to holds no chapters`() {
        val file = textTrackFile(listOf("La", "La la"), listOf(600, 600), referenced = false)

        assertThat(read(*file)).isEmpty()
    }

    @Test
    fun `a title in UTF-16 is read by its byte order mark`() {
        val file = textTrackFile(
            listOf("A", "B"), listOf(600, 600),
            encode = { byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + it.toByteArray(Charsets.UTF_16BE) }
        )

        assertThat(read(*file).map { it.title }).containsExactly("A", "B").inOrder()
    }

    @Test
    fun `samples outside the file lose their title and nothing else`() {
        val stbl = box("stbl", stts(600, 600), stsz(5, 5), stsc(1), stco(1_000_000, 2_000_000))
        val file = moov(audioTrack(references = 2), textTrack(id = 2, stbl))

        assertThat(read(file)).containsExactly(SongChapter(0, ""), SongChapter(1_000, "")).inOrder()
    }

    @Test
    fun `sizes that lead nowhere end the search`() {
        assertThat(read(box("free"), int(4) + "moov".toByteArray())).isEmpty()
        assertThat(read(int(-1) + "moov".toByteArray())).isEmpty()
        assertThat(read(int(1) + "moov".toByteArray() + long(Long.MAX_VALUE))).isEmpty()
        assertThat(read(moov(int(0) + "trak".toByteArray()))).isEmpty()
        assertThat(read(ByteArray(0))).isEmpty()
        assertThat(read("not an MP4 file at all".toByteArray())).isEmpty()
    }

    @Test
    fun `huge counts are limited`() {
        val stbl = box(
            "stbl",
            box("stts", int(0), int(1), int(-1), int(600)),
            box("stsz", int(0), int(2), int(-1)),
            box("stsc", int(0), int(1), int(1), int(-1), int(1)),
            box("stco", int(0), int(1), int(0))
        )

        assertThat(read(moov(audioTrack(references = 2), textTrack(id = 2, stbl)))).hasSize(MAX_CHAPTERS)
    }

    private fun read(vararg parts: ByteArray): List<SongChapter> {
        val file = File(dir, "test.m4b").apply { writeBytes(parts.fold(ByteArray(0)) { all, part -> all + part }) }
        return FileInputStream(file).use { Mp4Chapters.read(it.channel) }
    }

    /** The titles lie in front of the headers that refer to them. Time counts in 1/600 s. */
    private fun textTrackFile(
        titles: List<String>,
        durations: List<Int>,
        samplesPerChunk: Int = 1,
        use64Bit: Boolean = false,
        referenced: Boolean = true,
        extra: ByteArray = ByteArray(0),
        edits: ByteArray = ByteArray(0),
        encode: (String) -> ByteArray = { it.toByteArray() }
    ): Array<ByteArray> {
        // Styles follow the text in a real sample.
        val samples = titles.map(encode).map { short(it.size) + it + box("encd", int(256)) }
        val dataStart = ftyp.size + 8
        val offsets = samples.runningFold(dataStart) { position, sample -> position + sample.size }
        val chunkOffsets = titles.indices.step(samplesPerChunk).map { offsets[it] }
        val stbl = box(
            "stbl",
            stts(*durations.toIntArray()),
            stsz(*samples.map { it.size }.toIntArray()),
            stsc(samplesPerChunk),
            if (use64Bit) {
                box("co64", int(0), int(chunkOffsets.size), *chunkOffsets.map { long(it.toLong()) }.toTypedArray())
            } else {
                stco(*chunkOffsets.toIntArray())
            }
        )
        val movie = moov(audioTrack(references = if (referenced) 2 else null), textTrack(id = 2, stbl, edits), extra)
        return arrayOf(ftyp, box("mdat", *samples.toTypedArray()), movie)
    }

    private val ftyp = box("ftyp", "M4B ".toByteArray(), int(0))

    private fun moov(vararg content: ByteArray) = box("moov", *content)

    private fun udta(vararg content: ByteArray) = box("udta", *content)

    private fun audioTrack(references: Int?) = box(
        "trak",
        tkhd(1),
        references?.let { box("tref", box("chap", int(it))) } ?: ByteArray(0),
        box("mdia", hdlr("soun"))
    )

    private fun textTrack(id: Int, stbl: ByteArray, edits: ByteArray = ByteArray(0)) =
        box("trak", tkhd(id), edits, box("mdia", mdhd(600), hdlr("text"), box("minf", stbl)))

    private fun mvhd(timescale: Int) = box("mvhd", int(0), int(0), int(0), int(timescale), ByteArray(80))

    /** Edits of a duration in the movie's units and a start in the track's, where -1 shows nothing. */
    private fun edits(vararg edits: Pair<Int, Int>) = box(
        "edts",
        box("elst", int(0), int(edits.size), *edits.map { (length, start) -> int(length) + int(start) + int(0x10000) }.toTypedArray())
    )

    private fun tkhd(id: Int) = box("tkhd", int(0), int(0), int(0), int(id), ByteArray(68))

    private fun mdhd(timescale: Int) = box("mdhd", int(0), int(0), int(0), int(timescale), int(0), int(0))

    private fun hdlr(type: String) = box("hdlr", int(0), int(0), type.toByteArray(), ByteArray(13))

    private fun stts(vararg durations: Int) =
        box("stts", int(0), int(durations.size), *durations.map { int(1) + int(it) }.toTypedArray())

    private fun stsz(vararg sizes: Int) = box("stsz", int(0), int(0), int(sizes.size), *sizes.map(::int).toTypedArray())

    private fun stsc(samplesPerChunk: Int) = box("stsc", int(0), int(1), int(1), int(samplesPerChunk), int(1))

    private fun stco(vararg offsets: Int) =
        box("stco", int(0), int(offsets.size), *offsets.map(::int).toTypedArray())

    private fun neroList(vararg chapters: Pair<Long, String>) = box(
        "chpl",
        int(0x01000000), byteArrayOf(0), int(chapters.size),
        *chapters.map { (startMs, title) -> neroEntry(startMs, title) }.toTypedArray()
    )

    private fun neroEntry(startMs: Long, title: String): ByteArray {
        val text = title.toByteArray()
        return long(startMs * 10_000) + text.size.toByte() + text
    }

    private fun box(type: String, vararg content: ByteArray): ByteArray {
        val body = content.fold(ByteArray(0)) { all, part -> all + part }
        return int(body.size + 8) + type.toByteArray() + body
    }

    private fun short(value: Int) = ByteBuffer.allocate(2).putShort(value.toShort()).array()
    private fun int(value: Int) = ByteBuffer.allocate(4).putInt(value).array()
    private fun long(value: Long) = ByteBuffer.allocate(8).putLong(value).array()
}
