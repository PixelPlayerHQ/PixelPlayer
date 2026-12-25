package com.pixel.player.data.database

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class LibraryQueryBuilderTest {

    @Test
    fun `title sort reads the folded titles from their index`() {
        val query = LibraryQueryBuilder.buildSongsQuery(
            sortOrder = "song_title_az",
            filterMode = 0,
            secondarySortOrder = null
        )

        assertThat(query.sql).doesNotContain("CASE WHEN")
        assertThat(query.sql).endsWith("ORDER BY title_folded ASC, id ASC")
        assertThat(query.argCount).isEqualTo(0)
    }

    @Test
    fun `date_added sort uses direct normalized column without runtime CASE division`() {
        val query = LibraryQueryBuilder.buildSongsQuery(
            sortOrder = "song_date_added",
            filterMode = 1
        )

        assertThat(query.sql).contains("AND songs.source_type = 0")
        assertThat(query.sql).contains("ORDER BY date_added DESC, id DESC")
        assertThat(query.sql).doesNotContain("100000000000000")
    }

    @Test
    fun `folders are filtered without binding any of them`() {
        val query = LibraryQueryBuilder.buildSongsQuery(
            sortOrder = "song_artist",
            filterMode = 0,
            limit = 50,
            offset = 100
        )

        assertThat(query.sql).contains(IN_INCLUDED_FOLDER)
        assertThat(query.sql).contains("ORDER BY artist_name_folded ASC, title_folded ASC, id ASC")
        assertThat(query.sql).endsWith("LIMIT ? OFFSET ?")
        assertThat(query.argCount).isEqualTo(2)
    }

    @Test
    fun `favorites date liked sort emits direct timestamp order`() {
        val query = LibraryQueryBuilder.buildFavoriteSongsQuery(
            sortOrder = "liked_date_liked",
            filterMode = 0
        )

        assertThat(query.sql).doesNotContain("CASE WHEN")
        assertThat(query.sql).endsWith("ORDER BY favorites.timestamp DESC, favorites.songId DESC")
    }

    @Test
    fun `albums and artists only group songs to sort by their number`() {
        val albumQuery = LibraryQueryBuilder.buildAlbumsQuery(
            filterMode = 0,
            sortOrder = "album_title_az",
            minTracks = 1
        )
        val artistQuery = LibraryQueryBuilder.buildArtistsQuery(
            byAlbumArtist = false,
            filterMode = 0,
            sortOrder = "artist_name_az",
            minTracks = 1
        )

        val artistsBySongCount = LibraryQueryBuilder.buildArtistsQuery(
            byAlbumArtist = false,
            filterMode = 0,
            sortOrder = "artist_num_songs_desc",
            minTracks = 3
        )

        assertThat(albumQuery.sql).doesNotContain("GROUP BY")
        assertThat(artistQuery.sql).doesNotContain("GROUP BY")
        assertThat(artistsBySongCount.sql).contains("GROUP BY song_artist_cross_ref.artist_id HAVING COUNT(*) >= ?")
    }

    @Test
    fun `keyset query emits row-value B-tree seek without OFFSET for forward and backward scroll`() {
        val spec = LibraryQueryBuilder.KeysetSortSpec.resolveOrNull("song_title_az", null)!!
        val forward = LibraryQueryBuilder.buildSongsKeysetPageQuery(
            spec = spec,
            filterMode = 0,
            anchorSortValue = "midnight",
            anchorSongId = 42L,
            forward = true,
            limit = 50
        )
        assertThat(forward.sql).contains("AND (title_folded, id) > (?, ?)")
        assertThat(forward.sql).endsWith("ORDER BY title_folded ASC, id ASC LIMIT ?")
        assertThat(forward.sql).doesNotContain("OFFSET")
        assertThat(forward.argCount).isEqualTo(3)

        val backward = LibraryQueryBuilder.buildSongsKeysetPageQuery(
            spec = spec,
            filterMode = 1,
            anchorSortValue = "midnight",
            anchorSongId = 42L,
            forward = false,
            limit = 50
        )
        assertThat(backward.sql).contains("AND songs.source_type = 0 AND (title_folded, id) < (?, ?)")
        assertThat(backward.sql).endsWith("ORDER BY title_folded DESC, id DESC LIMIT ?")
        assertThat(backward.sql).doesNotContain("OFFSET")

        // Secondary sort disables keyset so composite tie-breaking stays exact.
        assertThat(LibraryQueryBuilder.KeysetSortSpec.resolveOrNull("song_title_az", "song_artist")).isNull()
    }
}
