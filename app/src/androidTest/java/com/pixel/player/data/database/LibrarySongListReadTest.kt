package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The whole-library read leaves lyrics out so one long lyric cannot outgrow a CursorWindow. */
@RunWith(AndroidJUnit4::class)
class LibrarySongListReadTest {
    private lateinit var database: PixelPlayerDatabase
    private val dao get() = database.musicDao()

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        dao.insertArtists(listOf(ArtistEntity(101, "Artist", 3)))
        dao.insertAlbums(listOf(AlbumEntity(201, "Album", "Artist", 101, null, 3, 0, 2026)))
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun libraryReadExcludesLargeLyricsAndKeepsDirectoryAndCloudRules() = runBlocking {
        val lyrics = "lyric line\n".repeat(300_000) // Larger than a default CursorWindow.
        dao.insertSongs(
            listOf(
                song(1).copy(lyrics = lyrics),
                song(2).copy(parentDirectoryPath = "/blocked"),
                song(-3).copy(parentDirectoryPath = "", sourceType = 1)
            )
        )

        val result = dao.getAllSongs(listOf("/music"), true).first()

        assertEquals(setOf(1L, -3L), result.map { it.id }.toSet())
        assertTrue(result.all { it.lyrics == null })
        // The list projection must not erase the persisted lyrics.
        database.openHelper.readableDatabase.query("SELECT length(lyrics) FROM songs WHERE id = 1").use {
            assertTrue(it.moveToFirst())
            assertEquals(lyrics.length, it.getInt(0))
        }
        dao.updateLyrics(1, "short lyrics")
        assertEquals("short lyrics", dao.getSongByIdOnce(1)?.lyrics)
        assertNull(dao.getSongByIdOnce(2)?.lyrics)
    }

    /** Whole rows of this many songs outgrow a CursorWindow, which draws a new order per window. */
    @Test
    fun randomSongIdsHoldEverySongOnce() = runBlocking {
        dao.insertSongs((1L..5_000L).map(::song))

        val ids = dao.getRandomSongIds(10_000)

        assertEquals(5_000, ids.size)
        assertEquals((1L..5_000L).toSet(), ids.toSet())
    }

    /** Every window of a long read has to see the same songs, or it ends with a missing row. */
    @Test
    fun longReadsSurviveSongsDeletedMeanwhile() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "long_reads_test.db"
        context.deleteDatabase(name)
        // On disk, so that reads and deletes use connections of their own.
        val onDisk = Room.databaseBuilder(context, PixelPlayerDatabase::class.java, name)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .build()
        try {
            val songs = onDisk.musicDao()
            songs.insertArtists(listOf(ArtistEntity(101, "Artist", 3)))
            songs.insertAlbums(listOf(AlbumEntity(201, "Album", "Artist", 101, null, 3, 0, 2026)))
            songs.insertSongs((1L..20_000L).map(::song))

            val deletes = launch(Dispatchers.IO) {
                for (id in 1L..2_000L) songs.deleteSongsByIds(listOf(id))
            }
            while (deletes.isActive) {
                songs.getFolderSongs(filterMode = 0).first()
                songs.getAllLocalSongSummaries()
                songs.getDeviceCapabilitySongRows()
            }

            assertEquals(18_000, songs.getAllLocalSongSummaries().size)
        } finally {
            onDisk.close()
            context.deleteDatabase(name)
        }
    }

    private fun song(id: Long) = SongEntity(
        id = id,
        title = "Song $id",
        artistName = "Artist",
        artistId = 101,
        albumName = "Album",
        albumId = 201,
        contentUriString = "content://media/external/audio/media/$id",
        albumArtUriString = null,
        duration = 180_000,
        genre = "Pop",
        filePath = "/music/$id.mp3",
        parentDirectoryPath = "/music"
    )
}
