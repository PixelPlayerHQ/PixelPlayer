package com.pixel.player.data.database

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.SearchResultItem
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.FolderTreeBuilder
import com.pixel.player.data.repository.MusicRepositoryImpl
import com.pixel.player.utils.GenreParser
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class MusicDaoTest {

    private lateinit var musicDao: MusicDao
    private lateinit var db: PixelPlayerDatabase

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        musicDao = db.musicDao()
    }

    @After
    @Throws(IOException::class)
    fun closeDb() {
        db.close()
    }

    private fun createSongEntity(
        id: Long,
        title: String,
        artist: String,
        album: String,
        path: String,
        genre: String = "Pop",
        artistId: Long = 101L,
        albumId: Long = 201L,
        trackNumber: Int = 1,
        discNumber: Int? = null
    ): SongEntity {
        return SongEntity(
            id = id,
            title = title,
            artistName = artist,
            artistId = artistId,
            albumName = album,
            albumId = albumId,
            contentUriString = "uri_$id",
            albumArtUriString = "art_uri_$id",
            duration = 180000,
            genre = genre,
            filePath = path,
            parentDirectoryPath = path.substringBeforeLast("/"),
            year = 2023,
            trackNumber = trackNumber,
            discNumber = discNumber
        )
    }

    @Test
    fun aMusicBrainzMatchFillsTheNamesMediaStoreCallsUnknown() = runBlocking {
        insertSongsWithParents(
            listOf(
                createSongEntity(1L, "Numb", "<unknown>", "<unknown>", "/music/a.mp3"),
                createSongEntity(2L, "Numb", "My name", "My album", "/music/b.mp3", artistId = 102L, albumId = 202L)
            )
        )

        val linkinPark = ArtistRef(ArtistIds.forName("Linkin Park"), "Linkin Park", isPrimary = true)
        for (id in 1L..2L) {
            musicDao.applyMusicBrainzMatchAndArtistLinks(
                id, "Numb", "Linkin Park", listOf(linkinPark), "Meteora", 2003, "recording", null, null
            )
        }

        val untagged = requireNotNull(musicDao.getSongByIdOnce(1L))
        val tagged = requireNotNull(musicDao.getSongByIdOnce(2L))
        assertEquals("Linkin Park" to "Meteora", untagged.artistName to untagged.albumName)
        assertEquals("My name" to "My album", tagged.artistName to tagged.albumName)
        // Lists, the player and the artist page read the links, not the name.
        assertEquals(linkinPark.id, untagged.artistId)
        assertEquals("Linkin Park", untagged.toSong().displayArtist)
        assertEquals(listOf(linkinPark.id), musicDao.getCrossRefsForSong(1L).map { it.artistId })
        assertEquals(102L, tagged.artistId)
        assertEquals(listOf("Linkin Park", "My name"), musicDao.getAllArtistsListRaw().map { it.name }.sorted())
    }

    @Test
    fun aMusicBrainzMatchWithoutAReleaseKeepsTheAlbum() = runBlocking {
        insertSongsWithParents(listOf(createSongEntity(1L, "Numb", "Linkin Park", "Unknown Album", "/music/a.mp3")))

        musicDao.applyMusicBrainzMatch(1L, "Numb", "Linkin Park", "", 0, "recording", null, null)

        assertEquals("Unknown Album", requireNotNull(musicDao.getSongByIdOnce(1L)).albumName)
    }

    private suspend fun insertSongsWithParents(songs: List<SongEntity>) {
        val artists = songs
            .distinctBy(SongEntity::artistId)
            .map { song -> createArtistEntity(song.artistId, song.artistName) }
        val albums = songs
            .distinctBy(SongEntity::albumId)
            .map { song ->
                createAlbumEntity(
                    id = song.albumId,
                    title = song.albumName,
                    artistId = song.artistId,
                    artistName = song.artistName
                )
            }

        musicDao.insertMusicData(songs, albums, artists)
    }

    private suspend fun insertAlbumSortFixture(): Pair<List<Long>, List<Long>> {
        musicDao.insertArtists(listOf(createArtistEntity(101L, "Artist")))
        musicDao.insertAlbums(
            listOf(
                createAlbumEntity(201L, "Alpha"),
                createAlbumEntity(202L, "Beta")
            )
        )

        musicDao.insertSongs(
            listOf(
                createSongEntity(11L, "Zeta Track Two", "Artist", "Alpha", "/alpha/11.mp3", albumId = 201L, trackNumber = 2, discNumber = 1),
                createSongEntity(12L, "Track One", "Artist", "Alpha", "/alpha/12.mp3", albumId = 201L, trackNumber = 1, discNumber = 1),
                createSongEntity(13L, "Zulu Unknown", "Artist", "Alpha", "/alpha/13.mp3", albumId = 201L, trackNumber = 0, discNumber = 1),
                createSongEntity(14L, "Disc Two", "Artist", "Alpha", "/alpha/14.mp3", albumId = 201L, trackNumber = 1, discNumber = 2),
                createSongEntity(15L, "Track Three", "Artist", "Alpha", "/alpha/15.mp3", albumId = 201L, trackNumber = 3, discNumber = 0),
                createSongEntity(16L, "Alpha Track Two", "Artist", "Alpha", "/alpha/16.mp3", albumId = 201L, trackNumber = 2, discNumber = null),
                createSongEntity(17L, "Alpha Track Two", "Artist", "Alpha", "/alpha/17.mp3", albumId = 201L, trackNumber = 2, discNumber = null),
                createSongEntity(18L, "Alpha Unknown", "Artist", "Alpha", "/alpha/18.mp3", albumId = 201L, trackNumber = -1, discNumber = 1),
                createSongEntity(21L, "Beta Disc Two", "Artist", "Beta", "/beta/21.mp3", albumId = 202L, trackNumber = 1, discNumber = 2),
                createSongEntity(22L, "Beta Track Two", "Artist", "Beta", "/beta/22.mp3", albumId = 202L, trackNumber = 2, discNumber = 1),
                createSongEntity(23L, "Beta Track One", "Artist", "Beta", "/beta/23.mp3", albumId = 202L, trackNumber = 1, discNumber = 1)
            )
        )

        val alphaOrder = listOf(12L, 16L, 17L, 11L, 15L, 18L, 13L, 14L)
        val betaOrder = listOf(23L, 22L, 21L)
        return (alphaOrder + betaOrder) to (betaOrder + alphaOrder)
    }

    private suspend fun PagingSource<Int, SongEntity>.loadIds(): List<Long> {
        val result = load(
            PagingSource.LoadParams.Refresh(
                key = null,
                loadSize = 100,
                placeholdersEnabled = false
            )
        )
        return (result as PagingSource.LoadResult.Page<Int, SongEntity>).data.map(SongEntity::id)
    }

    private fun createAlbumEntity(
        id: Long,
        title: String,
        artistId: Long = 101L,
        artistName: String = "Artist"
    ): AlbumEntity {
        return AlbumEntity(
            id = id,
            title = title,
            artistName = artistName,
            artistId = artistId,
            albumArtUriString = "art_uri_$id",
            songCount = 5,
            dateAdded = 0L,
            year = 2023
        )
    }

    private fun createArtistEntity(id: Long, name: String): ArtistEntity {
        return ArtistEntity(id = id, name = name, trackCount = 10, imageUrl = null)
    }

    @Test
    @Throws(Exception::class)
    fun insertAndGetSongs() = runTest {
        val songList = listOf(
            createSongEntity(1L, "Song A", "Artist 1", "Album X", "/path/a/songA.mp3"),
            createSongEntity(
                2L,
                "Song B",
                "Artist 2",
                "Album Y",
                "/path/b/songB.mp3",
                genre = "Rock",
                artistId = 102L,
                albumId = 202L
            )
        )
        insertSongsWithParents(songList)

        val retrievedSongs = musicDao.getSongs().first()
        assertEquals(2, retrievedSongs.size)
        assertEquals("Song A", retrievedSongs[0].title)
        assertEquals("Song B", retrievedSongs[1].title)
    }

    @Test
    @Throws(Exception::class)
    fun insertAndGetAlbums() = runTest {
        val artists = listOf(createArtistEntity(101L, "Artist 1"))
        val albums = listOf(
            createAlbumEntity(201L, "Album X", artistName = "Artist 1"),
            createAlbumEntity(202L, "Album Y", artistName = "Artist 1")
        )
        val songs = listOf(
            createSongEntity(1L, "Song A", "Artist 1", "Album X", "/path/a/songA.mp3"),
            createSongEntity(2L, "Song B", "Artist 1", "Album X", "/path/a/songB.mp3")
        )
        musicDao.insertMusicData(songs, albums, artists)
        
        val retrievedAlbums = musicDao.getAlbumsPage(0, "album_title_az", minTracks = 1, limit = 100, offset = 0)
        
        assertEquals(1, retrievedAlbums.size)
        assertEquals("Album X", retrievedAlbums[0].title)
        assertEquals(2, retrievedAlbums[0].songCount)
    }

    @Test
    @Throws(Exception::class)
    fun insertAndGetArtists() = runTest {
        val artists = listOf(
            createArtistEntity(101L, "Artist 1"),
            createArtistEntity(102L, "Artist 2")
        )
        val albums = listOf(createAlbumEntity(201L, "Album X", artistName = "Artist 1"))
        val songs = listOf(
            createSongEntity(1L, "Song A", "Artist 1", "Album X", "/path/a/songA.mp3")
        )
        musicDao.insertMusicData(songs, albums, artists)

        val retrievedArtists = musicDao.getArtists().first()
        assertEquals(1, retrievedArtists.size)
        assertEquals("Artist 1", retrievedArtists[0].name)
    }

    @Test
    @Throws(Exception::class)
    fun insertMusicData_insertsNewWithoutClearingExisting() = runTest {
        val oldSong = createSongEntity(
            1L,
            "Old Song",
            "Old Artist",
            "Old Album",
            "/old/path/old.mp3",
            artistId = 1001L,
            albumId = 2001L
        )
        insertSongsWithParents(listOf(oldSong))

        val songs = listOf(
            createSongEntity(10L, "Song A", "Artist 1", "Album X", "/path/a/songA.mp3")
        )
        val albums = listOf(
            createAlbumEntity(201L, "Album X")
        )
        val artists = listOf(
            createArtistEntity(101L, "Artist 1")
        )

        musicDao.insertMusicData(songs, albums, artists)

        val oldSongRetrieved = musicDao.getSongById(1L).first()
        assertNotNull(oldSongRetrieved)
        
        val newSongRetrieved = musicDao.getSongById(10L).first()
        assertNotNull(newSongRetrieved)
    }

    @Test
    fun lyricSearchBatch_usesSavedLyricsBeforeEmbeddedAndSkipsExcludedFolders() = runTest {
        val songs = listOf(
            createSongEntity(1L, "One", "Artist", "Album", "/p1/one.mp3").copy(lyrics = "Embedded override"),
            createSongEntity(2L, "Two", "Artist", "Album", "/p1/two.mp3").copy(lyrics = "Embedded only"),
            createSongEntity(3L, "Three", "Artist", "Album", "/p2/three.mp3").copy(lyrics = "Hidden"),
            createSongEntity(4L, "Four", "Artist", "Album", "/p1/four.mp3")
        )
        insertSongsWithParents(songs)
        db.lyricsDao().insert(LyricsEntity(songId = 1L, content = "Saved override"))

        db.localSongDao().setExcludedFolders(setOf("/p2"))
        val first = musicDao.getSongLyricSearchBatch(Long.MIN_VALUE, 1)
        val next = musicDao.getSongLyricSearchBatch(first.single().id, 10)

        assertEquals(listOf(SongLyricSearchRow(1L, "Saved override")), first)
        assertEquals(listOf(SongLyricSearchRow(2L, "Embedded only")), next)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun lyricsSearch_updatesWhenSavedOrEmbeddedLyricsChangeWithoutANewQuery() = runBlocking {
        val savedSong = createSongEntity(1L, "One", "Artist", "Album", "/music/one.mp3")
        val embeddedSong = createSongEntity(2L, "Two", "Artist", "Album", "/music/two.mp3")
        insertSongsWithParents(listOf(savedSong, embeddedSong))
        val preferences = mockk<UserPreferencesRepository> {
            every { allowedDirectoriesFlow } returns flowOf(emptySet())
            every { blockedDirectoriesFlow } returns flowOf(emptySet())
        }
        val repositoryScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val repository = MusicRepositoryImpl(
            context = ApplicationProvider.getApplicationContext(),
            userPreferencesRepository = preferences,
            playlistPreferencesRepository = mockk(),
            searchHistoryDao = db.searchHistoryDao(),
            musicDao = musicDao,
            database = db,
            lyricsRepository = mockk(),
            songRepository = mockk(),
            favoritesDao = db.favoritesDao(),
            artistImageRepository = mockk(),
            folderTreeBuilder = FolderTreeBuilder(),
            localSongStoreProvider = mockk(),
            repositoryScope = repositoryScope
        )

        val updates = repository.searchAll("the amber sky", SearchFilterType.LYRICS)
            .map { results -> results.filterIsInstance<SearchResultItem.SongItem>().map { it.song.id } }
            .distinctUntilChanged()
            .produceIn(this)
        try {
            withTimeout(10_000) {
                assertEquals(emptyList<String>(), updates.receive())

                db.lyricsDao().insert(LyricsEntity(savedSong.id, "[00:01.00]The amber sky"))
                assertEquals(listOf("1"), updates.receive())

                db.lyricsDao().insert(LyricsEntity(savedSong.id, "Replaced with another verse"))
                assertEquals(emptyList<String>(), updates.receive())

                musicDao.updateLyrics(embeddedSong.id, "The amber sky")
                assertEquals(listOf("2"), updates.receive())
            }
        } finally {
            updates.cancel()
            // It would go on after the database is closed.
            repositoryScope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun albumSort_ordersEveryLibraryQueryByDiscAndTrackWithinAlbum() = runTest {
        val (ascending, descending) = insertAlbumSortFixture()

        listOf(
            "song_album" to ascending,
            "song_album_desc" to descending
        ).forEach { (sortOrder, expectedIds) ->
            assertEquals(
                expectedIds,
                musicDao.getSongIdsSorted(sortOrder, 0)
            )
            assertEquals(
                expectedIds,
                musicDao.getSongsPage(sortOrder, 0, 100, 0).map(SongEntity::id)
            )
            assertEquals(
                expectedIds,
                musicDao.getSongsPaginated(sortOrder, 0).loadIds()
            )
        }
    }

    @Test
    fun secondaryAlbumSort_groupsAlbumsWithinEachArtistInPageAndQueueOrder() = runTest {
        insertSongsWithParents(
            listOf(
                createSongEntity(1, "Zulu", "Artist A", "Alpha", "/music/1.mp3", trackNumber = 1),
                createSongEntity(2, "Bravo", "Artist A", "Alpha", "/music/2.mp3", trackNumber = 2),
                createSongEntity(3, "Alpha", "Artist A", "Beta", "/music/3.mp3", albumId = 202),
                createSongEntity(4, "Another", "Artist B", "Alpha", "/music/4.mp3", artistId = 102, albumId = 203)
            )
        )
        val primary = "song_artist"
        assertEquals(listOf(3L, 2L, 1L, 4L), musicDao.getSongIdsSorted(primary, 0))
        listOf(
            "song_album" to listOf(1L, 2L, 3L, 4L),
            "song_album_desc" to listOf(3L, 1L, 2L, 4L)
        ).forEach { (secondary, expected) ->
            assertEquals(expected, musicDao.getSongIdsSorted(primary, 0, secondary))
            assertEquals(expected, musicDao.getSongsPaginated(primary, 0, secondary).loadIds())
            assertEquals(expected, musicDao.getSongsPage(primary, 0, 100, 0, secondary).map(SongEntity::id))
        }
    }

    @Test
    fun artistMinimum_countsOnlyVisibleSongsForTheActiveGrouping() = runTest {
        val songs = listOf(
            createSongEntity(1, "First", "Artist A", "Alpha", "/allowed/1.mp3").copy(albumArtistId = 101),
            createSongEntity(2, "Second", "Artist A", "Alpha", "/allowed/2.mp3").copy(albumArtistId = 101),
            createSongEntity(3, "Third", "Artist B", "Beta", "/allowed/3.mp3", artistId = 102, albumId = 202)
                .copy(albumArtistId = 101),
            createSongEntity(4, "Fourth", "Artist B", "Beta", "/hidden/4.mp3", artistId = 102, albumId = 202)
                .copy(albumArtistId = 102)
        )
        insertSongsWithParents(songs)
        musicDao.insertSongArtistCrossRefs(songs.map { SongArtistCrossRef(songId = it.id, artistId = it.artistId, isPrimary = true) })

        db.localSongDao().setExcludedFolders(setOf("/hidden"))
        val sort = "artist_name_az"
        val trackArtists = musicDao.getArtistsPaginated(0, sort, minTracks = 2).loadArtists()
        assertEquals(listOf(101L to 2), trackArtists.map { it.id to it.trackCount })
        assertEquals(trackArtists, musicDao.getArtistsPage(0, sort, 100, 0, minTracks = 2))
        assertEquals(listOf(101L, 102L), musicDao.getArtistsPaginated(0, sort).loadArtists().map(ArtistEntity::id))

        val albumArtists = musicDao.getArtistsPaginatedByAlbumArtist(0, sort, minTracks = 3).loadArtists()
        assertEquals(listOf(101L to 3), albumArtists.map { it.id to it.trackCount })
        assertEquals(albumArtists, musicDao.getArtistsPageByAlbumArtist(0, sort, 100, 0, minTracks = 3))
    }

    @Test
    fun songsForArtist_unionsTrackAndAlbumArtistRolesWithoutDuplicates() = runTest {
        // Issues #292/#299: A is a track artist on B's album, a guest on another B track and
        // primary on a track with no cross-ref row; C only exists as a compilation album
        // artist. Every role must surface the song, exactly once.
        val songs = listOf(
            createSongEntity(1, "Alpha Guest", "Artist A", "Album", "/music/1.mp3", artistId = 101)
                .copy(albumArtistId = 102),
            createSongEntity(2, "Bravo Own", "Artist B", "Album", "/music/2.mp3", artistId = 102)
                .copy(albumArtistId = 102),
            createSongEntity(3, "Charlie Feature", "Artist B", "Album", "/music/3.mp3", artistId = 102)
                .copy(albumArtistId = 102),
            createSongEntity(4, "Delta Compilation", "Artist B", "Album", "/music/4.mp3", artistId = 102)
                .copy(albumArtistId = 103),
            createSongEntity(5, "Echo Unrelated", "Artist D", "Album", "/music/5.mp3", artistId = 104)
                .copy(albumArtistId = 104),
            createSongEntity(6, "Foxtrot No CrossRef", "Artist A", "Album", "/music/6.mp3", artistId = 101)
                .copy(albumArtistId = 102)
        )
        musicDao.insertMusicData(
            songs = songs,
            albums = listOf(createAlbumEntity(201L, "Album")),
            artists = listOf(
                createArtistEntity(101L, "Artist A"),
                createArtistEntity(102L, "Artist B"),
                createArtistEntity(103L, "Various Artists"),
                createArtistEntity(104L, "Artist D")
            )
        )
        musicDao.insertSongArtistCrossRefs(
            listOf(
                SongArtistCrossRef(songId = 1L, artistId = 101L, isPrimary = true),
                SongArtistCrossRef(songId = 2L, artistId = 102L, isPrimary = true),
                SongArtistCrossRef(songId = 3L, artistId = 102L, isPrimary = true),
                SongArtistCrossRef(songId = 3L, artistId = 101L, isPrimary = false),
                SongArtistCrossRef(songId = 4L, artistId = 102L, isPrimary = true),
                SongArtistCrossRef(songId = 5L, artistId = 104L, isPrimary = true)
            )
        )

        assertEquals(listOf(1L, 3L, 6L), musicDao.getSongsForArtist(101L).first().map(SongEntity::id))
        assertEquals(listOf(1L, 2L, 3L, 4L, 6L), musicDao.getSongsForArtist(102L).first().map(SongEntity::id))
        assertEquals(listOf(4L), musicDao.getSongsForArtist(103L).first().map(SongEntity::id))
        assertEquals(listOf(5L), musicDao.getSongsForArtist(104L).first().map(SongEntity::id))
        assertEquals(listOf(1L, 3L, 6L), musicDao.getSongsForArtistList(101L).map(SongEntity::id))
    }

    @Test
    fun homeMixPreviewSongs_ordersByDateAddedNotByLaterEdits() = runTest {
        val songs = listOf(
            // Added in 2023, tags edited much later: an edit must not make it "recently added".
            createSongEntity(1, "Edited", "Artist", "Album", "/music/1.mp3")
                .copy(dateAdded = 1_700_000_000_000L, mediaStoreDateModified = 1_900_000_000L),
            createSongEntity(2, "Oldest", "Artist", "Album", "/music/2.mp3")
                .copy(dateAdded = 1_600_000_000_000L),
            createSongEntity(3, "Older", "Artist", "Album", "/music/3.mp3")
                .copy(dateAdded = 1_650_000_000_000L),
            createSongEntity(4, "Newest", "Artist", "Album", "/music/4.mp3")
                .copy(dateAdded = 1_750_000_000_000L)
        )
        insertSongsWithParents(songs)

        assertEquals(
            listOf(4L, 1L, 3L, 2L),
            musicDao.getHomeMixPreviewSongs(limit = 10)
                .first()
                .map(SongEntity::id)
        )
    }

    @Test
    fun albumArtist_isTheOneTheAlbumNames() = runTest {
        musicDao.insertMusicData(
            songs = listOf(
                createSongEntity(1, "One", "Singer", "Hits", "/music/1.mp3")
                    .copy(albumArtist = "Various Artists", albumArtistId = 103),
                createSongEntity(2, "Two", "Guest", "Hits", "/music/2.mp3", artistId = 102)
                    .copy(albumArtist = "Various Artists", albumArtistId = 103),
                createSongEntity(3, "Untagged", "Singer", "Hits", "/music/3.mp3").copy(albumArtistId = 101),
                createSongEntity(4, "Four", "Guest", "Mixtape", "/music/4.mp3", artistId = 102, albumId = 202)
                    .copy(albumArtistId = 102),
                createSongEntity(5, "Five", "Singer", "Solo", "/music/5.mp3", albumId = 203).copy(albumArtistId = 101)
            ),
            albums = listOf(
                createAlbumEntity(201, "Hits").copy(albumArtist = "Various Artists"),
                // A compilation without album artist tags, whose display artist is no library artist.
                createAlbumEntity(202, "Mixtape", artistId = 0, artistName = "Various Artists"),
                createAlbumEntity(203, "Solo", artistName = "Singer")
            ),
            artists = listOf(
                createArtistEntity(101, "Singer"),
                createArtistEntity(102, "Guest"),
                createArtistEntity(103, "Various Artists")
            )
        )

        assertEquals("Various Artists", musicDao.getAlbumArtist(201).first()?.name)
        assertEquals(null, musicDao.getAlbumArtist(202).first())
        assertEquals("Singer", musicDao.getAlbumArtist(203).first()?.name)
    }

    private suspend fun PagingSource<Int, ArtistEntity>.loadArtists(): List<ArtistEntity> {
        val result = load(PagingSource.LoadParams.Refresh(key = null, loadSize = 100, placeholdersEnabled = false))
        return (result as PagingSource.LoadResult.Page<Int, ArtistEntity>).data
    }

    @Test
    fun albumSort_ordersEveryFavoriteQueryByDiscAndTrackWithinAlbum() = runTest {
        val (ascending, descending) = insertAlbumSortFixture()
        db.favoritesDao().insertAll(
            (ascending + descending)
                .distinct()
                .map { songId -> FavoritesEntity(songId = songId, timestamp = songId) }
        )

        listOf(
            "liked_album" to ascending,
            "liked_album_desc" to descending
        ).forEach { (sortOrder, expectedIds) ->
            assertEquals(
                expectedIds,
                musicDao.getFavoriteSongIdsSorted(sortOrder, 0)
            )
            assertEquals(
                expectedIds,
                musicDao.getFavoriteSongsPage(sortOrder, 0, 100, 0).map(SongEntity::id)
            )
            assertEquals(
                expectedIds,
                musicDao.getFavoriteSongsPaginated(sortOrder, 0).loadIds()
            )
        }
    }

    @Test
    fun albumDetail_ordersUnknownDiscAsDiscOneAndUnknownTracksLast() = runTest {
        val (ascending, _) = insertAlbumSortFixture()

        assertEquals(
            ascending.take(8),
            musicDao.getSongsByAlbumId(201L).first().map(SongEntity::id)
        )
    }

    @Test
    fun genreQueries_findGenresListedAfterNulAndValuesBlankWithAnyWhitespace() = runTest {
        val taggedGenres = mapOf(
            1L to "Rock\u0000Pop",
            2L to "Pop",
            3L to "Rock",
            4L to "Unknown Pleasures; Post-Punk"
        )
        // Every character the Unknown query trims, alone, plus values SQLite cannot read past a NUL in.
        val blankValues = listOf(";\t|", "\u0000", "\u0000Unknown", "<unknown>") +
            GenreParser.noGenreCharacters.map(Char::toString)
        val blankGenres = blankValues.mapIndexed { index, genre -> 100L + index to genre }.toMap()
        insertSongsWithParents(
            (taggedGenres + blankGenres).map { (id, genre) ->
                createSongEntity(id, "Song $id", "Artist", "Album", "/music/$id.mp3", genre = genre)
            }
        )

        val popIds = musicDao.getSongsWithGenreLike(GenreParser.likePattern("Pop"))
            .first()
            .filter { song -> GenreParser.matches(song.genre, "Pop") }
            .map(SongEntity::id)
        val unknownIds = musicDao.getUnknownGenreSongCandidates(GenreParser.noGenreCharacters)
            .first()
            .filter { song -> GenreParser.split(song.genre).isEmpty() }
            .map(SongEntity::id)

        assertEquals(listOf(1L, 2L), popIds.sorted())
        assertEquals(blankGenres.keys.sorted(), unknownIds.sorted())
    }

    @Test
    fun genreQueries_findEverySpellingThatNormalizesToTheSameGenre() = runTest {
        val composed = "\u00C9lectro"
        val decomposed = "E\u0301lectro"
        // KELVIN SIGN, which NFC turns into a plain 'K'.
        val kelvinKPop = "\u212A-Pop"
        insertSongsWithParents(
            listOf(
                createSongEntity(1L, "Song 1", "Artist", "Album", "/music/1.mp3", genre = composed),
                createSongEntity(2L, "Song 2", "Artist", "Album", "/music/2.mp3", genre = "House; $decomposed"),
                createSongEntity(3L, "Song 3", "Artist", "Album", "/music/3.mp3", genre = "Electro"),
                createSongEntity(4L, "Song 4", "Artist", "Album", "/music/4.mp3", genre = "K-Pop"),
                createSongEntity(5L, "Song 5", "Artist", "Album", "/music/5.mp3", genre = kelvinKPop)
            )
        )

        suspend fun songIdsInGenre(genre: String): List<Long> =
            musicDao.getSongsWithGenreLike(GenreParser.likePattern(genre))
                .first()
                .filter { song -> GenreParser.matches(song.genre, genre) }
                .map(SongEntity::id)
                .sorted()

        assertEquals(listOf(1L, 2L), songIdsInGenre(composed))
        assertEquals(listOf(1L, 2L), songIdsInGenre(decomposed))
        assertEquals(listOf(3L), songIdsInGenre("Electro"))
        assertEquals(listOf(4L, 5L), songIdsInGenre("K-Pop"))
        assertEquals(listOf(4L, 5L), songIdsInGenre(kelvinKPop))
    }

    @Test
    fun insertSongs_keepsTheMusicBrainzMatchMadeAfterTheSyncReadTheServerSong() = runTest {
        val fromServer = createSongEntity(-1L, "Song", "Artist", "Album", "/1.mp3")
            .copy(sourceType = SourceType.NAVIDROME, year = 0)
        insertSongsWithParents(listOf(fromServer.copy(year = 1999, mbRecordingId = "new", mbReleaseId = "release")))

        musicDao.insertSongs(listOf(fromServer.copy(title = "New title")))

        val stored = musicDao.getSongsByIdsForSync(listOf(-1L)).single()
        assertEquals("New title", stored.title)
        assertEquals(listOf("new", "release", 1999), listOf(stored.mbRecordingId, stored.mbReleaseId, stored.year))
    }

    @Test
    fun tagEdit_storesOnlyTheGivenFieldsAndMarksOnlyChangedNames() = runTest {
        insertSongsWithParents(
            listOf(
                createSongEntity(1L, "Song", "Artist", "Album", "/music/1.mp3", genre = "Pop", trackNumber = 3, discNumber = 2)
                    .copy(albumArtist = "Album artist", albumUserEdited = true)
            )
        )

        suspend fun edit(title: String? = null, albumArtist: String? = null, genre: String? = null, trackNumber: Int? = null, discNumber: Int? = null) =
            musicDao.updateSongMetadataAndArtistLinks(1L, title, null, null, null, albumArtist, genre, trackNumber, discNumber)

        edit(genre = "Rock")
        val genreOnly = checkNotNull(musicDao.getSongByIdOnce(1L))
        assertEquals("Rock", genreOnly.genre)
        assertEquals(listOf("Song", "Artist", "Album", "Album artist"), genreOnly.run { listOf(title, artistName, albumName, albumArtist) })
        assertEquals(3 to 2, genreOnly.trackNumber to genreOnly.discNumber)
        assertEquals(
            listOf(false, false, true, true),
            genreOnly.run { listOf(titleUserEdited, artistUserEdited, albumUserEdited, genreUserEdited) }
        )

        edit(title = "Song", albumArtist = "", trackNumber = 0, discNumber = 0)
        val cleared = checkNotNull(musicDao.getSongByIdOnce(1L))
        assertEquals(false, cleared.titleUserEdited)
        assertEquals(null, cleared.albumArtist)
        assertEquals(0 to null, cleared.trackNumber to cleared.discNumber)

        // The title column ignores letter case when it compares; an edit of the case still counts.
        edit(title = "SONG")
        assertEquals(true, checkNotNull(musicDao.getSongByIdOnce(1L)).titleUserEdited)
    }

    @Test
    fun tagEdit_linksTheNewArtistsAndCountsTheOldOnesAgain() = runTest {
        fun artist(name: String) = ArtistEntity(id = ArtistIds.forName(name), name = name, trackCount = 0)
        val songs = listOf(1L, 2L).map { id ->
            createSongEntity(id, "Song $id", "Old", "Album", "/music/$id.mp3", artistId = ArtistIds.forName("Old"))
        }
        musicDao.insertArtists(listOf(artist("Old"), artist("Guest")))
        musicDao.insertAlbums(listOf(createAlbumEntity(201L, "Album", artistId = ArtistIds.forName("Old"))))
        musicDao.insertSongs(songs)
        musicDao.insertSongArtistCrossRefs(
            songs.map { SongArtistCrossRef(it.id, it.artistId, isPrimary = true) } +
                SongArtistCrossRef(1L, ArtistIds.forName("Guest"), isPrimary = false)
        )
        musicDao.refreshArtistTrackCounts()

        val refs = listOf("New", "Old").mapIndexed { index, name -> ArtistRef(ArtistIds.forName(name), name, isPrimary = index == 0) }
        musicDao.updateSongMetadataAndArtistLinks(1L, null, "New; Old", refs, null, null, null, null, null)

        val counts = musicDao.getAllArtistsListRaw().associate { it.name to it.trackCount }
        assertEquals(mapOf("Old" to 2, "New" to 1), counts)
        assertEquals(ArtistIds.forName("New"), checkNotNull(musicDao.getSongByIdOnce(1L)).artistId)

        // Without a new artist the links stay as they are.
        musicDao.updateSongMetadataAndArtistLinks(1L, "Title", null, null, null, null, null, null, null)
        assertEquals(2, musicDao.getCrossRefsForSong(1L).size)
    }
}
