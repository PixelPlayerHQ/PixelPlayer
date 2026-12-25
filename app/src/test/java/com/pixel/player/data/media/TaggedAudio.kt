package com.pixel.player.data.media

import org.gagravarr.ogg.OggFile
import org.gagravarr.ogg.OggPacket
import org.gagravarr.ogg.OggPacketReader
import org.gagravarr.opus.OpusFile
import org.gagravarr.vorbis.VorbisFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import java.io.File
import java.io.FileInputStream
import java.util.Base64

/**
 * Small real files, made with ffmpeg: a tone tagged with title "Old", artist, album, album
 * artist, composer, genre "Rock", track 3/12, disc 1/2 and, where the format has free names, a
 * "note" under MYNOTE. The MP3 and the 192 kHz FLAC hold a front and a back cover, in that order.
 */
internal object TaggedAudio {
    val FILES = listOf("tagged.opus", "tagged.ogg", "hires.flac", "tagged.mp3", "tagged.m4a")

    fun copyTo(directory: File, name: String): File = File(directory, name).also { file ->
        checkNotNull(javaClass.getResourceAsStream("/tagged-audio/$name")).use { input ->
            file.outputStream().use(input::copyTo)
        }
    }

    /** The fields every format is compared by, read without the code under test. */
    fun fields(file: File): Map<String, List<String>> = when (file.extension) {
        "opus", "ogg" -> oggComments(file).filterKeys { it !in OGG_PICTURE_KEYS }
        else -> {
            val tag = AudioFileIO.read(file).tag
            FIELD_KEYS.mapValues { (_, key) -> tag.values(key) }.filterValues { it.isNotEmpty() }
        }
    }

    fun oggComments(file: File): Map<String, List<String>> = if (file.extension == "opus") {
        OpusFile(file).use { it.tags.allComments }
    } else {
        VorbisFile(file).use { it.comment.allComments }
    }.mapKeys { it.key.uppercase() }

    /** The type and the image of every embedded picture. */
    fun pictures(file: File): List<Pair<Int, List<Byte>>> = when (file.extension) {
        "opus", "ogg" -> oggComments(file)["METADATA_BLOCK_PICTURE"].orEmpty().map { text ->
            val block = java.nio.ByteBuffer.wrap(Base64.getDecoder().decode(text))
            val type = block.getInt()
            repeat(2) { block.position(block.getInt() + block.position()) }
            block.position(block.position() + 16)
            type to ByteArray(block.getInt()).also { block.get(it) }.toList()
        }
        else -> AudioFileIO.read(file).tag.artworkList.map { it.pictureType to it.binaryData.toList() }
    }

    /** The packets behind the headers with their timestamps, for the first stream in the file. */
    fun oggAudio(file: File, headerPackets: Int): List<Pair<Long, List<Byte>>> =
        OggFile(FileInputStream(file)).use { ogg ->
            val reader: OggPacketReader = ogg.packetReader
            generateSequence<OggPacket> { reader.nextPacket }
                .toList()
                .drop(headerPackets)
                .map { it.granulePosition to it.data.toList() }
        }

    private fun Tag.values(key: FieldKey): List<String> = getAll(key).filter { it.isNotBlank() }

    private val OGG_PICTURE_KEYS = setOf("METADATA_BLOCK_PICTURE")

    private val FIELD_KEYS = mapOf(
        "TITLE" to FieldKey.TITLE,
        "ARTIST" to FieldKey.ARTIST,
        "ALBUM" to FieldKey.ALBUM,
        "ALBUMARTIST" to FieldKey.ALBUM_ARTIST,
        "COMPOSER" to FieldKey.COMPOSER,
        "GENRE" to FieldKey.GENRE,
        "LYRICS" to FieldKey.LYRICS,
        "TRACK" to FieldKey.TRACK,
        "TRACKTOTAL" to FieldKey.TRACK_TOTAL,
        "DISC" to FieldKey.DISC_NO,
        "DISCTOTAL" to FieldKey.DISC_TOTAL,
        "RATING" to FieldKey.RATING
    )
}
