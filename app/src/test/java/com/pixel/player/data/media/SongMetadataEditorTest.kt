package com.pixel.player.data.media

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.os.StatFs
import com.pixel.player.data.database.LyricsDao
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.slot
import io.mockk.unmockkConstructor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
    private val lyricsDao = mockk<LyricsDao>(relaxed = true) {
        coEvery { getLyrics(any()) } returns null
    }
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
        editor = SongMetadataEditor(context, dao, lyricsDao, preferences)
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
    fun `an edit whose write was cut off reaches the library once the file is restored`() = runTest {
        val edited = TaggedAudio.copyTo(File(directory, "edited").apply { mkdirs() }, "tagged.ogg")
        val editedBytes = edited.readBytes()
        // What a killed process leaves behind: the staged copy, its record and a cut-off song.
        PendingWriteBackStore(File(directory, "files/metadata_recovery")).stage(
            edited,
            WriteBackTarget(7L, song.path),
            LibraryEdit(SongTagChanges(title = "Yeni ş", genre = "", lyrics = "One\nTwo"), savedLyricsHash = 0)
        )
        song.writeBytes(editedBytes.copyOf(1_000))
        coEvery { dao.getSongByIdOnce(7L) } returns mockk(relaxed = true) { every { filePath } returns song.path }

        val result = editor.resumeInterruptedWriteBacks()

        assertEquals(1, result.restored)
        assertArrayEquals(editedBytes, song.readBytes())
        coVerify(exactly = 1) {
            dao.updateSongMetadataAndArtistLinks(7L, "Yeni ş", null, null, null, null, "", null, null)
        }
        coVerify(exactly = 1) { lyricsDao.insertUserChoice(match { it.songId == 7L && it.content == "One\nTwo" }) }
        assertEquals(emptyList<File>(), workingFiles())
    }

    @Test
    fun `a restored file does not change how the library has its lyrics`() = runTest {
        val picked = LyricsEntity(7L, "[00:01.00]One\n[00:02.00]Two\n", isSynced = true, source = LyricsOrigin.PICKED)
        coEvery { lyricsDao.getLyrics(7L) } returns picked
        coEvery { dao.getSongByIdOnce(7L) } returns mockk(relaxed = true) { every { filePath } returns song.path }
        suspend fun restoreEditOf(lyrics: String) {
            PendingWriteBackStore(File(directory, "files/metadata_recovery")).stage(
                TaggedAudio.copyTo(File(directory, "edited").apply { mkdirs() }, "tagged.ogg"),
                WriteBackTarget(7L, song.path),
                LibraryEdit(SongTagChanges(lyrics = lyrics), savedLyricsHash = picked.content.hashCode())
            )
            song.writeBytes(ByteArray(0))
            assertEquals(1, editor.resumeInterruptedWriteBacks().restored)
        }

        // Picked lyrics are in the library before they are written into the file.
        restoreEditOf(picked.content.trim())
        coVerify(exactly = 0) { lyricsDao.insertUserChoice(any()) }

        // A fixed typo leaves the times, and so the offset the user set for them.
        restoreEditOf("[00:01.00]One\n[00:02.00]Too")
        coVerify(exactly = 1) { lyricsDao.insertUserChoice(match { it.content.endsWith("Too") }) }
        coVerify(exactly = 0) { preferences.setLyricsSyncOffset(any(), any()) }

        restoreEditOf("[00:05.00]Other")
        coVerify(exactly = 1) { preferences.setLyricsSyncOffset("7", 0) }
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

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a player hears of a song only when its file was written`() = runTest {
        val rewritten = mutableListOf<Long>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { editor.rewrittenSongs.toList(rewritten) }

        edit(SongTagChanges())
        freeBytes = 1_000
        edit(SongTagChanges(title = "New"))
        assertEquals(emptyList<Long>(), rewritten)

        freeBytes = 1L shl 40
        edit(SongTagChanges(title = "New"))
        assertEquals(listOf(7L), rewritten)
    }

    @Test
    fun `saving without changes does not touch the file`() = runTest {
        song.setLastModified(1_000_000_000_000L)

        assertTrue(edit(SongTagChanges()).success)

        assertEquals(1_000_000_000_000L, song.lastModified())
    }
}
