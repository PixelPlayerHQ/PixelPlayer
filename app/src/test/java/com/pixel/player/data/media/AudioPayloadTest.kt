package com.pixel.player.data.media

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.nio.ByteBuffer

class AudioPayloadTest {

    @TempDir
    lateinit var directory: File

    private fun holdsSameAudio(song: File, copy: ByteArray): Boolean = holdsSameAudio(
        song, File(directory, "copy").apply { writeBytes(copy) }, AudioContainer.of(song)
    )

    @ParameterizedTest
    @ValueSource(strings = ["hires.flac", "tagged.mp3", "tagged.m4a", "info-only.wav", "tagged.opus", "tagged.ogg"])
    fun `a copy that was cut short does not hold the same audio`(name: String) {
        val song = TaggedAudio.copyTo(directory, name)
        val bytes = song.readBytes()

        assertTrue(holdsSameAudio(song, bytes))
        for (length in listOf(0, 10, bytes.size / 2, bytes.size - 1)) {
            // An Ogg file without its headers cannot even be compared.
            val isSame = runCatching { holdsSameAudio(song, bytes.copyOf(length)) }.getOrDefault(false)
            assertFalse(isSame, "$length of ${bytes.size} bytes")
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["hires.flac", "tagged.mp3", "tagged.m4a", "info-only.wav", "tagged.opus", "tagged.ogg"])
    fun `a changed audio byte is noticed`(name: String) {
        val song = TaggedAudio.copyTo(directory, name)
        val changed = song.readBytes().also { it[it.size - 5]++ }

        assertFalse(holdsSameAudio(song, changed))
    }

    @Test
    fun `an mp4 whose offsets miss the moved audio is noticed`() {
        val song = TaggedAudio.copyTo(directory, "tagged.m4a")
        val bytes = song.readBytes()
        val table = String(bytes, Charsets.ISO_8859_1).indexOf("stco") + 12
        ByteBuffer.wrap(bytes).run { putInt(table, getInt(table) + 1) }

        assertFalse(holdsSameAudio(song, bytes))
    }

    @Test
    fun `tags appended to an mp3 do not count as audio`() {
        val song = TaggedAudio.copyTo(directory, "tagged.mp3")
        val id3v1 = "TAG".toByteArray() + ByteArray(125)

        assertTrue(holdsSameAudio(song, song.readBytes() + id3v1))
        assertFalse(holdsSameAudio(song, song.readBytes() + ByteArray(128)))
    }
}
