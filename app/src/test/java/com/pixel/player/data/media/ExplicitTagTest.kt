package com.pixel.player.data.media

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.mp4.Mp4FieldKey
import org.jaudiotagger.tag.mp4.Mp4Tag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ExplicitTagTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `ID3 and Vorbis advisory fields mark explicit songs, not clean ones`() {
        fun isExplicit(vararg values: String) = ExplicitTag.isIn(mapOf("ITUNESADVISORY" to arrayOf(*values)))

        assertEquals(
            listOf(true, true, false, false, false),
            listOf(isExplicit("1"), isExplicit(" 4 "), isExplicit("0"), isExplicit("2"), isExplicit("yes"))
        )
        assertFalse(ExplicitTag.isIn(emptyMap()))
    }

    @Test
    fun `an M4A file is explicit by its rating item`() {
        val file = TaggedAudio.copyTo(tempDir, "tagged.m4a")
        assertFalse(ExplicitTag.isInMp4(file))

        val expected = mapOf("1" to true, "2" to false, "4" to true, "0" to false)
        val read = expected.keys.associateWith { rating ->
            val audio = AudioFileIO.read(file)
            val tag = audio.tag as Mp4Tag
            tag.setField(tag.createField(Mp4FieldKey.RATING, rating))
            audio.commit()
            ExplicitTag.isInMp4(file)
        }
        assertEquals(expected, read)
    }

    @Test
    fun `cut off, damaged and other files are not explicit`() {
        val whole = TaggedAudio.copyTo(tempDir, "tagged.m4a").readBytes()
        val cutOff = File(tempDir, "cut.m4a").apply { writeBytes(whole.copyOf(whole.size / 3)) }
        val zeros = File(tempDir, "zeros.m4a").apply { writeBytes(ByteArray(64)) }
        // A 64-bit size far past the end of the file.
        val overflowing = File(tempDir, "overflow.m4a").apply {
            writeBytes(byteArrayOf(0, 0, 0, 1) + "moov".toByteArray() + ByteArray(8) { 0x7F } + ByteArray(16))
        }

        listOf(cutOff, zeros, overflowing, TaggedAudio.copyTo(tempDir, "tagged.mp3"), File(tempDir, "missing.m4a"))
            .forEach { assertFalse(ExplicitTag.isInMp4(it), it.name) }
    }
}
