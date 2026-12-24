package com.pixel.player.data.media

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FrontCoverReaderTest {

    @TempDir
    lateinit var directory: File

    private class Picture(val type: Int, val bytes: ByteArray)

    private val mimeType = "image/jpeg"

    private val booklet = Picture(type = 5, bytes = ByteArray(300_000) { 5 })
    private val back = Picture(type = 4, bytes = ByteArray(700) { 4 })

    /** Holds every byte value, and 0xFF both before a zero and before what looks like audio. */
    private val front = Picture(
        type = 3,
        bytes = byteArrayOf(-1, 0, -1, -32, -1, 0, 0) + ByteArray(5_000) { it.toByte() }
    )

    private fun file(bytes: ByteArray) = File.createTempFile("song", null, directory).apply { writeBytes(bytes) }

    private fun cover(bytes: ByteArray, maxBytes: Int = 1_000_000): ByteArray? =
        FrontCoverReader.read(file(bytes), maxBytes)?.bytes

    private fun formats(vararg pictures: Picture): Map<String, ByteArray> = mapOf(
        "FLAC" to flac(*pictures),
        "FLAC after an ID3 tag" to id3(4) + flac(*pictures),
        "ID3v2.2" to id3(2, *pictures),
        "ID3v2.3" to id3(3, *pictures),
        "ID3v2.3 unsynchronized" to id3(3, *pictures, isUnsynchronized = true),
        "ID3v2.4" to id3(4, *pictures),
        "ID3v2.4 unsynchronized" to id3(4, *pictures, isUnsynchronized = true),
        "ID3v2.4 by iTunes" to id3(4, *pictures, hasSynchsafeFrameSizes = false),
        "Vorbis" to ogg(byteArrayOf(3) + latin1("vorbis"), *pictures),
        "Opus" to ogg(latin1("OpusTags"), *pictures),
    )

    @Test
    fun `the front cover is found behind other pictures, which may be of any size`() {
        formats(booklet, back, front, booklet).forEach { (format, bytes) ->
            val cover = FrontCoverReader.read(file(bytes), 10_000)

            assertThat(format to cover?.bytes?.contentEquals(front.bytes)).isEqualTo(format to true)
            // ID3v2.2 has no MIME types.
            assertThat(cover?.mimeType).isEqualTo(mimeType.takeIf { format != "ID3v2.2" })
        }
    }

    @Test
    fun `without a front cover the first picture is used`() {
        formats(back, booklet).forEach { (format, bytes) ->
            assertThat(format to cover(bytes)?.contentEquals(back.bytes)).isEqualTo(format to true)
        }
    }

    @Test
    fun `a cover above the limit is not loaded`() {
        formats(front, back).forEach { (format, bytes) ->
            assertThat(format to cover(bytes, maxBytes = 1_000)).isEqualTo(format to null)
        }
    }

    @Test
    fun `files without pictures have no cover`() {
        formats().forEach { (format, bytes) -> assertThat(format to cover(bytes)).isEqualTo(format to null) }
        assertThat(cover(ByteArray(0))).isNull()
        assertThat(cover(ByteArray(100) { 1 })).isNull()
    }

    @Test
    fun `a file cut off in its pictures has no cover`() {
        formats(front, booklet).forEach { (format, bytes) ->
            assertThat(format to cover(bytes.copyOf(bytes.size / 2))).isEqualTo(format to null)
        }
    }

    private fun latin1(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    private fun int(value: Int, bytes: Int = 4) = ByteArray(bytes) { (value ushr (8 * (bytes - 1 - it))).toByte() }

    private fun littleEndian(value: Int) = int(value).reversedArray()

    private fun synchsafe(value: Int) = ByteArray(4) { (value ushr (7 * (3 - it)) and 0x7F).toByte() }

    private fun flacPicture(picture: Picture): ByteArray =
        int(picture.type) + int(mimeType.length) + latin1(mimeType) +
            int(4) + latin1("Page") + ByteArray(16) + int(picture.bytes.size) + picture.bytes

    private fun flac(vararg pictures: Picture): ByteArray {
        val blocks = listOf(0 to ByteArray(34)) + pictures.map { 6 to flacPicture(it) } + (1 to ByteArray(10))
        return blocks.foldIndexed(latin1("fLaC")) { index, file, (type, content) ->
            val lastFlag = if (index == blocks.lastIndex) 0x80 else 0
            file + byteArrayOf((type or lastFlag).toByte()) + int(content.size, bytes = 3) + content
        }
    }

    private fun unsynchronized(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        bytes.forEachIndexed { index, byte ->
            output.write(byte.toInt())
            val next = bytes.getOrNull(index + 1)?.toInt()?.and(0xFF)
            if (byte.toInt() == -1 && (next == null || next == 0 || next >= 0xE0)) output.write(0)
        }
        return output.toByteArray()
    }

    private fun id3(
        version: Int,
        vararg pictures: Picture,
        isUnsynchronized: Boolean = false,
        hasSynchsafeFrameSizes: Boolean = true,
    ): ByteArray {
        fun frame(id: String, content: ByteArray): ByteArray = when (version) {
            2 -> latin1(id) + int(content.size, bytes = 3) + content
            3 -> latin1(id) + int(content.size) + ByteArray(2) + content
            else -> {
                val stored = if (isUnsynchronized) unsynchronized(content) else content
                val size = if (hasSynchsafeFrameSizes) synchsafe(stored.size) else int(stored.size)
                latin1(id) + size + byteArrayOf(0, if (isUnsynchronized) 2 else 0) + stored
            }
        }

        val title = frame(if (version == 2) "TT2" else "TIT2", byteArrayOf(0) + latin1("Title"))
        val frames = pictures.fold(title) { tag, picture ->
            tag + if (version == 2) {
                frame("PIC", byteArrayOf(0) + latin1("JPG") + picture.type.toByte() + latin1("Page\u0000") + picture.bytes)
            } else {
                // A UTF-16 description ends with two zeros.
                val description = byteArrayOf(-1, -2) + "Page".toByteArray(Charsets.UTF_16LE) + ByteArray(2)
                val content = byteArrayOf(1) + latin1(mimeType + "\u0000") + picture.type.toByte() +
                    description + picture.bytes
                frame("APIC", content)
            }
        } + ByteArray(64)
        val isWholeTagUnsynchronized = isUnsynchronized && version < 4
        val stored = if (isWholeTagUnsynchronized) unsynchronized(frames) else frames
        val flags = (if (isUnsynchronized) 0x80 else 0).toByte()
        return latin1("ID3") + byteArrayOf(version.toByte(), 0, flags) + synchsafe(stored.size) + stored
    }

    private fun ogg(tagsMagic: ByteArray, vararg pictures: Picture): ByteArray {
        val comments = listOf("TITLE=Title") +
            pictures.map { "metadata_block_picture=" + Base64.getEncoder().encodeToString(flacPicture(it)) }
        val tags = comments.fold(tagsMagic + littleEndian(6) + latin1("vendor") + littleEndian(comments.size)) { packet, it ->
            packet + littleEndian(it.length) + latin1(it)
        }
        val segments = listOf(ByteArray(30), tags, ByteArray(255)).flatMap { packet ->
            List(packet.size / 255 + 1) { packet.copyOfRange(it * 255, minOf(packet.size, (it + 1) * 255)) }
        }
        val output = ByteArrayOutputStream()
        segments.chunked(255).forEachIndexed { page, content ->
            // Another stream's page in between belongs to none of the packets.
            for ((serial, body) in listOf(7 to content, 8 to listOf(ByteArray(9) { 9 }))) {
                output.write(latin1("OggS") + ByteArray(10) + int(serial) + int(page) + ByteArray(4))
                output.write(body.size)
                body.forEach { output.write(it.size) }
                body.forEach(output::write)
            }
        }
        return output.toByteArray()
    }
}
