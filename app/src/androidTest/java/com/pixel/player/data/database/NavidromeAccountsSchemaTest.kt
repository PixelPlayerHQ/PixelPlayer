package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavidromeAccountsSchemaTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        databaseClass = PixelPlayerDatabase::class.java,
    )

    private var db: PixelPlayerDatabase? = null

    @After
    fun tearDown() {
        db?.close()
        db = null
    }

    @Test
    fun v1SchemaCreatesMultiAccountNavidromeTablesWithoutLegacyIdTable() {
        migrationHelper.createDatabase(DATABASE_NAME, 1).use { database ->
            // Legacy upgrade-only table must not exist in the fresh v1 schema.
            database.query(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'navidrome_legacy_song_ids'"
            ).use { cursor ->
                assertThat(cursor.moveToFirst()).isFalse()
            }

            // Two accounts can hold the same server song and playlist IDs.
            database.execSQL(
                "INSERT INTO navidrome_songs (account_id, id, navidrome_id, playlist_id, title, artist, album, " +
                    "duration, track_number, disc_number, year, path, date_added) VALUES " +
                    "('0123456789abcdef', '__library___s1', 's1', '__library__', 'Song A', 'Artist', 'Album', 1000, 1, 1, 2024, 'p', 1), " +
                    "('fedcba9876543210', '__library___s1', 's1', '__library__', 'Song B', 'Artist', 'Album', 1000, 1, 1, 2024, 'p', 2)"
            )
            database.execSQL(
                "INSERT INTO navidrome_playlists (account_id, id, name, song_count, duration, public, last_sync_time) VALUES " +
                    "('0123456789abcdef', 'pl1', 'Mix A', 1, 1000, 0, 1), " +
                    "('fedcba9876543210', 'pl1', 'Mix B', 1, 1000, 0, 2)"
            )

            database.query("SELECT COUNT(*) FROM navidrome_songs").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(2)
            }
            database.query("SELECT COUNT(*) FROM navidrome_playlists").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getInt(0)).isEqualTo(2)
            }
        }
    }

    @Test
    fun playlistSongsOutsideTheLibraryAreFoundWithinOneAccount(): Unit = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java).build()
        db = database
        val dao = database.navidromeDao()
        fun song(accountId: String, playlistId: String, songId: String) = NavidromeSongEntity(
            accountId = accountId,
            id = "${playlistId}_$songId",
            navidromeId = songId,
            playlistId = playlistId,
            title = songId,
            artist = "Artist",
            artistId = null,
            album = "Album",
            albumId = null,
            coverArtId = null,
            duration = 1_000L,
            trackNumber = 1,
            discNumber = 1,
            year = 2024,
            genre = null,
            bitRate = null,
            mimeType = null,
            suffix = null,
            path = "",
            dateAdded = 1L
        )
        val account = "0123456789abcdef"
        val other = "fedcba9876543210"
        dao.replaceLibrarySongs(account, listOf(song(account, "__library__", "s1")))
        // Only the other account's library has "s2".
        dao.replaceLibrarySongs(other, listOf(song(other, "__library__", "s2")))
        dao.applyPlaylistSync(
            account,
            emptyList(),
            emptyList(),
            mapOf(
                "inside" to listOf(song(account, "inside", "s1")),
                "mixed" to listOf(song(account, "mixed", "s1"), song(account, "mixed", "s2"))
            )
        )

        assertThat(dao.hasSongsOutsideLibrary(account, listOf("inside"))).isFalse()
        assertThat(dao.hasSongsOutsideLibrary(account, listOf("inside", "mixed"))).isTrue()
        assertThat(dao.countLibrarySongs(account, listOf("s1", "s2"))).isEqualTo(1)
        assertThat(dao.getCachedDatesAdded(account, listOf("s1", "gone")))
            .containsExactly(NavidromeSongDateAdded("s1", 1L))
    }

    @Test
    fun v1RuntimeArtifactsInstallTriggersFtsAndPragmas(): Unit = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .build()
        db = database

        val musicDao = database.musicDao()
        val favoritesDao = database.favoritesDao()
        val navidromeDao = database.navidromeDao()

        val artist = ArtistEntity(id = 1L, name = "Daft Punk", trackCount = 1)
        val album = AlbumEntity(
            id = 10L,
            title = "Discovery",
            artistName = "Daft Punk",
            artistId = 1L,
            albumArtUriString = null,
            songCount = 1,
            dateAdded = 1_000L,
            year = 2001
        )
        val song = SongEntity(
            id = 100L,
            title = "Aerodynamic",
            artistName = "Daft Punk",
            artistId = 1L,
            albumArtistId = 1L,
            albumName = "Discovery",
            albumId = 10L,
            contentUriString = "content://media/external/audio/media/100",
            albumArtUriString = null,
            duration = 207_000L,
            genre = "Electronic",
            filePath = "/storage/emulated/0/Music/Discovery/aerodynamic.flac",
            parentDirectoryPath = "/storage/emulated/0/Music/Discovery"
        )
        musicDao.insertMusicDataWithCrossRefs(
            songs = listOf(song),
            albums = listOf(album),
            artists = listOf(artist),
            crossRefs = listOf(SongArtistCrossRef(songId = 100L, artistId = 1L, isPrimary = true))
        )

        // Verify FTS4 sync trigger indexed the inserted song.
        val searchHits = musicDao.searchSongs("aerodynamic daft", filterMode = 0, favoritesOnly = false, limit = 10).first()
        assertThat(searchHits.map { it.id }).containsExactly(100L)

        // Verify favorites sync trigger propagates isFavorite to songs.is_favorite.
        favoritesDao.setFavorite(FavoritesEntity(songId = 100L, isFavorite = true, timestamp = 2_000L))
        assertThat(musicDao.getFavoriteStatus(100L)).isTrue()

        favoritesDao.removeFavorite(100L)
        assertThat(musicDao.getFavoriteStatus(100L)).isFalse()

        // Verify PRAGMAs were applied cleanly on open.
        val sqlite = database.openHelper.readableDatabase
        sqlite.query("PRAGMA temp_store").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(2) // MEMORY
        }
        sqlite.query("PRAGMA cache_size").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(-8000)
        }

        // Verify multi-account Navidrome DAO isolation.
        navidromeDao.insertPlaylists(
            listOf(
                NavidromePlaylistEntity("0123456789abcdef", "p1", "A", null, null, null, 1, 1000L, false, 1L),
                NavidromePlaylistEntity("fedcba9876543210", "p1", "B", null, null, null, 1, 1000L, false, 1L)
            )
        )
        assertThat(navidromeDao.getAllPlaylistsList("0123456789abcdef").map { it.name }).containsExactly("A")
        assertThat(navidromeDao.getAllPlaylistsList("fedcba9876543210").map { it.name }).containsExactly("B")
        navidromeDao.clearAccount("0123456789abcdef")
        assertThat(navidromeDao.getAllPlaylistsList("0123456789abcdef")).isEmpty()
        assertThat(navidromeDao.getAllPlaylistsList("fedcba9876543210").map { it.name }).containsExactly("B")
    }

    private companion object {
        const val DATABASE_NAME = "pixelplayer-v1-navidrome-schema-test"
    }
}
