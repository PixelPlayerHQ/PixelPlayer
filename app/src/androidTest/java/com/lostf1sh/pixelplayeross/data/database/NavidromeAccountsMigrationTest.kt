package com.lostf1sh.pixelplayeross.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavidromeAccountsMigrationTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        databaseClass = PixelPlayerDatabase::class.java,
    )

    @Test
    fun migrationFromSevenToEightKeepsNavidromeRowsAndRemembersLibraryIds() {
        migrationHelper.createDatabase(DATABASE_NAME, 7).apply {
            execSQL(
                "INSERT INTO navidrome_songs (id, navidrome_id, playlist_id, title, artist, album, duration, " +
                    "track_number, disc_number, year, path, date_added) VALUES " +
                    "('__library___s1', 's1', '__library__', 'Song', 'Artist', 'Album', 1000, 1, 1, 2020, 'p', 1)"
            )
            execSQL(
                "INSERT INTO navidrome_playlists (id, name, song_count, duration, public, last_sync_time) " +
                    "VALUES ('pl1', 'Mix', 1, 1000, 0, 1)"
            )
            execSQL(
                "INSERT INTO songs (id, title, artist_name, artist_id, album_name, album_id, content_uri_string, " +
                    "duration, file_path, parent_directory_path, source_type) VALUES " +
                    "(-9000000000042, 'Song', 'Artist', -1, 'Album', -2, 'navidrome://song%3A1', 1000, 'p', " +
                    "'/Cloud/Navidrome', 5)"
            )
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            name = DATABASE_NAME,
            version = 8,
            validateDroppedTables = true,
            MIGRATION_7_8,
        ).use { database ->
            database.query("SELECT account_id, navidrome_id FROM navidrome_songs").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEmpty()
                assertThat(cursor.getString(1)).isEqualTo("s1")
            }
            database.query("SELECT account_id, id FROM navidrome_playlists").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(1)).isEqualTo("pl1")
            }
            database.query("SELECT navidrome_id, unified_id FROM navidrome_legacy_song_ids").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("song:1")
                assertThat(cursor.getLong(1)).isEqualTo(-9_000_000_000_042L)
            }
            // Two accounts can now hold the same server ids.
            database.execSQL(
                "INSERT INTO navidrome_playlists (account_id, id, name, song_count, duration, public, last_sync_time) " +
                    "VALUES ('0123456789abcdef', 'pl1', 'Mix', 1, 1000, 0, 1)"
            )
        }
    }

    @Test
    fun migrationFromSixToEightKeepsNavidromeRowsAndRemembersLibraryIds() {
        migrationHelper.createDatabase(DATABASE_NAME_V6, 6).apply {
            execSQL(
                "INSERT INTO navidrome_songs (id, navidrome_id, playlist_id, title, artist, album, duration, " +
                    "track_number, disc_number, year, path, date_added) VALUES " +
                    "('__library___s1', 's1', '__library__', 'Song', 'Artist', 'Album', 1000, 1, 1, 2020, 'p', 1)"
            )
            execSQL(
                "INSERT INTO navidrome_playlists (id, name, song_count, duration, public, last_sync_time) " +
                    "VALUES ('pl1', 'Mix', 1, 1000, 0, 1)"
            )
            execSQL(
                "INSERT INTO songs (id, title, artist_name, artist_id, album_name, album_id, content_uri_string, " +
                    "duration, file_path, parent_directory_path, source_type) VALUES " +
                    "(-9000000000042, 'Song', 'Artist', -1, 'Album', -2, 'navidrome://song%3A1', 1000, 'p', " +
                    "'/Cloud/Navidrome', 5)"
            )
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            name = DATABASE_NAME_V6,
            version = 8,
            validateDroppedTables = true,
            MIGRATION_6_7,
            MIGRATION_7_8,
        ).use { database ->
            database.query("SELECT account_id, navidrome_id FROM navidrome_songs").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEmpty()
                assertThat(cursor.getString(1)).isEqualTo("s1")
            }
            database.query("SELECT navidrome_id, unified_id FROM navidrome_legacy_song_ids").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("song:1")
                assertThat(cursor.getLong(1)).isEqualTo(-9_000_000_000_042L)
            }
        }
    }

    private companion object {
        const val DATABASE_NAME = "navidrome-accounts-migration-test"
        const val DATABASE_NAME_V6 = "navidrome-accounts-v6-to-v8-migration-test"
    }
}
