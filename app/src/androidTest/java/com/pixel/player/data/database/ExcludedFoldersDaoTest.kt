package com.pixel.player.data.database

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Songs in excluded folders stay in the table until a sync, so every list has to leave them out. */
@RunWith(AndroidJUnit4::class)
class ExcludedFoldersDaoTest {
    private lateinit var database: PixelPlayerDatabase
    private val dao get() = database.musicDao()
    private val localSongDao get() = database.localSongDao()

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .build()
        dao.insertArtists(listOf(ArtistEntity(101, "Artist", 0)))
        dao.insertAlbums(listOf(AlbumEntity(201, "Album", "Artist", 101, null, 0, 0, 2026)))
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun excludedSongsLeaveEveryListAndComeBackWithTheirFolder() = runBlocking<Unit> {
        dao.insertSongs(listOf(song(1, "$ROOT/Music"), song(2, "$ROOT/Calls"), song(3, ROOT)))
        dao.insertSongArtistCrossRefs((1L..3L).map { SongArtistCrossRef(it, 101, true) })

        localSongDao.setExcludedFolders(setOf("$ROOT/Calls"))

        assertThat(shownSongs()).containsExactly(1L, 3L)
        assertThat(dao.getAllSongs().first().map { it.id }).containsExactly(1L, 3L)
        assertThat(dao.getFolderSongs(filterMode = 1).first().map { it.id }).containsExactly(1L, 3L)
        assertThat(dao.getHomeMixPreviewSongs(limit = 10).first().map { it.id }).containsExactly(1L, 3L)
        assertThat(dao.countSongsRaw(LibraryQueryBuilder.buildSongsCountQuery(filterMode = 0))).isEqualTo(2)
        assertThat(dao.getAlbumsPage(0, "album_title_az", minTracks = 1, limit = 100, offset = 0).single().songCount).isEqualTo(2)

        // A sync adds songs in a new folder while another one is excluded.
        dao.insertSongs(listOf(song(4, "$ROOT/Music/New Album")))
        assertThat(shownSongs()).containsExactly(1L, 3L, 4L)

        localSongDao.setExcludedFolders(emptySet())
        assertThat(shownSongs()).containsExactly(1L, 2L, 3L, 4L)
    }

    @Test
    fun anAlbumIsFoundByIdWhileOneOfItsSongsIsInAnIncludedFolder() = runBlocking<Unit> {
        val serverAlbumId = -7_000_000_000_201L
        dao.insertAlbums(listOf(AlbumEntity(serverAlbumId, "Server album", "Artist", 101, null, 0, 0, 2026)))
        dao.insertSongs(
            listOf(
                song(1, "$ROOT/Music"),
                song(2, "$ROOT/Calls"),
                song(-3, "/Cloud/Navidrome").copy(albumId = serverAlbumId)
            )
        )
        suspend fun found() = dao.observeAlbumsByIds(listOf(201, serverAlbumId, 999)).first().map { it.id }

        localSongDao.setExcludedFolders(setOf("$ROOT/Calls"))
        assertThat(found()).containsExactly(201L, serverAlbumId)

        localSongDao.setExcludedFolders(setOf("$ROOT/Calls", "$ROOT/Music"))
        assertThat(found()).containsExactly(serverAlbumId)

        localSongDao.setExcludedFolders(emptySet())
        assertThat(found()).containsExactly(201L, serverAlbumId)
    }

    /** SQLite binds at most 999 values per query on Android 11. */
    @Test
    fun moreThanAThousandFoldersOnBothSidesOfTheRules() = runBlocking {
        val folders = (1L..2_400L).associateWith { "$ROOT/Music/Album $it" }
        dao.insertSongs(folders.map { (id, folder) -> song(id, folder) })

        localSongDao.setExcludedFolders(folders.filterKeys { it % 2 == 0L }.values.toSet())

        val odd = (1L..2_400L).filter { it % 2 == 1L }
        assertThat(shownSongs()).containsExactlyElementsIn(odd)
        assertThat(dao.getSongsByIds((1L..900L).toList()).first()).hasSize(450)
        assertThat(dao.getHomeMixPreviewSongs(limit = 5).first()).hasSize(5)
    }

    @Test
    fun aJumpLandsOnTheSameRowsThatScrollingReaches() = runBlocking {
        dao.insertSongs((1L..1_000L).map { song(it, if (it % 5 == 0L) "$ROOT/Calls" else "$ROOT/Music") })
        localSongDao.setExcludedFolders(setOf("$ROOT/Calls"))
        val order = shownSongs()
        val source = SongKeysetPagingSource(
            database = database,
            musicDao = dao,
            spec = LibraryQueryBuilder.KeysetSortSpec.TITLE_AZ,
            filterMode = 0
        )

        val landed = source.load(
            PagingSource.LoadParams.Refresh<SongPageKey>(SongPageKey.Offset(600), 50, placeholdersEnabled = true)
        ) as PagingSource.LoadResult.Page
        val below = source.load(
            PagingSource.LoadParams.Append(requireNotNull(landed.nextKey), 50, placeholdersEnabled = true)
        ) as PagingSource.LoadResult.Page
        val above = source.load(
            PagingSource.LoadParams.Prepend(requireNotNull(landed.prevKey), 50, placeholdersEnabled = true)
        ) as PagingSource.LoadResult.Page

        assertThat((above.data + landed.data + below.data).map { it.id })
            .containsExactlyElementsIn(order.subList(550, 700)).inOrder()
        assertThat(above.itemsBefore).isEqualTo(550)
        assertThat(below.itemsAfter).isEqualTo(order.size - 700)
    }

    private suspend fun shownSongs(): List<Long> = dao.getSongIdsSorted(sortOrder = "song_title_az", filterMode = 0)

    private fun song(id: Long, folder: String) = SongEntity(
        id = id,
        title = "Song $id",
        artistName = "Artist",
        artistId = 101,
        albumName = "Album",
        albumId = 201,
        contentUriString = "content://$id",
        albumArtUriString = null,
        duration = 1_000,
        genre = null,
        filePath = "$folder/$id.mp3",
        parentDirectoryPath = folder
    )

    private companion object {
        const val ROOT = "/storage/emulated/0"
    }
}
