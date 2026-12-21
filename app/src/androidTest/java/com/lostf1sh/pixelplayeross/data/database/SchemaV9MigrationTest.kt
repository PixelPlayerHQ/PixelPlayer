package com.lostf1sh.pixelplayeross.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SchemaV9MigrationTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        databaseClass = PixelPlayerDatabase::class.java,
    )

    @Test
    fun migrationEightToNineNormalizesDateAddedCreatesPlaybackEventsAndUsesSortIndexes() {
        migrationHelper.createDatabase(DATABASE_NAME, 8).apply {
            execSQL("INSERT INTO artists (id, name, track_count) VALUES (1, 'Artist A', 2)")
            execSQL("INSERT INTO albums (id, title, artist_name, artist_id, song_count, date_added, year) VALUES (1, 'Album A', 'Artist A', 1, 2, 1700000000000, 2024)")
            // One normal ms timestamp and one broken 1000x timestamp that v9 must normalize.
            execSQL(
                "INSERT INTO songs (id, title, artist_name, artist_id, album_name, album_id, content_uri_string, " +
                    "duration, file_path, parent_directory_path, date_added, source_type) VALUES " +
                    "(10, 'Zebra', 'Artist A', 1, 'Album A', 1, 'content://10', 180000, '/m/10.flac', '/m', 1700000000000000, 0)"
            )
            execSQL(
                "INSERT INTO songs (id, title, artist_name, artist_id, album_name, album_id, content_uri_string, " +
                    "duration, file_path, parent_directory_path, date_added, source_type) VALUES " +
                    "(11, 'alpha', 'Artist A', 1, 'Album A', 1, 'content://11', 200000, '/m/11.flac', '/m', 1700000000500, 0)"
            )
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            name = DATABASE_NAME,
            version = 9,
            validateDroppedTables = true,
            MIGRATION_8_9,
        ).use { db ->
            db.query("SELECT date_added FROM songs WHERE id = 10").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getLong(0)).isEqualTo(1_700_000_000_000L)
            }

            // Verify playback_events table works cleanly.
            db.execSQL(
                "INSERT INTO playback_events (song_id, timestamp, duration_ms, start_timestamp, end_timestamp) " +
                    "VALUES ('10', 1700000010000, 180000, 1699999830000, 1700000010000)"
            )
            db.query("SELECT COUNT(*) FROM playback_events").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getInt(0)).isEqualTo(1)
            }

            // Verify SQLite chooses the COLLATE NOCASE sort index with zero temp B-tree for title sort.
            val titleQuery = LibraryQueryBuilder.buildSongsQuery(
                allowedParentDirs = emptyList(),
                applyDirectoryFilter = false,
                sortOrder = "song_title_az",
                filterMode = 0
            )
            val titlePlan = explainPlan(db, titleQuery.sql)
            assertThat(titlePlan).contains("index_songs_title_id")
            assertThat(titlePlan).doesNotContain("TEMP B-TREE FOR ORDER BY")

            // Verify artist sort also uses its COLLATE NOCASE composite index with zero temp B-tree.
            val artistQuery = LibraryQueryBuilder.buildSongsQuery(
                allowedParentDirs = emptyList(),
                applyDirectoryFilter = false,
                sortOrder = "song_artist",
                filterMode = 0
            )
            val artistPlan = explainPlan(db, artistQuery.sql)
            assertThat(artistPlan).contains("index_songs_artist_name_title_id")
            assertThat(artistPlan).doesNotContain("TEMP B-TREE FOR ORDER BY")

            // Verify date_added DESC and duration DESC use their composite indexes with zero temp B-tree.
            val dateQuery = LibraryQueryBuilder.buildSongsQuery(
                allowedParentDirs = emptyList(),
                applyDirectoryFilter = false,
                sortOrder = "song_date_added",
                filterMode = 0
            )
            val datePlan = explainPlan(db, dateQuery.sql)
            assertThat(datePlan).contains("index_songs_date_added_id")
            assertThat(datePlan).doesNotContain("TEMP B-TREE FOR ORDER BY")

            val durationQuery = LibraryQueryBuilder.buildSongsQuery(
                allowedParentDirs = emptyList(),
                applyDirectoryFilter = false,
                sortOrder = "song_duration",
                filterMode = 0
            )
            val durationPlan = explainPlan(db, durationQuery.sql)
            assertThat(durationPlan).contains("index_songs_duration_id")
            assertThat(durationPlan).doesNotContain("TEMP B-TREE FOR ORDER BY")

            // Verify favorites date-liked sort uses the composite favorites index with zero temp B-tree.
            val favoritesQuery = LibraryQueryBuilder.buildFavoriteSongsQuery(
                allowedParentDirs = emptyList(),
                applyDirectoryFilter = false,
                sortOrder = "liked_date_liked",
                filterMode = 0
            )
            val favoritesPlan = explainPlan(db, favoritesQuery.sql)
            assertThat(favoritesPlan).contains("index_favorites_isFavorite_timestamp_songId")
            assertThat(favoritesPlan).doesNotContain("TEMP B-TREE FOR ORDER BY")

            // Verify keyset row-value seek uses index_songs_title_id B-tree SEARCH with zero temp B-tree.
            val keysetQuery = LibraryQueryBuilder.buildSongsKeysetPageQuery(
                spec = LibraryQueryBuilder.KeysetSortSpec.TITLE_AZ,
                allowedParentDirs = emptyList(),
                applyDirectoryFilter = false,
                filterMode = 0,
                anchorSortValue = "alpha",
                anchorSongId = 11L,
                forward = true,
                limit = 50
            )
            val keysetPlan = explainPlan(db, keysetQuery.sql)
            assertThat(keysetPlan).contains("index_songs_title_id")
            assertThat(keysetPlan).doesNotContain("TEMP B-TREE FOR ORDER BY")
        }
    }

    @Test
    fun migrationEightToNineMatchesAFreshInstallAndKeepsRowsAndTriggers() {
        migrationHelper.createDatabase(DATABASE_NAME, 8).apply {
            PixelPlayerDatabase.installFavoriteSyncTriggers(this)
            PixelPlayerDatabase.installSongsSearchSyncTriggers(this)
            execSQL("INSERT INTO artists (id, name, track_count) VALUES (1, 'ABBA', 1), (2, 'abba', 1)")
            execSQL(
                "INSERT INTO albums (id, title, artist_name, artist_id, song_count, date_added, year) " +
                    "VALUES (1, 'Album A', 'ABBA', 1, 2, 1700000000000, 2024)"
            )
            execSQL(
                "INSERT INTO songs (id, title, artist_name, artist_id, album_name, album_id, content_uri_string, " +
                    "duration, file_path, parent_directory_path, date_added, source_type, lyrics) VALUES " +
                    "(10, 'Waterloo', 'ABBA', 1, 'Album A', 1, 'content://10', 180000, '/m/10.flac', '/m', 1, 0, 'text')"
            )
            execSQL("INSERT INTO song_artist_cross_ref (song_id, artist_id, is_primary) VALUES (10, 1, 1)")
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            name = DATABASE_NAME,
            version = 9,
            validateDroppedTables = true,
            MIGRATION_8_9,
        ).use { db ->
            // Same answer as a fresh v9 install, found through the index.
            assertThat(db.longs("SELECT id FROM artists WHERE name = 'abba' ORDER BY id")).containsExactly(1L, 2L)
            assertThat(explainPlan(db, "SELECT id FROM artists WHERE name = 'abba'")).contains("index_artists_name_id")

            assertThat(db.longs("SELECT COUNT(*) FROM songs WHERE lyrics = 'text' AND title = 'waterloo'"))
                .containsExactly(1L)
            assertThat(db.longs("SELECT song_id FROM song_artist_cross_ref")).containsExactly(10L)
            assertThat(db.longs("SELECT rowid FROM songs_fts WHERE songs_fts MATCH 'waterloo'")).containsExactly(10L)
            assertThat(db.longs("PRAGMA foreign_key_check")).isEmpty()

            // Both sets of triggers work on the rebuilt table.
            db.execSQL("INSERT INTO favorites (songId, isFavorite, timestamp) VALUES (10, 1, 5)")
            assertThat(db.longs("SELECT is_favorite FROM songs WHERE id = 10")).containsExactly(1L)
            db.execSQL("UPDATE songs SET title = 'Fernando' WHERE id = 10")
            assertThat(db.longs("SELECT rowid FROM songs_fts WHERE songs_fts MATCH 'fernando'")).containsExactly(10L)
            assertThat(db.longs("SELECT rowid FROM songs_fts WHERE songs_fts MATCH 'waterloo'")).isEmpty()
        }
    }

    private fun SupportSQLiteDatabase.longs(sql: String): List<Long> = query(sql).use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
    }

    private fun explainPlan(db: SupportSQLiteDatabase, sql: String): String {
        val sb = StringBuilder()
        db.query("EXPLAIN QUERY PLAN $sql").use { cursor ->
            while (cursor.moveToNext()) {
                sb.append(cursor.getString(cursor.columnCount - 1)).append('\n')
            }
        }
        return sb.toString()
    }

    private companion object {
        const val DATABASE_NAME = "schema-v9-migration-test"
    }
}
