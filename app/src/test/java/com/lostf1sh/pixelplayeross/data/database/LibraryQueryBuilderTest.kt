package com.lostf1sh.pixelplayeross.data.database

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class LibraryQueryBuilderTest {

    @Test
    fun `unfiltered title sort emits pure COLLATE NOCASE index-friendly SQL`() {
        val query = LibraryQueryBuilder.buildSongsQuery(
            allowedParentDirs = emptyList(),
            applyDirectoryFilter = false,
            sortOrder = "song_title_az",
            filterMode = 0,
            secondarySortOrder = null
        )

        assertThat(query.sql).doesNotContain("CASE WHEN")
        assertThat(query.sql).doesNotContain(" WHERE ")
        assertThat(query.sql).endsWith("ORDER BY title COLLATE NOCASE ASC, id ASC")
        assertThat(query.argCount).isEqualTo(0)
    }

    @Test
    fun `date_added sort uses direct normalized column without runtime CASE division`() {
        val query = LibraryQueryBuilder.buildSongsQuery(
            allowedParentDirs = emptyList(),
            applyDirectoryFilter = false,
            sortOrder = "song_date_added",
            filterMode = 1
        )

        assertThat(query.sql).contains("WHERE source_type = 0")
        assertThat(query.sql).contains("ORDER BY date_added DESC, id DESC")
        assertThat(query.sql).doesNotContain("100000000000000")
    }

    @Test
    fun `directory filter binds allowed parent dirs cleanly and keeps cloud negative ids`() {
        val query = LibraryQueryBuilder.buildSongsQuery(
            allowedParentDirs = listOf("/storage/Music", "/storage/Download"),
            applyDirectoryFilter = true,
            sortOrder = "song_artist",
            filterMode = 0,
            limit = 50,
            offset = 100
        )

        assertThat(query.sql).contains("WHERE (id < 0 OR parent_directory_path IN (?,?))")
        assertThat(query.sql).contains("ORDER BY artist_name COLLATE NOCASE ASC, title COLLATE NOCASE ASC, id ASC")
        assertThat(query.sql).endsWith("LIMIT ? OFFSET ?")
        assertThat(query.argCount).isEqualTo(4)
    }

    @Test
    fun `favorites date liked sort emits direct timestamp order`() {
        val query = LibraryQueryBuilder.buildFavoriteSongsQuery(
            allowedParentDirs = emptyList(),
            applyDirectoryFilter = false,
            sortOrder = "liked_date_liked",
            filterMode = 0
        )

        assertThat(query.sql).doesNotContain("CASE WHEN")
        assertThat(query.sql).endsWith("ORDER BY favorites.timestamp DESC, favorites.songId DESC")
    }

    @Test
    fun `albums and artists queries omit HAVING when minTracks is 1`() {
        val albumQuery = LibraryQueryBuilder.buildAlbumsQuery(
            allowedParentDirs = emptyList(),
            applyDirectoryFilter = false,
            filterMode = 0,
            sortOrder = "album_title_az",
            minTracks = 1
        )
        val artistQuery = LibraryQueryBuilder.buildArtistsQuery(
            byAlbumArtist = false,
            allowedParentDirs = emptyList(),
            applyDirectoryFilter = false,
            filterMode = 0,
            sortOrder = "artist_name_az",
            minTracks = 1
        )

        assertThat(albumQuery.sql).doesNotContain("HAVING")
        assertThat(albumQuery.sql).doesNotContain("CASE WHEN")
        assertThat(artistQuery.sql).doesNotContain("HAVING")
        assertThat(artistQuery.sql).doesNotContain("CASE WHEN")
    }

    @Test
    fun `keyset query emits row-value B-tree seek without OFFSET for forward and backward scroll`() {
        val spec = LibraryQueryBuilder.KeysetSortSpec.resolveOrNull("song_title_az", null)!!
        val forward = LibraryQueryBuilder.buildSongsKeysetPageQuery(
            spec = spec,
            allowedParentDirs = emptyList(),
            applyDirectoryFilter = false,
            filterMode = 0,
            anchorSortValue = "Midnight",
            anchorSongId = 42L,
            forward = true,
            limit = 50
        )
        assertThat(forward.sql).contains("WHERE (title COLLATE NOCASE, id) > (?, ?)")
        assertThat(forward.sql).endsWith("ORDER BY title COLLATE NOCASE ASC, id ASC LIMIT ?")
        assertThat(forward.sql).doesNotContain("OFFSET")
        assertThat(forward.argCount).isEqualTo(3)

        val backward = LibraryQueryBuilder.buildSongsKeysetPageQuery(
            spec = spec,
            allowedParentDirs = emptyList(),
            applyDirectoryFilter = false,
            filterMode = 1,
            anchorSortValue = "Midnight",
            anchorSongId = 42L,
            forward = false,
            limit = 50
        )
        assertThat(backward.sql).contains("WHERE source_type = 0 AND (title COLLATE NOCASE, id) < (?, ?)")
        assertThat(backward.sql).endsWith("ORDER BY title COLLATE NOCASE DESC, id DESC LIMIT ?")
        assertThat(backward.sql).doesNotContain("OFFSET")

        // Secondary sort disables keyset so composite tie-breaking stays exact.
        assertThat(LibraryQueryBuilder.KeysetSortSpec.resolveOrNull("song_title_az", "song_artist")).isNull()
    }
}
