package com.pixel.player.data.database

import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.sqlite.db.SupportSQLiteQuery
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class SongKeysetPagingSourceTest {

    private fun fakeSong(id: Long, title: String) = SongEntity(
        id = id,
        title = title,
        artistName = "Artist",
        artistId = 1L,
        albumName = "Album",
        albumId = 1L,
        contentUriString = "content://song/$id",
        albumArtUriString = null,
        duration = 180_000L,
        genre = null,
        filePath = "/music/$id.flac",
        parentDirectoryPath = "/music"
    )

    @Test
    fun `refresh, append, and prepend preserve exact placeholder counts and order`() = runTest {
        val allSongs = listOf(
            fakeSong(1, "Alpha"),
            fakeSong(2, "Bravo"),
            fakeSong(3, "Charlie"),
            fakeSong(4, "Delta"),
            fakeSong(5, "Echo")
        )
        val musicDao = mockk<MusicDao>()
        coEvery { musicDao.countSongsRaw(any()) } returns allSongs.size
        coEvery { musicDao.getSongsPageRaw(any()) } answers {
            val sql = firstArg<SupportSQLiteQuery>().sql
            when {
                sql.contains("OFFSET") -> allSongs.subList(0, 2)
                sql.contains("> (?, ?)") -> allSongs.subList(2, 4)
                sql.contains("< (?, ?)") -> allSongs.subList(0, 2).asReversed()
                else -> emptyList()
            }
        }

        val source = SongKeysetPagingSource(
            database = null,
            musicDao = musicDao,
            spec = LibraryQueryBuilder.KeysetSortSpec.TITLE_AZ,
            filterMode = 0
        )

        val refresh = source.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 2, placeholdersEnabled = true)
        ) as PagingSource.LoadResult.Page
        assertThat(refresh.data.map { it.title }).containsExactly("Alpha", "Bravo").inOrder()
        assertThat(refresh.itemsBefore).isEqualTo(0)
        assertThat(refresh.itemsAfter).isEqualTo(3)
        assertThat(refresh.prevKey).isNull()
        assertThat(refresh.nextKey).isEqualTo(SongPageKey.After("Bravo", 2L, 2))

        val append = source.load(
            PagingSource.LoadParams.Append(key = refresh.nextKey!!, loadSize = 2, placeholdersEnabled = true)
        ) as PagingSource.LoadResult.Page
        assertThat(append.data.map { it.title }).containsExactly("Charlie", "Delta").inOrder()
        assertThat(append.itemsBefore).isEqualTo(2)
        assertThat(append.itemsAfter).isEqualTo(1)
        assertThat(append.prevKey).isEqualTo(SongPageKey.Before("Charlie", 3L, 2))
        assertThat(append.nextKey).isEqualTo(SongPageKey.After("Delta", 4L, 4))

        val prepend = source.load(
            PagingSource.LoadParams.Prepend(key = append.prevKey!!, loadSize = 2, placeholdersEnabled = true)
        ) as PagingSource.LoadResult.Page
        assertThat(prepend.data.map { it.title }).containsExactly("Alpha", "Bravo").inOrder()
        assertThat(prepend.itemsBefore).isEqualTo(0)
        assertThat(prepend.itemsAfter).isEqualTo(3)
        assertThat(prepend.prevKey).isNull()
        assertThat(prepend.nextKey).isEqualTo(SongPageKey.After("Bravo", 2L, 2))

        val refreshKey = source.getRefreshKey(
            PagingState(
                pages = listOf(append),
                anchorPosition = 3,
                config = PagingConfig(pageSize = 2, initialLoadSize = 2),
                leadingPlaceholderCount = 2
            )
        )
        assertThat(refreshKey).isEqualTo(SongPageKey.Offset(2))
    }

    @Test
    fun `a jump far down the list loads its rows by position and the ones above by key`() = runTest {
        val rows = (0..9).map { fakeSong(it + 1L, "Song $it") }
        val musicDao = mockk<MusicDao>()
        val queries = mutableListOf<String>()
        coEvery { musicDao.countSongsRaw(any()) } returns rows.size
        coEvery { musicDao.getSongsPageRaw(any()) } answers {
            val sql = firstArg<SupportSQLiteQuery>().sql
            queries += sql
            if (sql.contains("OFFSET")) rows.subList(8, 10) else rows.subList(6, 8).asReversed()
        }
        val source = SongKeysetPagingSource(
            database = null,
            musicDao = musicDao,
            spec = LibraryQueryBuilder.KeysetSortSpec.TITLE_AZ,
            filterMode = 0
        )
        assertThat(source.jumpingSupported).isTrue()

        val landed = source.load(
            PagingSource.LoadParams.Refresh(key = SongPageKey.Offset(8), loadSize = 2, placeholdersEnabled = true)
        ) as PagingSource.LoadResult.Page
        assertThat(landed.data).isEqualTo(rows.subList(8, 10))
        assertThat(landed.itemsBefore).isEqualTo(8)
        assertThat(landed.nextKey).isNull()

        val above = source.load(
            PagingSource.LoadParams.Prepend(key = landed.prevKey!!, loadSize = 2, placeholdersEnabled = true)
        ) as PagingSource.LoadResult.Page
        assertThat(above.data).isEqualTo(rows.subList(6, 8))
        assertThat(above.itemsBefore).isEqualTo(6)
        assertThat(queries.last()).doesNotContain("OFFSET")
    }
}
