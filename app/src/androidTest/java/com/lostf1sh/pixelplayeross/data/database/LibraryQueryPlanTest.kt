package com.lostf1sh.pixelplayeross.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Library sorts must read the v1 schema's indexes in order instead of sorting every row. */
@RunWith(AndroidJUnit4::class)
class LibraryQueryPlanTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        databaseClass = PixelPlayerDatabase::class.java,
    )

    @Test
    fun librarySortsUseTheirIndexes() {
        migrationHelper.createDatabase(DATABASE_NAME, 1).use { db ->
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
        }
    }

    /** A plan that names the index can still be a SCAN of all of it, so assert the SEARCH. */
    @Test
    fun keysetPagesSeekIntoTheirIndex() {
        val indexes = mapOf(
            LibraryQueryBuilder.KeysetSortSpec.TITLE_AZ to "index_songs_title_id",
            LibraryQueryBuilder.KeysetSortSpec.TITLE_ZA to "index_songs_title_id",
            LibraryQueryBuilder.KeysetSortSpec.DATE_ADDED_DESC to "index_songs_date_added_id",
            LibraryQueryBuilder.KeysetSortSpec.DATE_ADDED_ASC to "index_songs_date_added_id",
            LibraryQueryBuilder.KeysetSortSpec.DURATION_DESC to "index_songs_duration_id",
            LibraryQueryBuilder.KeysetSortSpec.DURATION_ASC to "index_songs_duration_id",
        )
        assertThat(indexes.keys).containsExactlyElementsIn(LibraryQueryBuilder.KeysetSortSpec.entries)

        migrationHelper.createDatabase(DATABASE_NAME_KEYSET, 1).use { db ->
            for ((spec, index) in indexes) {
                for (forward in listOf(true, false)) {
                    val query = LibraryQueryBuilder.buildSongsKeysetPageQuery(
                        spec = spec,
                        allowedParentDirs = emptyList(),
                        applyDirectoryFilter = false,
                        filterMode = 0,
                        anchorSortValue = "alpha",
                        anchorSongId = 11L,
                        forward = forward,
                        limit = 50
                    )
                    val plan = explainPlan(db, query.sql)
                    assertThat(plan).containsMatch("SEARCH .*$index")
                    assertThat(plan).doesNotContain("TEMP B-TREE FOR ORDER BY")
                }
            }
        }
    }

    @Test
    fun artistNamesMatchWithoutCaseThroughTheIndex() {
        migrationHelper.createDatabase(DATABASE_NAME_ARTISTS, 1).use { db ->
            assertThat(explainPlan(db, "SELECT id FROM artists WHERE name = 'abba'")).contains("index_artists_name_id")
        }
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
        const val DATABASE_NAME = "library-query-plan-test"
        const val DATABASE_NAME_KEYSET = "library-query-plan-keyset-test"
        const val DATABASE_NAME_ARTISTS = "library-query-plan-artists-test"
    }
}
