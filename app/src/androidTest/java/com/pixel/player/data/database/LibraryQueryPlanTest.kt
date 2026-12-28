package com.pixel.player.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.SortOption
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

    /** A temp B-tree for the last terms only sorts the few rows that share the first one. */
    @Test
    fun songSortsReadTheirIndexWithEveryStorageFilter() {
        val indexes = mapOf(
            "song_title_az" to "index_songs_title_folded_id",
            "song_title_za" to "index_songs_title_folded_id",
            "song_artist" to "index_songs_artist_name_folded_title_folded_id",
            "song_artist_desc" to "index_songs_artist_name_folded_title_folded_id",
            "song_album" to "index_songs_album_name_folded_id",
            "song_album_desc" to "index_songs_album_name_folded_id",
            "song_date_added" to "index_songs_date_added_id",
            "song_date_added_asc" to "index_songs_date_added_id",
            "song_duration" to "index_songs_duration_id",
            "song_duration_asc" to "index_songs_duration_id",
        )
        migrationHelper.createDatabase(DATABASE_NAME, 1).use { db ->
            for ((sortOrder, index) in indexes) for (filterMode in FILTER_MODES) {
                for (secondarySortOrder in listOf(null, "song_duration", "song_album")) {
                    val query = LibraryQueryBuilder.buildSongsQuery(
                        sortOrder = sortOrder,
                        filterMode = filterMode,
                        secondarySortOrder = secondarySortOrder
                    )
                    val plan = explainPlan(db, query.sql)
                    assertThat(plan).contains(index)
                    assertThat(plan).doesNotContain("TEMP B-TREE FOR ORDER BY")
                }
            }
        }
    }

    @Test
    fun fewFilteredSongsAreFoundByTheirSource() {
        migrationHelper.createDatabase(DATABASE_NAME_FEW, 1).use { db ->
            for (filterMode in listOf(1, 2)) {
                val query = LibraryQueryBuilder.buildSongsQuery(
                    sortOrder = "song_title_az",
                    filterMode = filterMode,
                    hasFewSongs = true
                )
                assertThat(explainPlan(db, query.sql)).containsMatch("SEARCH .*index_songs_source_type_album_id")
            }
            val downloaded = LibraryQueryBuilder.buildSongsQuery(
                sortOrder = "song_title_az",
                filterMode = 3,
                hasFewSongs = true
            )
            assertThat(explainPlan(db, downloaded.sql))
                .containsMatch("SEARCH .*index_songs_source_type_content_uri_string \\(source_type=\\? AND content_uri_string=\\?\\)")
        }
    }

    @Test
    fun favoritesByDateLikedReadTheirIndex() {
        migrationHelper.createDatabase(DATABASE_NAME_FAVORITES, 1).use { db ->
            val query = LibraryQueryBuilder.buildFavoriteSongsQuery(sortOrder = "liked_date_liked", filterMode = 0)
            val plan = explainPlan(db, query.sql)
            assertThat(plan).contains("index_favorites_isFavorite_timestamp_songId")
            assertThat(plan).doesNotContain("TEMP B-TREE FOR ORDER BY")
        }
    }

    @Test
    fun favoritesInCustomOrderReadTheirIndexWithEveryStorageFilter() {
        migrationHelper.createDatabase(DATABASE_NAME_CUSTOM_ORDER, 1).use { db ->
            for (filterMode in FILTER_MODES) {
                val query = LibraryQueryBuilder.buildFavoriteSongsQuery(
                    sortOrder = SortOption.LikedSongCustomOrder.storageKey,
                    filterMode = filterMode
                )
                val plan = explainPlan(db, query.sql)
                assertThat(plan).contains("index_favorites_isFavorite_customPosition_timestamp_songId")
                assertThat(plan).doesNotContain("TEMP B-TREE FOR ORDER BY")
            }
        }
    }

    /** The lists read their own table in order and look up the songs of each row they show. */
    @Test
    fun albumAndArtistSortsReadTheirIndexAndNeverScanTheSongs() {
        val albumIndexes = mapOf(
            "album_title_az" to "index_albums_title_folded_artist_name_folded_id",
            "album_title_za" to "index_albums_title_folded_artist_name_folded_id",
            "album_artist" to "index_albums_album_artist_folded_title_folded_id",
            "album_artist_desc" to "index_albums_album_artist_folded_title_folded_id",
            "album_release_year" to "index_albums_year",
            "album_release_year_asc" to "index_albums_year",
            "album_date_added" to "index_albums_date_added",
        )
        migrationHelper.createDatabase(DATABASE_NAME_ARTISTS, 1).use { db ->
            fun assertReadsInOrder(sql: String, index: String) {
                val plan = explainPlan(db, sql)
                assertThat(plan).contains(index)
                assertThat(plan).doesNotContain("TEMP B-TREE FOR ORDER BY")
                assertThat(plan).doesNotContain("GROUP BY")
                assertThat(plan).doesNotContainMatch("SCAN (TABLE )?song")
            }
            for (filterMode in FILTER_MODES) for (minTracks in listOf(1, 3)) {
                for ((sortOrder, index) in albumIndexes) {
                    assertReadsInOrder(LibraryQueryBuilder.buildAlbumsQuery(filterMode, sortOrder, minTracks).sql, index)
                }
                for (sortOrder in listOf("artist_name_az", "artist_name_za")) for (byAlbumArtist in listOf(true, false)) {
                    val query = LibraryQueryBuilder.buildArtistsQuery(byAlbumArtist, filterMode, sortOrder, minTracks)
                    assertReadsInOrder(query.sql, "index_artists_name_folded_id")
                }
            }
        }
    }

    /** A plan that names the index can still be a SCAN of all of it, so assert the SEARCH. */
    @Test
    fun keysetPagesSeekIntoTheirIndex() {
        val indexes = mapOf(
            LibraryQueryBuilder.KeysetSortSpec.TITLE_AZ to "index_songs_title_folded_id",
            LibraryQueryBuilder.KeysetSortSpec.TITLE_ZA to "index_songs_title_folded_id",
            LibraryQueryBuilder.KeysetSortSpec.DATE_ADDED_DESC to "index_songs_date_added_id",
            LibraryQueryBuilder.KeysetSortSpec.DATE_ADDED_ASC to "index_songs_date_added_id",
            LibraryQueryBuilder.KeysetSortSpec.DURATION_DESC to "index_songs_duration_id",
            LibraryQueryBuilder.KeysetSortSpec.DURATION_ASC to "index_songs_duration_id",
        )
        assertThat(indexes.keys).containsExactlyElementsIn(LibraryQueryBuilder.KeysetSortSpec.entries)

        migrationHelper.createDatabase(DATABASE_NAME_KEYSET, 1).use { db ->
            for ((spec, index) in indexes) {
                for (forward in listOf(true, false)) for (filterMode in FILTER_MODES) {
                    val query = LibraryQueryBuilder.buildSongsKeysetPageQuery(
                        spec = spec,
                        filterMode = filterMode,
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
        /** All songs, songs on the device and songs from servers. */
        val FILTER_MODES = listOf(0, 1, 2, 3)
        const val DATABASE_NAME = "library-query-plan-test"
        const val DATABASE_NAME_FEW = "library-query-plan-few-test"
        const val DATABASE_NAME_FAVORITES = "library-query-plan-favorites-test"
        const val DATABASE_NAME_CUSTOM_ORDER = "library-query-plan-custom-order-test"
        const val DATABASE_NAME_KEYSET = "library-query-plan-keyset-test"
        const val DATABASE_NAME_ARTISTS = "library-query-plan-artists-test"
    }
}
