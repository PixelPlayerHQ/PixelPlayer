package com.pixel.player.data.media

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.os.StatFs
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.slot
import io.mockk.unmockkConstructor
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

class SongMetadataEditorTest {

    @TempDir
    lateinit var directory: File

    private lateinit var song: File
    private lateinit var original: ByteArray
    private var freeBytes = 1L shl 40
    /** The path MediaStore has for the edited song id. */
    private lateinit var mediaStorePath: String

    private val dao = mockk<MusicDao>(relaxed = true)
    private val preferences = mockk<UserPreferencesRepository>(relaxed = true) {
        every { artistDelimitersFlow } returns flowOf(listOf(";"))
        every { artistWordDelimitersFlow } returns flowOf(emptyList())
        every { extractArtistsFromTitleFlow } returns flowOf(false)
    }
    private lateinit var editor: SongMetadataEditor

    @BeforeEach
    fun setUp() {
        song = TaggedAudio.copyTo(File(directory, "Download").apply { mkdirs() }, "tagged.opus")
        original = song.readBytes()
        mediaStorePath = song.path
        mockkConstructor(StatFs::class)
        every { anyConstructed<StatFs>().availableBytes } answers { freeBytes }
        val resolver = mockk<ContentResolver>(relaxed = true) {
            every { query(any(), any(), any<String>(), any(), any()) } answers {
                mockk<Cursor>(relaxed = true) {
                    every { moveToFirst() } returns true
                    every { getString(any()) } answers { mediaStorePath }
                }
            }
        }
        val context = mockk<Context>(relaxed = true) {
            every { contentResolver } returns resolver
            every { cacheDir } returns File(directory, "cache").apply { mkdirs() }
            every { filesDir } returns File(directory, "files").apply { mkdirs() }
        }
        editor = SongMetadataEditor(context, dao, preferences)
    }

    @AfterEach
    fun tearDown() = unmockkConstructor(StatFs::class)

    private suspend fun edit(changes: SongTagChanges) = editor.editSongMetadata(7L, song.path, changes)

    private fun workingFiles() = File(directory, "cache").walk().plus(File(directory, "files").walk())
        .filter { it.isFile }.toList()

    @Test
    fun `the song keeps its file, which MediaStore knows it by, and no copy stays behind`() = runTest {
        fun fileKey() = Files.readAttributes(song.toPath(), BasicFileAttributes::class.java).fileKey()
        val key = fileKey()

        val result = edit(SongTagChanges(title = "New"))

        assertEquals(null, result.error, result.errorMessage)
        assertEquals(listOf("New"), TaggedAudio.fields(song)["TITLE"])
        assertEquals(listOf("Composer"), TaggedAudio.fields(song)["COMPOSER"])
        assertEquals(key, fileKey())
        assertEquals(listOf(song), song.parentFile?.listFiles()?.toList())
        assertEquals(emptyList<File>(), workingFiles())
    }

    @Test
    fun `the library gets the changed fields only`() = runTest {
        edit(SongTagChanges(genre = "Jazz"))

        coVerify(exactly = 1) {
            dao.updateSongMetadataAndArtistLinks(7L, null, null, null, null, null, "Jazz", null, null)
        }
        coVerify(exactly = 0) { dao.updateSongAlbumArt(any(), any()) }
    }

    @Test
    fun `a new artist is linked, one per name in the field`() = runTest {
        val refs = slot<List<ArtistRef>>()

        edit(SongTagChanges(artist = "One; Two"))

        coVerify {
            dao.updateSongMetadataAndArtistLinks(7L, null, "One; Two", capture(refs), null, null, null, null, null)
        }
        assertEquals(listOf("One" to true, "Two" to false), refs.captured.map { it.name to it.isPrimary })
    }

    @Test
    fun `a full disk leaves the song as it was`() = runTest {
        freeBytes = 1_000

        val result = edit(SongTagChanges(title = "New"))

        assertEquals(MetadataEditError.NO_SPACE, result.error)
        assertArrayEquals(original, song.readBytes())
        assertEquals(emptyList<File>(), workingFiles())
        coVerify(exactly = 0) {
            dao.updateSongMetadataAndArtistLinks(any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `a song id that now belongs to another file is not written`() = runTest {
        val other = TaggedAudio.copyTo(File(directory, "Music").apply { mkdirs() }, "tagged.opus")
        mediaStorePath = other.path

        val result = edit(SongTagChanges(title = "New"))

        assertEquals(MetadataEditError.LIBRARY_OUTDATED, result.error)
        assertArrayEquals(original, song.readBytes())
        assertArrayEquals(original, other.readBytes())
    }

    @Test
    fun `a damaged file is refused and left alone`() = runTest {
        val damaged = original.copyOf(60)
        song.writeBytes(damaged)

        val result = edit(SongTagChanges(title = "New"))

        assertEquals(MetadataEditError.TAG_WRITE_FAILED, result.error)
        assertArrayEquals(damaged, song.readBytes())
    }

    @Test
    fun `saving without changes does not touch the file`() = runTest {
        song.setLastModified(1_000_000_000_000L)

        assertTrue(edit(SongTagChanges()).success)

        assertEquals(1_000_000_000_000L, song.lastModified())
    }
}
