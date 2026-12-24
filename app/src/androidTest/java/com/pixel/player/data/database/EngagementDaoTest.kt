package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EngagementDaoTest {
    private lateinit var database: PixelPlayerDatabase
    private val dao get() = database.engagementDao()

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        val musicDao = database.musicDao()
        musicDao.insertArtists(listOf(ArtistEntity(101, "Artist", 3)))
        musicDao.insertAlbums(listOf(AlbumEntity(201, "Album", "Artist", 101, null, 3, 0, 2026)))
        musicDao.insertSongs(listOf(song(1), song(2), song(-3)))
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun recentlyPlayedSongsLeaveNoPlacesToDeletedOnes() = runBlocking {
        dao.upsertEngagements(
            listOf(
                played("1", at = 100),
                played("2", at = 0),
                played("-3", at = 200),
                played("98", at = 300),
                played("99", at = 400),
            )
        )

        val recent = dao.getRecentlyPlayedSongs(limit = 2).map { it.songId }

        assertThat(recent).containsExactly("-3", "1").inOrder()
    }

    private fun played(songId: String, at: Long) =
        SongEngagementEntity(songId = songId, playCount = 1, lastPlayedTimestamp = at)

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
