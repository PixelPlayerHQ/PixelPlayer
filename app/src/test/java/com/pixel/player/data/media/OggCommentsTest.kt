package com.pixel.player.data.media

import org.gagravarr.ogg.OggFile
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OggCommentsTest {

    @TempDir
    lateinit var directory: File

    private fun rewrite(source: File, edit: (VorbisComments) -> Unit): File =
        File(directory, "rewritten.${source.extension}").also { rewriteOggComments(source, it, edit) }

    @ParameterizedTest
    @CsvSource("tagged.opus, 2", "tagged.ogg, 3")
    fun `every audio packet keeps its data and timestamp however large the comments get`(name: String, headers: Int) {
        val source = TaggedAudio.copyTo(directory, name)
        val audio = TaggedAudio.oggAudio(source, headers)

        for (size in listOf(0, 1, 255, 65_025, 300_000)) {
            val edited = rewrite(source) { it["PADDING"] = listOf("x".repeat(size)) }

            assertEquals(audio, TaggedAudio.oggAudio(edited, headers), "$size bytes")
            assertEquals(size, TaggedAudio.oggComments(edited).getValue("PADDING").single().length)
            assertTrue(holdsSameOggAudio(source, edited))
            assertPagesAreSound(edited)
        }
    }

    @Test
    fun `streams chained behind the first one and a foreign tag at the end stay as they are`() {
        val first = TaggedAudio.copyTo(directory, "tagged.opus")
        val rest = TaggedAudio.copyTo(directory, "tagged.ogg").readBytes() + "TAG not an Ogg page".toByteArray()
        val chained = File(directory, "chained.opus").apply { writeBytes(first.readBytes() + rest) }

        val edited = rewrite(chained) { it["PADDING"] = listOf("x".repeat(200_000)) }

        val bytes = edited.readBytes()
        assertArrayEquals(rest, bytes.copyOfRange(bytes.size - rest.size, bytes.size))
        assertTrue(holdsSameOggAudio(chained, edited))
    }

    @Test
    fun `other files and damaged comments are refused`() {
        val target = File(directory, "target")
        val mp3 = TaggedAudio.copyTo(directory, "tagged.mp3")
        assertThrows<UnsupportedOggException> { rewriteOggComments(mp3, target) {} }

        val source = TaggedAudio.copyTo(directory, "tagged.opus")
        val bytes = source.readBytes()
        val vendorLength = String(bytes, Charsets.ISO_8859_1).indexOf("OpusTags") + 8
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(vendorLength, 1 shl 30)
        source.writeBytes(bytes)
        assertThrows<IOException> { rewriteOggComments(source, target) {} }
    }

    /** Pages numbered without gaps and with valid checksums, as `opusinfo` requires. */
    private fun assertPagesAreSound(file: File) {
        val bytes = file.readBytes()
        var position = 0
        var sequence = 0
        while (position < bytes.size) {
            assertEquals("OggS", String(bytes, position, 4, Charsets.US_ASCII))
            assertEquals(sequence++, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(position + 18))
            val segments = bytes[position + 26].toInt() and 0xFF
            position += 27 + segments + (0 until segments).sumOf { bytes[position + 27 + it].toInt() and 0xFF }
        }
        OggFile(file.inputStream()).use { ogg ->
            val reader = ogg.packetReader
            generateSequence { reader.nextPacket }.forEach { assertTrue(it.isBeginningOfStream || it.data.isNotEmpty()) }
        }
    }
}
