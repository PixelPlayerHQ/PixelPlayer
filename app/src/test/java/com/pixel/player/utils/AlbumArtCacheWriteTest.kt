package com.pixel.player.utils

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.media.AudioMetadataReader
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class AlbumArtCacheWriteTest {

    @TempDir
    lateinit var root: File

    private lateinit var context: Context
    private lateinit var retriever: MediaMetadataRetriever
    private lateinit var songFile: File

    @BeforeEach
    fun setUp() {
        // Android's decoder is stubbed on the JVM; unreadable bounds keep the cached bytes as-is.
        mockkStatic(BitmapFactory::class)
        every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
            arg<BitmapFactory.Options>(3).outWidth = -1
            null
        }
        context = mockk()
        every { context.filesDir } returns root
        songFile = root.resolve("Song.m4a").apply { writeBytes(byteArrayOf(1)) }
        retriever = mockk(relaxed = true)
        mockkObject(MediaMetadataRetrieverPool, AudioMetadataReader)
        every { MediaMetadataRetrieverPool.acquire() } returns retriever
        every { MediaMetadataRetrieverPool.release(any()) } returns Unit
        every { AudioMetadataReader.read(any()) } returns null
        AlbumArtUtils.setFolderAlbumArtPreference(false)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(BitmapFactory::class)
        unmockkObject(MediaMetadataRetrieverPool, AudioMetadataReader)
    }

    @Test
    fun `simultaneous requests extract a cover once and all read the whole file`() {
        val cover = ByteArray(4 * 1024 * 1024) { (it % 251).toByte() }
        every { retriever.embeddedPicture } returns cover
        val requests = 8
        val start = CyclicBarrier(requests)
        val executor = Executors.newFixedThreadPool(requests)
        try {
            val served = executor.invokeAll(
                List(requests) {
                    Callable {
                        start.await(5, TimeUnit.SECONDS)
                        AlbumArtUtils.ensureAlbumArtCachedFile(context, SONG_ID, songFile.path)?.readBytes()
                    }
                }
            ).map { it.get(30, TimeUnit.SECONDS) }

            served.forEach { bytes -> assertThat(bytes.contentEquals(cover)).isTrue() }
            verify(exactly = 1) { retriever.embeddedPicture }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `a cover that cannot be written is not cached and is tried again`() {
        every { retriever.embeddedPicture } answers {
            // Like a full disk, a missing folder fails the write.
            AlbumArtUtils.getAlbumArtDir(context).deleteRecursively()
            COVER
        } andThen COVER

        assertThat(AlbumArtUtils.ensureAlbumArtCachedFile(context, SONG_ID, songFile.path)).isNull()
        assertThat(AlbumArtUtils.getAlbumArtDir(context).listFiles()).isEmpty()

        assertThat(AlbumArtUtils.ensureAlbumArtCachedFile(context, SONG_ID, songFile.path)?.readBytes())
            .isEqualTo(COVER)
        assertThat(AlbumArtUtils.getAlbumArtDir(context).listFiles()).hasLength(1)
    }

    @Test
    fun `a cover replaced while it is being read is read again`() {
        val oldCover = ByteArray(64) { 1 }
        every { retriever.embeddedPicture } answers {
            // The tag editor saved a new cover after this read had started.
            AlbumArtUtils.clearCacheForSong(context, SONG_ID)
            oldCover
        } andThen COVER

        assertThat(AlbumArtUtils.ensureAlbumArtCachedFile(context, SONG_ID, songFile.path)?.readBytes())
            .isEqualTo(COVER)
    }

    @Test
    fun `a file moved while its cover is being read is read at its new place`() {
        val moved = File(root, "Moved").apply { mkdirs() }.resolve("Song.m4a")
        var pathInMediaStore = songFile.path
        val row = mockk<Cursor>(relaxed = true) {
            every { moveToFirst() } returns true
            every { getString(0) } answers { pathInMediaStore }
        }
        val songs = mockk<ContentResolver> { every { query(any(), any(), any(), any(), any()) } returns row }
        every { context.contentResolver } returns songs
        every { retriever.embeddedPicture } answers {
            songFile.renameTo(moved)
            pathInMediaStore = moved.path
            // The library sync found the file at its new place.
            AlbumArtUtils.clearCacheForSong(context, SONG_ID)
            null
        } andThen COVER

        assertThat(AlbumArtUtils.ensureAlbumArtCachedFile(context, SONG_ID)?.readBytes()).isEqualTo(COVER)
        assertThat(AlbumArtUtils.getAlbumArtDir(context).listFiles()).hasLength(1)
    }

    @Test
    fun `a file that disappears while it is being read is not taken for one without a cover`() {
        every { retriever.embeddedPicture } answers {
            songFile.delete()
            null
        }

        assertThat(AlbumArtUtils.ensureAlbumArtCachedFile(context, SONG_ID, songFile.path)).isNull()

        assertThat(AlbumArtUtils.getAlbumArtDir(context).listFiles()).isEmpty()
    }

    @Test
    fun `a changed file gets a new cover uri that later scans keep`() {
        every { retriever.embeddedPicture } returns COVER
        val before = scan(changed = false)
        AlbumArtUtils.ensureAlbumArtCachedFile(context, SONG_ID, songFile.path)

        songFile.setLastModified(songFile.lastModified() + 60_000L)
        val after = scan(changed = true)

        assertThat(after).isNotEqualTo(before)
        assertThat(LocalArtworkUri.parseSongId(after!!)).isEqualTo(SONG_ID)
        assertThat(AlbumArtUtils.getCachedAlbumArtFile(context, SONG_ID).exists()).isFalse()
        // An ordinary rescan, and a rebuild that reads every file again.
        assertThat(scan(changed = false)).isEqualTo(after)
        assertThat(scan(changed = true)).isEqualTo(after)
    }

    @Test
    fun `a file moved to another folder gets a new cover uri although its date stays`() {
        val before = scan(changed = false)
        val moved = File(root, "Moved").apply { mkdirs() }.resolve("Song.m4a")
        val modified = songFile.lastModified()
        songFile.renameTo(moved)
        assertThat(moved.lastModified()).isEqualTo(modified)
        songFile = moved

        val after = scan(changed = true)

        assertThat(after).isNotEqualTo(before)
        assertThat(scan(changed = false)).isEqualTo(after)
    }

    @Test
    fun `two covers saved with the same modification time get different uris`() {
        val modified = songFile.lastModified()
        val first = LocalArtworkUri.buildSongUriForFile(SONG_ID, songFile.path)

        songFile.writeBytes(ByteArray(2))
        songFile.setLastModified(modified)

        assertThat(LocalArtworkUri.buildSongUriForFile(SONG_ID, songFile.path)).isNotEqualTo(first)
    }

    @Test
    fun `a song without a cover gets a uri again once its file changed`() {
        every { retriever.embeddedPicture } returns null
        AlbumArtUtils.ensureAlbumArtCachedFile(context, SONG_ID, songFile.path)

        assertThat(scan(changed = false)).isNull()
        assertThat(scan(changed = true)).isNotNull()
    }

    private fun scan(changed: Boolean): String? =
        AlbumArtUtils.getAlbumArtUriForLibraryScan(context, SONG_ID, songFile.path, forceRefresh = changed)

    private companion object {
        const val SONG_ID = 4242L
        val COVER = ByteArray(64) { 7 }
    }
}
