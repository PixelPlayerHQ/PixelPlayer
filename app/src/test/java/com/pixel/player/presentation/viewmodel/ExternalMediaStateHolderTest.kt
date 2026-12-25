package com.pixel.player.presentation.viewmodel

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.pixel.player.data.media.AudioMetadataReader
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException

class ExternalMediaStateHolderTest {

    @TempDir
    lateinit var storage: File

    private val resolver = mockk<ContentResolver>()
    private val context = mockk<Context>()
    private val musicRepository = mockk<MusicRepository>()
    private val preferences = mockk<UserPreferencesRepository>()
    private val holder = ExternalMediaStateHolder(context, musicRepository, preferences)

    private val cache get() = File(storage, "cache")

    @BeforeEach
    fun setUp() {
        every { context.contentResolver } returns resolver
        every { context.cacheDir } returns cache
        every { resolver.query(any(), any(), any(), any(), any()) } returns null
        every { resolver.openInputStream(any()) } answers { ByteArrayInputStream(firstArg<Uri>().toString().toByteArray()) }
        every { resolver.getType(any()) } returns "audio/mpeg"
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns emptyList()
        coEvery { musicRepository.getSongByPath(any()) } returns null
        coEvery { preferences.getPlaybackQueueSnapshotOnce() } returns null

        mockkObject(AudioMetadataReader)
        every { AudioMetadataReader.read(any()) } returns null
        mockkStatic(DocumentsContract::class, MediaStore::class, Uri::class)
        every { DocumentsContract.isDocumentUri(any(), any()) } returns false
        every { Uri.fromFile(any()) } answers { uri("file://${firstArg<File>().path}") }
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    private fun uri(address: String): Uri = mockk {
        every { this@mockk.toString() } returns address
        every { scheme } returns address.substringBefore(':')
        every { path } returns address.substringAfter("://").let { "/" + it.substringAfter('/') }
        every { lastPathSegment } returns address.substringAfterLast('/')
    }

    /** What a provider answers; a column can be there without a value. */
    private fun cursor(vararg rows: Map<String, Any?>): Cursor {
        val columns = rows.flatMap { it.keys }.distinct()
        var position = -1
        val value = { index: Int -> rows[position][columns[index]] }
        return mockk(relaxed = true) {
            every { getColumnIndex(any()) } answers { columns.indexOf(firstArg()) }
            every { getColumnIndexOrThrow(any()) } answers { columns.indexOf(firstArg()) }
            every { moveToFirst() } answers { position = 0; rows.isNotEmpty() }
            every { moveToNext() } answers { ++position < rows.size }
            every { moveToPosition(any()) } answers { position = firstArg(); position in rows.indices }
            every { this@mockk.isNull(any()) } answers { value(firstArg()) == null }
            every { getString(any()) } answers { value(firstArg())?.toString() }
            every { getLong(any()) } answers { (value(firstArg()) as? Number)?.toLong() ?: 0L }
        }
    }

    private fun answer(uri: Uri, vararg rows: Map<String, Any?>) {
        every { resolver.query(uri, any(), any(), any(), any()) } answers { cursor(*rows) }
    }

    private fun answerFolder(vararg rows: Map<String, Any?>) {
        every { resolver.query(any(), any(), match { it.contains("bucket_id") }, any(), any()) } answers { cursor(*rows) }
    }

    private fun storedFile(name: String) = File(storage, name).apply { writeText(name) }

    private fun librarySong(id: Long, path: String = "/music/$id.mp3") = Song.emptySong().copy(
        id = "$id", title = "Library $id", path = path, contentUriString = "content://media/external/audio/media/$id"
    )

    @Test
    fun `documents whose provider leaves the id empty do not share one`() = runTest {
        val first = uri("content://com.android.externalstorage.documents/document/primary%3AA.mp3")
        val second = uri("content://com.android.externalstorage.documents/document/primary%3AB.mp3")
        answer(first, mapOf("_id" to null, "_display_name" to "A.mp3", "track" to null))
        answer(second, mapOf("_id" to null, "_display_name" to "B.mp3", "track" to null))

        val a = holder.openSong(first)!!.song
        val b = holder.openSong(second)!!.song

        assertEquals("external:$first", a.id)
        assertEquals("external:$second", b.id)
        assertNotEquals(a.path, b.path)
        assertEquals(a.id, holder.openSong(first)!!.song.id)
    }

    @Test
    fun `an id from another provider is not taken for a library id`() = runTest {
        val shared = uri("content://com.example.files/42")
        answer(shared, mapOf("_id" to 42L, "_display_name" to "A.mp3"))
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns listOf(librarySong(42))

        assertEquals("external:$shared", holder.openSong(shared)!!.song.id)
    }

    @Test
    fun `a system sound does not get the id of the song with its number`() = runTest {
        val sound = uri("content://media/internal/audio/media/42")
        val file = storedFile("sound.ogg")
        answer(sound, mapOf("_data" to file.path))
        coEvery { musicRepository.getSongsByIdsOnce(listOf("42")) } returns listOf(librarySong(42))

        assertEquals("external:$sound", holder.openSong(sound)!!.song.id)
    }

    @Test
    fun `a document of a library song is that song and its file is not read`() = runTest {
        val document = uri("content://com.android.externalstorage.documents/document/primary%3AA.mp3")
        val item = uri("content://media/external_primary/file/42")
        val file = storedFile("A.mp3")
        every { DocumentsContract.isDocumentUri(any(), document) } returns true
        every { MediaStore.getMediaUri(any(), document) } returns item
        answer(item, mapOf("_data" to file.path, "bucket_id" to 7L))
        val song = librarySong(42, file.path)
        coEvery { musicRepository.getSongsByIdsOnce(listOf("42")) } returns listOf(song)

        assertEquals(song, holder.openSong(document)!!.song)
        verify(exactly = 0) { resolver.openInputStream(any()) }
        verify(exactly = 0) { AudioMetadataReader.read(any()) }
    }

    @Test
    fun `a MediaStore file the library leaves out has one id however it is opened`() = runTest {
        val file = storedFile("A.mp3")
        val addresses = listOf(
            "content://media/external/audio/media/42",
            "content://media/external_primary/audio/media/42",
            "content://media/external_primary/file/42"
        ).map(::uri)
        addresses.forEach { answer(it, mapOf("_data" to file.path)) }

        val ids = addresses.map { holder.openSong(it)!!.song.id }.distinct()

        assertEquals(listOf("external:content://media/external/audio/media/42"), ids)
        verify(exactly = 0) { resolver.openInputStream(any()) }
    }

    @Test
    fun `a file that cannot be read opens nothing and leaves no copy`() = runTest {
        val missing = uri("content://com.example.files/missing.mp3")
        every { resolver.openInputStream(missing) } throws FileNotFoundException()
        val denied = uri("content://com.example.files/denied.mp3")
        every { resolver.openInputStream(denied) } throws SecurityException()
        val empty = uri("content://com.example.files/empty.mp3")
        every { resolver.openInputStream(empty) } returns ByteArrayInputStream(ByteArray(0))

        assertNull(holder.openSong(missing))
        assertNull(holder.openSong(denied))
        assertNull(holder.openSong(empty))
        assertEquals(emptyList<File>(), File(cache, "external_audio").listFiles().orEmpty().toList())
    }

    @Test
    fun `an empty file on the device opens nothing, even one the library lists`() = runTest {
        val item = uri("content://media/external/audio/media/42")
        val file = File(storage, "empty.mp3").apply { createNewFile() }
        answer(item, mapOf("_data" to file.path, "bucket_id" to 7L))
        every { resolver.openInputStream(item) } returns ByteArrayInputStream(ByteArray(0))
        coEvery { musicRepository.getSongsByIdsOnce(listOf("42")) } returns listOf(librarySong(42, file.path))

        assertNull(holder.openSong(item))
    }

    @Test
    fun `the songs after the opened one follow without their files being read`() = runTest {
        val opened = ExternalSong(librarySong(2), ExternalSongFolder(bucketId = 7L, openedMediaStoreId = 2L))
        answerFolder(*(1L..4L).map { mapOf("_id" to it, "_data" to "/music/$it.mp3", "title" to "Store $it", "artist" to "<unknown>") }.toTypedArray())
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns listOf(librarySong(4))

        val following = holder.loadFollowingSongs(opened)

        assertEquals(listOf("external:content://media/external/audio/media/3", "4"), following.map { it.id })
        assertEquals(listOf("Store 3", "Library 4"), following.map { it.title })
        assertEquals("Unknown Artist", following.first().artist)
        verify(exactly = 0) { resolver.openInputStream(any()) }
        verify(exactly = 0) { AudioMetadataReader.read(any()) }
    }

    @Test
    fun `old copies are deleted unless they are queued`() = runTest {
        val directory = File(cache, "external_audio").apply { mkdirs() }
        val copies = (0 until MAX_EXTERNAL_COPIES + 4).map { index ->
            File(directory, "audio_$index.mp3").apply {
                writeText("x")
                setLastModified(1_700_000_000_000L + index * 1_000L)
            }
        }
        coEvery { preferences.getPlaybackQueueSnapshotOnce() } returns PlaybackQueueSnapshot(
            items = listOf(PlaybackQueueItemSnapshot(mediaId = "external:saved", uri = "file://${copies[1].path}"))
        )

        holder.deleteOldCopies(playing = librarySong(1).copy(contentUriString = "file://${copies[0].path}"))

        assertEquals(copies - copies[2] - copies[3], copies.filter { it.exists() })
    }
}
