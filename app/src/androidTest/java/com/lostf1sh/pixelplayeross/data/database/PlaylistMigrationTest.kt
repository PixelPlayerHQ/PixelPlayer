package com.lostf1sh.pixelplayeross.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistMigrationTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        databaseClass = PixelPlayerDatabase::class.java,
    )

    @Test
    @Throws(IOException::class)
    fun migrationFromFiveToSixPreservesRowsAndAllowsRepeatedSongs() {
        migrationHelper.createDatabase(DATABASE_NAME, 5).apply {
            execSQL(
                "INSERT INTO playlist_songs (playlist_id, song_id, sort_order) VALUES " +
                    "('playlist-1', 'intro', 0), " +
                    "('playlist-1', 'chorus', 1), " +
                    "('playlist-1', 'outro', 2)"
            )
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            name = DATABASE_NAME,
            version = 6,
            validateDroppedTables = true,
            MIGRATION_5_6,
        ).use { database ->
            database.execSQL(
                "INSERT INTO playlist_songs (playlist_id, song_id, sort_order) " +
                    "VALUES ('playlist-1', 'chorus', 3)"
            )

            assertThat(database.playlistSongIds("playlist-1"))
                .containsExactly("intro", "chorus", "outro", "chorus")
                .inOrder()
        }
    }

    @Test
    @Throws(IOException::class)
    fun migrationFromSixToSevenUpdatesIndexesAndPrunesOrphanedPlaylistSongs() {
        migrationHelper.createDatabase(DATABASE_NAME_V7, 6).apply {
            execSQL(
                "INSERT INTO playlists (id, name, created_at, last_modified, is_queue_generated, source) " +
                    "VALUES ('valid-playlist', 'Mix', 1, 1, 0, 'LOCAL')"
            )
            execSQL(
                "INSERT INTO playlist_songs (playlist_id, song_id, sort_order) VALUES " +
                    "('valid-playlist', 'song-1', 0), " +
                    "('deleted-playlist', 'orphan-song', 0)"
            )
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            name = DATABASE_NAME_V7,
            version = 7,
            validateDroppedTables = true,
            MIGRATION_6_7,
        ).use { database ->
            assertThat(database.playlistSongIds("valid-playlist")).containsExactly("song-1")
            assertThat(database.playlistSongIds("deleted-playlist")).isEmpty()
        }
    }

    private fun SupportSQLiteDatabase.playlistSongIds(playlistId: String): List<String> {
        return query(
            "SELECT song_id FROM playlist_songs WHERE playlist_id = ? ORDER BY sort_order",
            arrayOf(playlistId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
    }

    private companion object {
        const val DATABASE_NAME = "playlist-migration-test"
        const val DATABASE_NAME_V7 = "playlist-migration-v6-v7-test"
    }
}
