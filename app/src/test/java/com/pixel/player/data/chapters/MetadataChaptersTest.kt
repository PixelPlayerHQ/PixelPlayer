package com.pixel.player.data.chapters

import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.VorbisUtil
import androidx.media3.extractor.metadata.id3.Id3Decoder
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Test

/** Reads tags as Media3 hands them over, decoded from the bytes in the file. */
class MetadataChaptersTest {

    @Test
    fun `reads the chapter comments of Opus, Ogg and FLAC files`() {
        val metadata = comments(
            "TITLE=Show",
            "CHAPTER001=00:01:02.500",
            "CHAPTER000NAME=Intro",
            "CHAPTER000=00:00:00.000",
            "chapter001name=Été = summer",
            "CHAPTER002=01:00:00",
            "CHAPTER002URL=https://example.org"
        )

        assertThat(MetadataChapters.mayHaveChapters(metadata)).isTrue()
        assertThat(MetadataChapters.read(metadata)).containsExactly(
            SongChapter(0, "Intro"), SongChapter(62_500, "Été = summer"), SongChapter(3_600_000, "")
        )
    }

    @Test
    fun `malformed chapter comments are left out one by one`() {
        val metadata = comments(
            "CHAPTER=00:00:01.000",
            "CHAPTERS=2",
            "CHAPTER000=soon",
            "CHAPTER001=00:00",
            "CHAPTER002NAME=Without a time",
            "CHAPTER99999999=00:00:01.000",
            "CHAPTER003=00:00:05.000",
            "CHAPTER003=00:00:09.000",
            "CHAPTER004=-00:00:05.000"
        )

        assertThat(MetadataChapters.read(metadata)).containsExactly(SongChapter(5_000, ""))
    }

    @Test
    fun `the fraction of a time can have any number of digits`() {
        assertThat(MetadataChapters.parseTime("00:00:01.5")).isEqualTo(1_500L)
        assertThat(MetadataChapters.parseTime("00:00:01.123456789")).isEqualTo(1_123L)
        assertThat(MetadataChapters.parseTime(" 100:00:01,05 ")).isEqualTo(360_001_050L)
        assertThat(MetadataChapters.parseTime("99999999999999999999:00:00")).isNull()
        assertThat(MetadataChapters.parseTime("")).isNull()
    }

    @Test
    fun `reads ID3 chapters and leaves out those the table of contents hides`() {
        val metadata = id3(
            tocFrame("toc", "ch0", "ch1"),
            chapterFrame("ch1", startMs = 30_000, title = "Second"),
            chapterFrame("ch0", startMs = 0, title = "First"),
            chapterFrame("picture", startMs = 10_000, title = null)
        )

        assertThat(MetadataChapters.mayHaveChapters(metadata)).isTrue()
        assertThat(MetadataChapters.read(metadata))
            .containsExactly(SongChapter(0, "First"), SongChapter(30_000, "Second"))
    }

    @Test
    fun `ID3 chapters count without a table of contents, or with one that names none of them`() {
        val frames = arrayOf(
            chapterFrame("a", startMs = 0, title = "First"),
            chapterFrame("b", startMs = 5_000, title = null)
        )
        val expected = listOf(SongChapter(0, "First"), SongChapter(5_000, ""))

        assertThat(MetadataChapters.read(id3(*frames))).isEqualTo(expected)
        assertThat(MetadataChapters.read(id3(tocFrame("toc", "x"), *frames))).isEqualTo(expected)
    }

    @Test
    fun `an ID3 chapter placed by bytes only has no usable time`() {
        val metadata = id3(
            chapterFrame("a", startMs = 0, title = "First"),
            chapterFrame("b", startMs = -1, title = "By offset"),
            chapterFrame("c", startMs = 9_000, title = "Third")
        )

        assertThat(usableChapters(MetadataChapters.read(metadata), durationMs = 0).map { it.title })
            .containsExactly("First", "Third").inOrder()
    }

    @Test
    fun `other tags say at once that there are no chapters`() {
        assertThat(MetadataChapters.mayHaveChapters(comments("TITLE=Song", "ARTIST=Chapter"))).isFalse()
        assertThat(MetadataChapters.mayHaveChapters(id3(textFrame("Song")))).isFalse()
    }

    private fun comments(vararg comments: String) = checkNotNull(
        VorbisUtil.parseVorbisComments(
            VorbisUtil.readVorbisCommentHeader(ParsableByteArray(commentHeader(comments)), false, false)
                .comments.asList()
        )
    )

    private fun commentHeader(comments: Array<out String>): ByteArray {
        val out = ByteArrayOutputStream()
        fun int(value: Int) =
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array())
        fun text(value: String) = value.toByteArray().let { int(it.size); out.write(it) }
        text("test")
        int(comments.size)
        comments.forEach(::text)
        return out.toByteArray()
    }

    private fun id3(vararg frames: ByteArray) = frames.fold(ByteArray(0)) { all, part -> all + part }.let { body ->
        val tag = "ID3".toByteArray() + byteArrayOf(4, 0, 0) + syncSafe(body.size) + body
        checkNotNull(Id3Decoder().decode(tag, tag.size))
    }

    private fun frame(id: String, body: ByteArray) =
        id.toByteArray() + syncSafe(body.size) + byteArrayOf(0, 0) + body

    private fun textFrame(text: String) = frame("TIT2", byteArrayOf(3) + text.toByteArray())

    private fun chapterFrame(id: String, startMs: Int, title: String?) = frame(
        "CHAP",
        id.toByteArray() + byteArrayOf(0) +
            ByteBuffer.allocate(16).putInt(startMs).putInt(startMs + 1_000).putInt(-1).putInt(-1).array() +
            (title?.let(::textFrame) ?: ByteArray(0))
    )

    private fun tocFrame(id: String, vararg children: String) = frame(
        "CTOC",
        children.fold(id.toByteArray() + byteArrayOf(0, 3, children.size.toByte())) { bytes, child ->
            bytes + child.toByteArray() + byteArrayOf(0)
        }
    )

    private fun syncSafe(size: Int) = ByteArray(4) { (size shr (7 * (3 - it)) and 0x7F).toByte() }
}
