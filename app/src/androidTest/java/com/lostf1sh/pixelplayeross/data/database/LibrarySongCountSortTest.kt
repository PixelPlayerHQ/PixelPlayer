package com.lostf1sh.pixelplayeross.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Sorting by song count must follow the count shown on each row, which is counted from `songs`.
 * The stored `albums.song_count` and `artists.track_count` columns can lag behind it.
 */
@RunWith(AndroidJUnit4::class)
class LibrarySongCountSortTest {
    private lateinit var database: PixelPlayerDatabase
    private val dao get() = database.musicDao()

    /** Album and artist id to the number of songs it really has. Titles don't follow the counts. */
    private val songsPerId = mapOf(1L to 1, 2L to 3, 3L to 2)

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        // Stored counts that rank the rows differently from the real ones.
        val stale = mapOf(1L to 9, 2L to 0, 3L to 5)
        dao.insertArtists(songsPerId.keys.map { ArtistEntity(it, "Artist $it", stale.getValue(it)) })
        dao.insertAlbums(songsPerId.keys.map { AlbumEntity(it, "Album $it", "Artist $it", it, null, stale.getValue(it), 0, 2026) })
        val songs = songsPerId.flatMap { (id, count) -> (1..count).map { song(id * 100 + it, id) } }
        dao.insertSongs(songs)
        dao.insertSongArtistCrossRefs(songs.map { SongArtistCrossRef(it.id, it.artistId, true) })
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun albumsSortByTheirRealSongCount() = runBlocking {
        assertEquals(listOf(2L to 3, 3L to 2, 1L to 1), albums("album_size_desc"))
        assertEquals(listOf(1L to 1, 3L to 2, 2L to 3), albums("album_size_asc"))
    }

    @Test
    fun artistsSortByTheirRealSongCount() = runBlocking {
        assertEquals(listOf(2L to 3, 3L to 2, 1L to 1), artists("artist_num_songs_desc"))
        assertEquals(listOf(1L to 1, 3L to 2, 2L to 3), artists("artist_num_songs_asc"))
    }

    private suspend fun albums(sortOrder: String) =
        dao.getAlbumsPage(emptyList(), false, 0, sortOrder, 1, 10, 0).map { it.id to it.songCount }

    private suspend fun artists(sortOrder: String) =
        dao.getArtistsPage(emptyList(), false, 0, sortOrder, 10, 0).map { it.id to it.trackCount }

    private fun song(id: Long, albumId: Long) = SongEntity(
        id = id, title = "Song $id", artistName = "Artist $albumId", artistId = albumId,
        albumName = "Album $albumId", albumId = albumId, contentUriString = "content://$id",
        albumArtUriString = null, duration = 1_000, genre = null, filePath = "/music/$id.mp3",
        parentDirectoryPath = "/music"
    )
}
