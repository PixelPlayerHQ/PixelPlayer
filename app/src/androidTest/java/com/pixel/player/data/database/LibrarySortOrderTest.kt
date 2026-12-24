package com.pixel.player.data.database

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.utils.foldedNameOrder
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The order and the song counts of the Songs, Albums and Artists tabs. */
@RunWith(AndroidJUnit4::class)
class LibrarySortOrderTest {
    private lateinit var database: PixelPlayerDatabase
    private val dao get() = database.musicDao()

    private val namesInOrder = listOf(
        "\u00A1Ay Carmela!", "\u201CWeird Al\u201D Yankovic", "\u2019Til Tuesday", "1999", "\u00BFD\u00F3nde Est\u00E1s?", "apple", "\u00C7a ira", "\u00E7ay", "Cem", "\u00C7i\u00E7ek", "\u00C9toile", "I\u015F\u0131k", "\u0130stanbul",
        "\u00D6zlem", "Pazar", "\u015Eark\u0131", "Tak", "\u00DCber", "Zebra", "\u042F\u0431\u043B\u043E\u043A\u043E"
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun accentedNamesSortWithTheirLetterInEveryTab() = runBlocking {
        insertOneSongPerName(namesInOrder.shuffled())

        assertThat(dao.getSongsPage("song_title_az", 0, 50, 0).map { it.title }).isEqualTo(namesInOrder)
        assertThat(dao.getSongsPage("song_title_za", 0, 50, 0).map { it.title }).isEqualTo(namesInOrder.reversed())
        assertThat(dao.getSongsPage("song_artist", 1, 50, 0).map { it.artistName }).isEqualTo(namesInOrder)
        assertThat(dao.getSongsPage("song_album", 0, 50, 0).map { it.albumName }).isEqualTo(namesInOrder)
        assertThat(dao.getAlbumsPage(0, "album_title_az", 1, 50, 0).map { it.title }).isEqualTo(namesInOrder)
        assertThat(dao.getAlbumsPage(0, "album_artist_desc", 1, 50, 0).map { it.artistName }).isEqualTo(namesInOrder.reversed())
        assertThat(dao.getArtistsPage(0, "artist_name_az", 50, 0).map { it.name }).isEqualTo(namesInOrder)
        assertThat(dao.getArtistsPage(0, "artist_name_za", 50, 0).map { it.name }).isEqualTo(namesInOrder.reversed())
        // Lists sorted in memory follow the same order.
        assertThat(namesInOrder.shuffled().sortedWith(foldedNameOrder())).isEqualTo(namesInOrder)
    }

    @Test
    fun scrollingTheSongsPageByPageShowsEveryNameOnceInOrder() = runBlocking {
        // Every name twice, so that pages also break between equal names.
        insertOneSongPerName(namesInOrder + namesInOrder.map { it.uppercase() })
        val expected = dao.getSongIdsSorted("song_title_az", 0)
        val source = SongKeysetPagingSource(database, dao, LibraryQueryBuilder.KeysetSortSpec.TITLE_AZ, filterMode = 0)

        val scrolled = ArrayList<Long>()
        var page = source.load(PagingSource.LoadParams.Refresh(null, 3, true)) as PagingSource.LoadResult.Page
        scrolled += page.data.map { it.id }
        while (true) {
            val next = page.nextKey ?: break
            page = source.load(PagingSource.LoadParams.Append(next, 3, true)) as PagingSource.LoadResult.Page
            scrolled += page.data.map { it.id }
        }

        assertThat(scrolled).isEqualTo(expected)
        assertThat(expected).hasSize(2 * namesInOrder.size)
    }

    @Test
    fun aFilterThatLeavesFewSongsGivesTheSameLists() = runBlocking {
        insertSharedLibrary()
        for (filterMode in 1..2) for (sortOrder in listOf("song_title_az", "song_artist_desc", "song_album", "song_date_modified")) {
            fun ids(hasFewSongs: Boolean) = runBlocking {
                dao.getSongsPageRaw(
                    LibraryQueryBuilder.buildSongsQuery(sortOrder = sortOrder, filterMode = filterMode, limit = 50, offset = 10, hasFewSongs = hasFewSongs)
                ).map { it.id }
            }
            assertWithMessage("$sortOrder filter=$filterMode").that(ids(hasFewSongs = true)).isEqualTo(ids(hasFewSongs = false))
        }
    }

    @Test
    fun renamedSongsMoveToTheirNewPlace() = runBlocking {
        insertOneSongPerName(listOf("Alpha", "Mike", "Zulu"))
        fun titles() = runBlocking { dao.getSongsPage("song_title_az", 0, 50, 0).map { it.title } }
        val zulu = dao.getSongIdsSorted("song_title_az", 0).last()

        dao.updateSongMetadata(zulu, "\u00C7ay", null, null, null, null, null, null)
        assertThat(titles()).containsExactly("Alpha", "\u00C7ay", "Mike").inOrder()

        val stored = dao.getSongsByIdsForSync(listOf(zulu)).single()
        dao.insertSongs(listOf(stored.copy(title = "Zebra")))
        assertThat(titles()).containsExactly("Alpha", "Mike", "Zebra").inOrder()

        dao.insertSongs(listOf(stored.copy(title = "Unknown Title", artistName = "<unknown>", albumName = "Unknown Album")))
        dao.applyMusicBrainzMatch(zulu, "\u00C9toile", "\u00C7elik", "\u015Eark\u0131", 2000, "recording", null, null)
        assertThat(titles()).containsExactly("Alpha", "\u00C9toile", "Mike").inOrder()
        assertThat(dao.getSongsPage("song_artist", 0, 50, 0).map { it.artistName })
            .containsExactly("Alpha", "\u00C7elik", "Mike").inOrder()
        assertThat(dao.getSongsPage("song_album", 0, 50, 0).map { it.albumName })
            .containsExactly("Alpha", "Mike", "\u015Eark\u0131").inOrder()
    }

    @Test
    fun aRenamedArtistMovesToItsNewPlace() = runBlocking {
        insertOneSongPerName(listOf("Alpha", "Mike", "Zulu"))
        val zulu = dao.getArtistsPage(0, "artist_name_az", 50, 0).last().id

        dao.updateArtistName(zulu, "\u00C7elik")

        assertThat(dao.getArtistsPage(0, "artist_name_az", 50, 0).map { it.name })
            .containsExactly("Alpha", "\u00C7elik", "Mike").inOrder()
    }

    /** The lists used to join and group every song; counting per row has to give the same lists. */
    @Test
    fun countsMatchGroupingEverySongWithHiddenFoldersAndMinimumTracks() = runBlocking {
        insertSharedLibrary()
        for (excluded in listOf(emptySet(), setOf("/music/3"), setOf("/music/0", "/music/1", "/music/4"))) {
            database.localSongDao().setExcludedFolders(excluded)
            for (filterMode in 0..2) for (minTracks in listOf(1, 2, 6)) {
                val case = "excluded=$excluded filter=$filterMode min=$minTracks"
                for (sortOrder in ALBUM_SORTS) {
                    assertWithMessage("$case $sortOrder")
                        .that(dao.getAlbumsPage(filterMode, sortOrder, minTracks, 500, 0).associate { it.id to it.songCount })
                        .isEqualTo(groupedCounts("songs.album_id", "", filterMode, minTracks))
                }
                for (sortOrder in ARTIST_SORTS) {
                    assertWithMessage("$case $sortOrder")
                        .that(dao.getArtistsPage(filterMode, sortOrder, 500, 0, minTracks).associate { it.id to it.trackCount })
                        .isEqualTo(groupedCounts("song_artist_cross_ref.artist_id", CROSS_REF_JOIN, filterMode, minTracks))
                    assertWithMessage("$case $sortOrder by album artist")
                        .that(dao.getArtistsPageByAlbumArtist(filterMode, sortOrder, 500, 0, minTracks).associate { it.id to it.trackCount })
                        .isEqualTo(groupedCounts("songs.album_artist_id", "", filterMode, minTracks))
                }
            }
        }
    }

    private fun groupedCounts(ownerId: String, join: String, filterMode: Int, minTracks: Int): Map<Long, Int> {
        val source = listOf("1", "songs.source_type = 0", "songs.source_type != 0")[filterMode]
        val sql = """
            SELECT $ownerId, COUNT(songs.id) FROM songs $join
            WHERE songs.parent_directory_path NOT IN (SELECT path FROM excluded_folders) AND $source
            GROUP BY $ownerId HAVING COUNT(songs.id) >= $minTracks
        """
        return database.query(SimpleSQLiteQuery(sql)).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getInt(1)) }
        }
    }

    /** 120 songs of 10 artists on 15 albums in 6 folders, every third from a server, some with a guest. */
    private suspend fun insertSharedLibrary() {
        dao.insertArtists((1L..10L).map { ArtistEntity(it, "Artist $it", trackCount = 0) })
        dao.insertAlbums((1L..15L).map { AlbumEntity(it, "Album $it", "Artist", 1, null, 0, dateAdded = it % 4, year = (it % 3).toInt()) })
        val songs = (1L..120L).map { id ->
            song(id = id, name = "Song $id", artistId = 1 + (id * id) % 10, albumId = 1 + (id * 7) % 15).copy(
                albumArtistId = 1 + (id / 13),
                sourceType = if (id % 3 == 0L) SourceType.NAVIDROME else SourceType.LOCAL,
                parentDirectoryPath = "/music/${id % 6}"
            )
        }
        dao.insertSongs(songs)
        dao.insertSongArtistCrossRefs(
            songs.flatMap { song ->
                val guest = if (song.id % 5 == 0L) 1 + (song.artistId % 10) else null
                listOfNotNull(
                    SongArtistCrossRef(song.id, song.artistId, true),
                    guest?.let { SongArtistCrossRef(song.id, it, false) }
                )
            }
        )
    }

    private suspend fun insertOneSongPerName(names: List<String>) {
        dao.insertArtists(names.mapIndexed { index, name -> ArtistEntity(index + 1L, name, trackCount = 0) })
        dao.insertAlbums(names.mapIndexed { index, name -> AlbumEntity(index + 1L, name, name, index + 1L, null, 0, 0, 0) })
        dao.insertSongs(names.mapIndexed { index, name -> song(index + 1L, name, index + 1L, index + 1L) })
        dao.insertSongArtistCrossRefs(names.indices.map { SongArtistCrossRef(it + 1L, it + 1L, true) })
    }

    private fun song(id: Long, name: String, artistId: Long, albumId: Long) = SongEntity(
        id = id, title = name, artistName = name, artistId = artistId, albumName = name, albumId = albumId,
        contentUriString = "content://$id", albumArtUriString = null, duration = 1_000, genre = null,
        filePath = "/music/$id.mp3", parentDirectoryPath = "/music"
    )

    private companion object {
        const val CROSS_REF_JOIN = "INNER JOIN song_artist_cross_ref ON song_artist_cross_ref.song_id = songs.id"
        val ALBUM_SORTS = listOf("album_title_az", "album_title_za", "album_artist", "album_release_year", "album_date_added", "album_size_desc", "album_size_asc")
        val ARTIST_SORTS = listOf("artist_name_az", "artist_name_za", "artist_num_songs_desc", "artist_num_songs_asc")
    }
}
