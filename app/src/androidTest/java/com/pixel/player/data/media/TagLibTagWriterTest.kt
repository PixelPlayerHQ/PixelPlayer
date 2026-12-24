package com.pixel.player.data.media

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.mp4.field.Mp4TagReverseDnsField
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

/** The writer for MP3, M4A and WAV needs TagLib's native library; SongTagWritersTest covers the others. */
@RunWith(AndroidJUnit4::class)
class TagLibTagWriterTest {

    @get:Rule
    val directory = TemporaryFolder()

    private lateinit var songs: List<File>

    @Before
    fun copySongs() {
        songs = listOf("tagged.mp3", "tagged.m4a", "info-only.wav").map(::copyAsset)
    }

    private fun copyAsset(name: String): File = directory.newFile(name).also { file ->
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assets.open(name).use { input -> file.outputStream().use(input::copyTo) }
    }

    @Test
    fun aNewTitleLeavesEveryOtherFieldAndAllPicturesAlone() {
        for (song in songs) {
            val edited = edit(song, SongTagChanges(title = "Yeni ş"))

            assertThat(fields(edited)).isEqualTo(fields(song) + ("TITLE" to listOf("Yeni ş")))
            assertThat(pictures(edited)).isEqualTo(pictures(song))
        }
    }

    @Test
    fun aBlankFieldIsRemovedAndATrackNumberKeepsItsTotal() {
        val song = songs.first()

        val edited = edit(song, SongTagChanges(composer = "", trackNumber = 5))

        assertThat(fields(edited)).isEqualTo(fields(song) - "COMPOSER" + ("TRACKNUMBER" to listOf("5/12")))
    }

    @Test
    fun aNewCoverReplacesOnlyTheFrontCover() {
        val song = songs.first()
        val cover = ByteArray(50_000) { it.toByte() }

        val edited = edit(song, SongTagChanges(coverArt = CoverArtUpdate(cover, "image/png")))

        val (front, back) = pictures(edited)
        assertThat(front.pictureType).isEqualTo("Front Cover")
        assertThat(front.data).isEqualTo(cover)
        assertThat(back).isEqualTo(pictures(song).last())
    }

    @Test
    fun aCoverInAWavKeepsItsFields() {
        val song = songs.last()
        val cover = ByteArray(50_000) { it.toByte() }

        val edited = edit(song, SongTagChanges(title = "New", coverArt = CoverArtUpdate(cover, "image/png")))

        assertThat(pictures(edited).map { it.data.toList() }).containsExactly(cover.toList())
        assertThat(fields(edited)).isEqualTo(fields(song) + ("TITLE" to listOf("New")))
        // The editor shows what this reads after the audio properties.
        assertThat(AudioMetadataReader.read(edited, readArtwork = false)?.artists).containsExactly("Artist")
    }

    @Test
    fun aRatingAndACustomFieldAreWrittenTogether() {
        val changes = CustomMetadataChanges(
            rating = MetadataValueUpdate.Set(4),
            fields = listOf(CustomMetadataFieldUpdate("LABEL", "New label"))
        )
        for (song in songs) {
            val edited = edit(song, SongTagChanges(customMetadata = changes))

            assertThat(fields(edited)["LABEL"]).containsExactly("New label")
            assertThat(AudioMetadataReader.read(edited, readCustomMetadata = true)?.rating).isEqualTo(4)
        }
    }

    @Test
    fun aFragmentedMp4KeepsItsRatingWithTheOtherFields() {
        val song = copyAsset("fragmented.m4a")
        fun changes(title: String, rating: MetadataValueUpdate<Int>) =
            SongTagChanges(title = title, customMetadata = CustomMetadataChanges(rating = rating))

        val rated = edit(song, changes("New", MetadataValueUpdate.Set(4))).copyTo(song, overwrite = true)

        assertThat(fields(rated)["TITLE"]).containsExactly("New")
        assertThat(AudioMetadataReader.read(rated, readCustomMetadata = true)?.rating).isEqualTo(4)

        val cleared = edit(rated, changes("Newer", MetadataValueUpdate.Clear))

        assertThat(fields(cleared)["TITLE"]).containsExactly("Newer")
        assertThat(AudioMetadataReader.read(cleared, readCustomMetadata = true)?.rating).isNull()
    }

    @Test
    fun mixedCaseItunesFieldsAreKeptAsTheyAreOrReplaced() {
        val song = songs[1]
        AudioFileIO.read(song).run {
            for ((name, value) in listOf("iTunSMPB" to "gapless", "mynote" to "old")) {
                tag.addField(Mp4TagReverseDnsField(ITUNES_PREFIX + name, "com.apple.iTunes", name, value))
            }
            commit()
        }

        val edited = edit(
            song,
            SongTagChanges(customMetadata = CustomMetadataChanges(fields = listOf(CustomMetadataFieldUpdate("MYNOTE", "new"))))
        )

        val names = AudioFileIO.read(edited).tag.fields.asSequence().map { it.id }.filter { it.startsWith(ITUNES_PREFIX) }
        assertThat(names.toList()).containsExactly(ITUNES_PREFIX + "iTunSMPB", ITUNES_PREFIX + "MYNOTE")
        assertThat(fields(edited)["MYNOTE"]).containsExactly("new")
    }

    private fun edit(song: File, changes: SongTagChanges): File {
        val copy = File(directory.root, "edited.${song.extension}")
        writeEditedCopy(song, copy, AudioContainer.of(song), changes.validated().getOrThrow())
        return copy
    }

    private fun fields(file: File): Map<String, List<String>> = open(file) { fd ->
        checkNotNull(TagLib.getMetadata(fd, readPictures = false)).propertyMap.mapValues { it.value.toList() }
    }

    private fun pictures(file: File): List<Picture> = open(file) { TagLib.getPictures(it).toList() }

    private fun <T> open(file: File, read: (Int) -> T): T =
        read(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).detachFd())

    private companion object {
        const val ITUNES_PREFIX = "----:com.apple.iTunes:"
    }
}
