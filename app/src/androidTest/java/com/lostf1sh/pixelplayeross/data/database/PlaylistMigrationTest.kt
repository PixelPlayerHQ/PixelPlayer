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
    fun v1PlaylistSongsSchemaAllowsRepeatedSongsInOrder() {
        migrationHelper.createDatabase(DATABASE_NAME, 1).use { database ->
            database.execSQL(
                "INSERT INTO playlists (id, name, created_at, last_modified, is_queue_generated, source) " +
                    "VALUES ('playlist-1', 'Mix', 1, 1, 0, 'LOCAL')"
            )
            database.execSQL(
                "INSERT INTO playlist_songs (playlist_id, song_id, sort_order) VALUES " +
                    "('playlist-1', 'intro', 0), " +
                    "('playlist-1', 'chorus', 1), " +
                    "('playlist-1', 'outro', 2), " +
                    "('playlist-1', 'chorus', 3)"
            )

            assertThat(database.playlistSongIds("playlist-1"))
                .containsExactly("intro", "chorus", "outro", "chorus")
                .inOrder()
        }
    }

    @Test
    @Throws(IOException::class)
    fun v1SchemaExportsExpectedCoveringIndexes() {
        migrationHelper.createDatabase(DATABASE_NAME_INDEXES, 1).use { database ->
            val indexNames = database.query(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name IN ('songs', 'offline_tracks')"
            ).use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
            }

            assertThat(indexNames).containsAtLeast(
                "index_songs_album_id_source_type_parent_directory_path",
                "index_songs_artist_id_parent_directory_path",
                "index_songs_album_artist_id_source_type_parent_directory_path",
                "index_songs_genre_parent_directory_path",
                "index_songs_parent_directory_path_title_source_type_album_art_uri_string",
                "index_songs_source_type_content_uri_string",
                "index_offline_tracks_state_created_at",
            )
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
        const val DATABASE_NAME = "playlist-v1-schema-test"
        const val DATABASE_NAME_INDEXES = "playlist-v1-indexes-test"
    }
}
