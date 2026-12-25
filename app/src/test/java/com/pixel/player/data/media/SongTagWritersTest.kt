package com.pixel.player.data.media

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagTextField
import org.jaudiotagger.tag.id3.AbstractID3v2Frame
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX
import org.jaudiotagger.tag.mp4.field.Mp4TagReverseDnsField
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Edits real files and reads them back. TagLib is an Android library, so MP3 and M4A go through
 * the JAudioTagger fallback here; TagLibTagWriterTest covers them on a device.
 */
class SongTagWritersTest {

    @TempDir
    lateinit var directory: File

    private fun song(name: String) = TaggedAudio.copyTo(directory, name)

    /** The edited copy of [song]; the song itself must stay as it is. */
    private fun edit(song: File, changes: SongTagChanges): File {
        val before = song.readBytes()
        val container = AudioContainer.of(song)
        val copy = File(directory, "edited-${song.nameWithoutExtension}.${container.canonicalExtension}")
        try {
            writeEditedCopy(song, copy, container, changes.validated().getOrThrow())
        } finally {
            assertArrayEquals(before, song.readBytes())
        }
        return copy
    }

    @ParameterizedTest
    @MethodSource("files")
    fun `a new title leaves every other field and all pictures alone`(name: String) {
        val song = song(name)

        val edited = edit(song, SongTagChanges(title = "Yeni ş"))

        assertEquals(TaggedAudio.fields(song) + ("TITLE" to listOf("Yeni ş")), TaggedAudio.fields(edited))
        assertEquals(TaggedAudio.pictures(song), TaggedAudio.pictures(edited))
    }

    @ParameterizedTest
    @MethodSource("files")
    fun `a blank field is removed and a null one is kept`(name: String) {
        val song = song(name)

        val edited = edit(song, SongTagChanges(albumArtist = "", composer = "", trackNumber = 0))

        val removed = setOf("ALBUMARTIST", "COMPOSER", "TRACK", "TRACKTOTAL", "TRACKNUMBER")
        assertEquals(TaggedAudio.fields(song).filterKeys { it !in removed }, TaggedAudio.fields(edited))
    }

    @ParameterizedTest
    @MethodSource("files")
    fun `a new track number keeps the total`(name: String) {
        val edited = edit(song(name), SongTagChanges(trackNumber = 5))

        val fields = TaggedAudio.fields(edited)
        val track = fields["TRACKNUMBER"] ?: fields.getValue("TRACK")
        assertEquals("5/12", if ("TRACKTOTAL" in fields) "${track.single()}/${fields.getValue("TRACKTOTAL").single()}" else track.single())
    }

    @ParameterizedTest
    @ValueSource(strings = ["hires.flac", "tagged.mp3"])
    fun `a new cover replaces the front cover and keeps the back cover`(name: String) {
        val song = song(name)
        val back = TaggedAudio.pictures(song).last()

        val edited = edit(song, SongTagChanges(coverArt = CoverArtUpdate(COVER, "image/png")))

        assertEquals(listOf(3 to COVER.toList(), back), TaggedAudio.pictures(edited))
        assertEquals(TaggedAudio.fields(song), TaggedAudio.fields(edited))
    }

    @ParameterizedTest
    @MethodSource("files")
    fun `a new cover can be added, replaced and removed`(name: String) {
        val added = edit(song(name), SongTagChanges(coverArt = CoverArtUpdate(COVER, "image/png")))
        assertEquals(COVER.toList(), TaggedAudio.pictures(added).first().second)

        val other = COVER.reversedArray()
        val replaced = edit(added.copyAs("added"), SongTagChanges(coverArt = CoverArtUpdate(other, "image/png")))
        assertEquals(TaggedAudio.pictures(added).size, TaggedAudio.pictures(replaced).size)
        assertEquals(other.toList(), TaggedAudio.pictures(replaced).first().second)

        val removed = edit(replaced.copyAs("replaced"), SongTagChanges(coverArt = CoverArtUpdate(isDeletion = true)))
        assertEquals(emptyList<Any>(), TaggedAudio.pictures(removed))
    }

    @ParameterizedTest
    @MethodSource("files")
    fun `the rating is stored in the native field of the format`(name: String) {
        val rating = CustomMetadataChanges(rating = MetadataValueUpdate.Set(4))

        val edited = edit(song(name), SongTagChanges(customMetadata = rating))

        val stored = TaggedAudio.fields(edited).getValue("RATING").single()
        assertEquals(4, decodeRatingFromTag(stored, AudioContainer.of(edited).tagFamily))
    }

    @Test
    fun `a custom field stored in lower case is replaced and removed`() {
        for (name in listOf("tagged.mp3", "tagged.opus", "hires.flac", "tagged.m4a")) {
            val song = song(name)
            if (name == "tagged.m4a") addItunesField(song, "mynote", "note")
            assertEquals(listOf("note"), freeField(song, "MYNOTE"), name)

            val changed = edit(song, custom("MYNOTE", "changed"))
            assertEquals(listOf("changed"), freeField(changed, "MYNOTE"), name)

            val removed = edit(changed.copyAs("removed"), custom("MYNOTE", null))
            assertEquals(emptyList<String>(), freeField(removed, "MYNOTE"), name)
        }
    }

    @Test
    fun `a custom field with a frame of its own replaces that frame`() {
        val edited = edit(song("tagged.mp3"), custom("LABEL", "New label"))

        assertEquals(listOf("New label"), AudioFileIO.read(edited).tag.getAll(FieldKey.RECORD_LABEL))
        assertEquals(emptyList<String>(), freeField(edited, "LABEL"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["tagged.mp3", "tagged.m4a"])
    fun `the displayed DATE is the native release date`(name: String) {
        val changed = edit(song(name), custom("DATE", "2024"))
        val removed = edit(changed.copyAs("dated"), custom("DATE", null))

        assertEquals("2024", AudioFileIO.read(changed).tag.getFirst(FieldKey.YEAR))
        assertEquals(emptyList<String>(), freeField(changed, "DATE"))
        assertEquals("", AudioFileIO.read(removed).tag.getFirst(FieldKey.YEAR))
    }

    @Test
    fun `new lyrics replace every field that holds lyrics`() {
        val song = song("tagged.opus")
        val withOldLyrics = File(directory, "old-lyrics.opus")
        rewriteOggComments(song, withOldLyrics) {
            it["UNSYNCEDLYRICS"] = listOf("old")
            it["lyrics-eng"] = listOf("older")
        }

        val changed = edit(withOldLyrics, SongTagChanges(lyrics = "new"))
        val cleared = edit(withOldLyrics.copyAs("cleared"), SongTagChanges(lyrics = ""))

        val lyrics = TaggedAudio.fields(changed).filterKeys { "LYRICS" in it }
        assertEquals(mapOf("LYRICS" to listOf("new")), lyrics)
        assertEquals(TaggedAudio.fields(song), TaggedAudio.fields(cleared))
    }

    @Test
    fun `a new gain also updates the R128 tag, and an untouched one is never rewritten`() {
        val song = song("tagged.opus")

        val titleOnly = TaggedAudio.fields(edit(song, SongTagChanges(title = "New")))
        val newGain = TaggedAudio.fields(edit(song, SongTagChanges(replayGainTrackGainDb = "-6,5")))

        assertEquals(listOf("-1234"), titleOnly["R128_TRACK_GAIN"])
        assertEquals(null, titleOnly["REPLAYGAIN_TRACK_GAIN"])
        assertEquals(listOf("-6.50 dB"), newGain["REPLAYGAIN_TRACK_GAIN"])
        assertEquals(listOf("-2944"), newGain["R128_TRACK_GAIN"])
    }

    @Test
    fun `a wav with only an INFO list gets its fields into both tags`() {
        val edited = edit(song("info-only.wav"), SongTagChanges(title = "New", lyrics = "Some lyrics"))

        val fields = TaggedAudio.fields(edited)
        assertEquals(listOf("New"), fields["TITLE"])
        assertEquals(listOf("Artist"), fields["ARTIST"])
        assertEquals(listOf("Some lyrics"), fields["LYRICS"])
        assertTrue(edited.readBytes().toString(Charsets.ISO_8859_1).contains("INAM"))
    }

    @Test
    fun `a flac behind an ID3 tag is edited as a flac`() {
        val song = File(directory, "prefixed.flac").apply {
            writeBytes(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 20) + ByteArray(20))
            appendBytes(song("hires.flac").readBytes())
        }

        val edited = edit(song, SongTagChanges(title = "New"))

        assertEquals(AudioContainer.FLAC, AudioContainer.of(song))
        assertEquals(listOf("New"), TaggedAudio.fields(edited)["TITLE"])
        assertEquals(TaggedAudio.pictures(song), TaggedAudio.pictures(edited))
    }

    @Test
    fun `a file is edited as what it is, not as what its name says`() {
        val song = song("tagged.m4a").copyAs("misnamed", extension = "mp3")

        val edited = edit(song, SongTagChanges(title = "New"))

        assertEquals("m4a", edited.extension)
        assertEquals(listOf("New"), TaggedAudio.fields(edited)["TITLE"])
    }

    @Test
    fun `an mp4 whose 64-bit offsets a writer would leave behind is not edited`() {
        val song = song("tagged.m4a")
        useLongChunkOffsets(song)
        assertTrue(holdsSameAudio(song, song, AudioContainer.MP4))

        assertThrows<IOException> { edit(song, SongTagChanges(lyrics = "word ".repeat(2_000))) }
    }

    @Test
    fun `an untouched mp4 field keeps its letter case and is not stored twice`() {
        val song = song("tagged.m4a")
        addItunesField(song, "iTunSMPB", "00000000 00000840")

        val edited = edit(song, SongTagChanges(title = "New"))

        val names = AudioFileIO.read(edited).tag.fields.asSequence().map { it.id }.filter { it.startsWith(ITUNES_PREFIX) }
        assertEquals(listOf(ITUNES_PREFIX + "iTunSMPB"), names.toList())
        assertEquals(listOf("00000000 00000840"), freeField(edited, "ITUNSMPB"))
    }

    private fun addItunesField(song: File, name: String, value: String) = AudioFileIO.read(song).run {
        tag.addField(Mp4TagReverseDnsField(ITUNES_PREFIX + name, "com.apple.iTunes", name, value))
        commit()
    }

    private fun custom(name: String, value: String?) = SongTagChanges(
        customMetadata = CustomMetadataChanges(fields = listOf(CustomMetadataFieldUpdate(name, value)))
    )

    private fun File.copyAs(name: String, extension: String = this.extension): File =
        copyTo(File(directory, "$name.$extension"), overwrite = true)

    /** The values of a field that has no standard frame or key, in any letter case. */
    private fun freeField(file: File, name: String): List<String> = when (file.extension) {
        "opus" -> TaggedAudio.oggComments(file)[name].orEmpty()
        "mp3" -> AudioFileIO.read(file).tag.getFields("TXXX")
            .map { (it as AbstractID3v2Frame).body as FrameBodyTXXX }
            .filter { it.description.equals(name, ignoreCase = true) }
            // ffmpeg ends the value with a NUL.
            .map { it.text.trimEnd('\u0000') }
        else -> AudioFileIO.read(file).tag.fields.asSequence()
            .filter { it.id.removePrefix(ITUNES_PREFIX).equals(name, ignoreCase = true) }
            .map { (it as TagTextField).content }
            .toList()
    }

    /** Turns the 32-bit chunk offsets of [file], whose index is in front of the audio, into 64-bit ones. */
    private fun useLongChunkOffsets(file: File) {
        val bytes = file.readBytes()
        val text = bytes.toString(Charsets.ISO_8859_1)
        fun int32(offset: Int) = ByteBuffer.wrap(bytes).getInt(offset)
        val table = text.indexOf("stco") - 4
        val count = int32(table + 12)
        val added = count * 4
        val parents = listOf("moov", "trak", "mdia", "minf", "stbl").map { text.indexOf(it) - 4 }
        val edited = ByteArrayOutputStream()
        DataOutputStream(edited).run {
            write(bytes, 0, table)
            writeInt(int32(table) + added)
            writeBytes("co64")
            write(bytes, table + 8, 8)
            repeat(count) { writeLong(int32(table + 16 + 4 * it).toLong() + added) }
            val end = table + int32(table)
            write(bytes, end, bytes.size - end)
        }
        file.writeBytes(edited.toByteArray())
        RandomAccessFile(file, "rw").use { output ->
            parents.forEach { box ->
                output.seek(box.toLong())
                output.writeInt(int32(box) + added)
            }
        }
    }

    companion object {
        @JvmStatic
        fun files() = TaggedAudio.FILES

        private const val ITUNES_PREFIX = "----:com.apple.iTunes:"

        /** Larger than one Ogg page can hold. */
        private val COVER = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) +
            ByteArray(100_000) { (it * 31).toByte() }
    }
}
