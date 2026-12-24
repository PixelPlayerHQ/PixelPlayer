package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlbumArtThemeDaoTest {

    private lateinit var db: PixelPlayerDatabase
    private lateinit var themeDao: AlbumArtThemeDao

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        themeDao = db.albumArtThemeDao()
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun deleteUnusedThemes_keepsOnlyCurrentThemesOfTheLibrary() = runTest {
        db.musicDao().insertMusicData(
            songs = listOf(song(1L, "art://song"), song(2L, "art://outdated"), song(3L, null)),
            albums = listOf(
                AlbumEntity(
                    id = 201L,
                    title = "Album",
                    artistName = "Artist",
                    artistId = 101L,
                    albumArtUriString = "art://album",
                    songCount = 3,
                    dateAdded = 0L,
                    year = 2023
                )
            ),
            artists = listOf(
                ArtistEntity(
                    id = 101L,
                    name = "Artist",
                    trackCount = 3,
                    imageUrl = "art://artist",
                    customImageUri = "art://custom-artist"
                )
            )
        )
        val used = listOf("art://song", "art://album", "art://artist", "art://custom-artist")
        (used + "art://deleted-song").forEach { themeDao.insertTheme(theme(it, "vibrant|accuracy_0|algo_v2")) }
        themeDao.insertTheme(theme("art://outdated", "vibrant|accuracy_0|algo_v1"))

        themeDao.deleteUnusedThemes("algo_v2")

        assertEquals(used.sorted(), storedUris())
    }

    private fun storedUris(): List<String> =
        db.query("SELECT albumArtUriString FROM album_art_themes ORDER BY albumArtUriString", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    private fun song(id: Long, albumArtUri: String?) = SongEntity(
        id = id,
        title = "Song $id",
        artistName = "Artist",
        artistId = 101L,
        albumName = "Album",
        albumId = 201L,
        contentUriString = "uri_$id",
        albumArtUriString = albumArtUri,
        duration = 180_000,
        genre = null,
        filePath = "/music/$id.mp3",
        parentDirectoryPath = "/music",
        year = 2023,
        trackNumber = 1
    )

    private fun theme(uri: String, style: String) =
        AlbumArtThemeEntity(uri, style, lightThemeValues = blackScheme, darkThemeValues = blackScheme)

    /** Every role is a String, so the constructor can be filled without naming all 48. */
    private val blackScheme: StoredColorSchemeValues by lazy {
        val constructor = StoredColorSchemeValues::class.java.declaredConstructors.single()
        val roles = Array<Any>(constructor.parameterCount) { "#FF000000" }
        constructor.newInstance(*roles) as StoredColorSchemeValues
    }
}
