package com.pixel.player.data.repository

import android.content.Context
import androidx.room.InvalidationTracker
import com.pixel.player.data.database.GenreSongCountRow
import com.pixel.player.data.database.LocalSongDao
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.database.SearchHistoryDao
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.SongLyricSearchRow
import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.SearchResultItem
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.utils.GenreParser
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import app.cash.turbine.test
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test


@ExperimentalCoroutinesApi
class MusicRepositoryImplTest {

    private lateinit var musicRepository: MusicRepositoryImpl
    private val mockMusicDao: MusicDao = mockk()
    private val mockDatabase: PixelPlayerDatabase = mockk()
    private val mockLocalSongDao: LocalSongDao = mockk(relaxed = true)
    private val mockSearchHistoryDao: SearchHistoryDao = mockk(relaxed = true)
    private val mockContext: Context = mockk(relaxed = true)
    private val mockUserPreferencesRepository: UserPreferencesRepository = mockk()
    private val mockPlaylistPreferencesRepository: PlaylistPreferencesRepository = mockk(relaxed = true)
    private val mockLyricsRepository: LyricsRepository = mockk(relaxed = true)
    private val mockSongRepository: SongRepository = mockk(relaxed = true)
    private val mockFavoritesDao: FavoritesDao = mockk(relaxed = true)
    private val mockArtistImageRepository: ArtistImageRepository = mockk(relaxed = true)
    private val mockYouTubeLibrary: YouTubeLibrary = mockk(relaxed = true)

    private val testDispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { mockArtistImageRepository.folderArtworkRevision } returns MutableStateFlow(0L)
        coEvery { mockArtistImageRepository.isFolderArtworkEnabled() } returns true
        coEvery { mockArtistImageRepository.getFolderArtistImageUrl(any(), any()) } returns null
        coEvery { mockArtistImageRepository.getFolderArtistImageUrlAssumeEnabled(any(), any()) } coAnswers {
            mockArtistImageRepository.getFolderArtistImageUrl(firstArg(), secondArg())
        }
        coEvery { mockUserPreferencesRepository.allowedDirectoriesFlow } returns flowOf(emptySet())
        coEvery { mockUserPreferencesRepository.blockedDirectoriesFlow } returns flowOf(emptySet())
        every { mockDatabase.localSongDao() } returns mockLocalSongDao
        every { mockMusicDao.getArtistsWithSongCountsFiltered(any()) } returns flowOf(emptyList())

        musicRepository = MusicRepositoryImpl(
            context = mockContext,
            userPreferencesRepository = mockUserPreferencesRepository,
            playlistPreferencesRepository = mockPlaylistPreferencesRepository,
            searchHistoryDao = mockSearchHistoryDao,
            musicDao = mockMusicDao,
            database = mockDatabase,
            lyricsRepository = mockLyricsRepository,
            songRepository = mockSongRepository,

            favoritesDao = mockFavoritesDao,
            artistImageRepository = mockArtistImageRepository,
            folderTreeBuilder = mockk(relaxed = true),
            localSongStoreProvider = mockk(),
            youTubeLibraryProvider = { mockYouTubeLibrary }
        )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `artist lists prefer folder art and restore remote art after invalidation`() = runTest(testDispatcher) {
        val revision = MutableStateFlow(0L)
        every { mockArtistImageRepository.folderArtworkRevision } returns revision
        every { mockMusicDao.getArtistsForSong(5L) } returns flowOf(
            listOf(ArtistEntity(101L, "Artist", 1, imageUrl = "https://example.com/remote.jpg"))
        )
        coEvery { mockArtistImageRepository.getFolderArtistImageUrl(101L, "Artist") } returns
            "/Music/Artist/artist.jpg"

        musicRepository.getArtistsForSong(5L).test {
            assertEquals("/Music/Artist/artist.jpg", awaitItem().single().effectiveImageUrl)
            coEvery { mockArtistImageRepository.getFolderArtistImageUrl(101L, "Artist") } returns null
            revision.value++
            assertEquals("https://example.com/remote.jpg", awaitItem().single().effectiveImageUrl)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 0) { mockMusicDao.updateArtistImageUrl(any(), any()) }
    }

    @Test
    fun `artist search keeps manually chosen photos ahead of folder art`() = runTest(testDispatcher) {
        every { mockUserPreferencesRepository.groupByAlbumArtistFlow } returns flowOf(true)
        every { mockMusicDao.searchArtists("artist", 1, true, 0) } returns flowOf(
            listOf(ArtistEntity(101L, "Artist", 1, imageUrl = "https://example.com/remote.jpg", customImageUri = "/custom.jpg"))
        )
        assertEquals("/custom.jpg", musicRepository.searchArtists("Artist").first().single().effectiveImageUrl)
        coVerify(exactly = 0) { mockArtistImageRepository.getFolderArtistImageUrl(any(), any()) }
    }

    @Test
    fun `artist detail and song artists resolve folder images`() = runTest(testDispatcher) {
        val entity = ArtistEntity(101L, "Artist", 1, imageUrl = "https://example.com/remote.jpg")
        every { mockMusicDao.getArtistById(101L) } returns flowOf(entity)
        every { mockMusicDao.getArtistsForSong(5L) } returns flowOf(listOf(entity))
        coEvery { mockArtistImageRepository.getFolderArtistImageUrl(101L, "Artist") } returns "/Music/Artist/band.png"

        assertEquals("/Music/Artist/band.png", musicRepository.getArtistById(101L).first()?.effectiveImageUrl)
        assertEquals("/Music/Artist/band.png", musicRepository.getArtistsForSong(5L).first().single().effectiveImageUrl)
    }

    @Test
    fun `an artist shows at once when looking for a folder image takes long`() = runTest(testDispatcher) {
        val folderImage = CompletableDeferred<String?>()
        every { mockMusicDao.getArtistById(101L) } returns flowOf(ArtistEntity(101L, "Artist", 1))
        coEvery { mockArtistImageRepository.getFolderArtistImageUrl(101L, "Artist") } coAnswers { folderImage.await() }

        musicRepository.getArtistById(101L).test {
            assertEquals(null, awaitItem()?.effectiveImageUrl)
            folderImage.complete("/Music/Artist/band.png")
            assertEquals("/Music/Artist/band.png", awaitItem()?.effectiveImageUrl)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `library version also counts song changes made while nobody collects it`() = runTest(testDispatcher) {
        val songChanges = MutableSharedFlow<Set<String>>(replay = 1).apply { tryEmit(setOf("songs")) }
        val tracker = mockk<InvalidationTracker>()
        every { mockDatabase.invalidationTracker } returns tracker
        every { tracker.createFlow("songs", "excluded_folders", emitInitialState = true) } returns songChanges

        val before = musicRepository.libraryVersion.first()
        songChanges.emit(setOf("songs"))

        assertTrue(musicRepository.libraryVersion.first { it != before } > before)
    }

    private val streamedId = YouTubeIds.songId("dQw4w9WgXcQ")
    private val streamed = Song.emptySong().copy(id = "$streamedId", contentUriString = "youtube://dQw4w9WgXcQ")

    @Test
    fun `a played song of YouTube Music is found by its id without being in the library`() = runTest(testDispatcher) {
        every { mockMusicDao.getSongsByIds(any()) } returns flowOf(emptyList())
        every { mockMusicDao.getSongById(streamedId) } returns flowOf(null)
        every { mockYouTubeLibrary.observeRememberedSongs(listOf(streamedId)) } returns flowOf(listOf(streamed))
        coEvery { mockYouTubeLibrary.rememberedSongs(listOf(streamedId)) } returns listOf(streamed)

        assertEquals(listOf(streamed), musicRepository.getSongsByIds(listOf("5", streamed.id)).first())
        assertEquals(listOf(streamed), musicRepository.getSongsByIdsOnce(listOf("5", streamed.id)))
        assertEquals(streamed, musicRepository.getSong(streamed.id).first())
    }

    @Test
    fun `a song of YouTube Music nothing is known about is not liked`() = runTest(testDispatcher) {
        coEvery { mockYouTubeLibrary.saveByIds(any()) } returns setOf(streamed.id)
        coEvery { mockFavoritesDao.isFavorite(streamedId) } returns null

        assertFalse(musicRepository.setFavoriteStatus(streamed.id, isFavorite = true))
        assertFalse(musicRepository.toggleFavoriteStatus(streamed.id))
        musicRepository.setFavoriteStatuses(listOf("5", streamed.id), isFavorite = true)

        coVerify(exactly = 0) { mockFavoritesDao.setFavorite(any()) }
        coVerify { mockFavoritesDao.applyFavoriteChanges(match { adds -> adds.map { it.songId } == listOf(5L) }, emptyList()) }
    }

    @Test
    fun `liking songs of YouTube Music saves them first, and unliking asks nobody`() = runTest(testDispatcher) {
        musicRepository.setFavoriteStatus(streamed.id, isFavorite = true)
        musicRepository.setFavoriteStatuses(listOf("5", streamed.id), isFavorite = true)
        musicRepository.setFavoriteStatus(streamed.id, isFavorite = false)

        coVerifyOrder {
            mockYouTubeLibrary.saveByIds(listOf(streamed.id))
            mockFavoritesDao.setFavorite(match<FavoritesEntity> { it.songId == streamedId })
            mockYouTubeLibrary.saveByIds(listOf(streamed.id))
            mockFavoritesDao.applyFavoriteChanges(match { adds -> adds.map { it.songId } == listOf(5L, streamedId) }, emptyList())
            mockFavoritesDao.removeFavorite(streamedId)
        }
        coVerify(exactly = 2) { mockYouTubeLibrary.saveByIds(any()) }
    }

    @Test
    fun `getSongsByIdsOnce reads only the requested songs, in batches SQLite can bind`() = runTest(testDispatcher) {
        val batchSizes = mutableListOf<Int>()
        every { mockMusicDao.getSongsByIds(any()) } answers {
            val ids = firstArg<List<Long>>()
            batchSizes += ids.size
            flowOf(ids.map { id -> createSongEntity(id, "Song $id", "Artist", null, "/music/$id.mp3", "/music") })
        }
        val cloudId = -12_000_000_000_001L
        val requested = (1L..1_200L).map { it.toString() } + cloudId.toString() + "not-a-library-id"

        val result = musicRepository.getSongsByIdsOnce(requested)

        assertEquals(((1L..1_200L) + cloudId).map { it.toString() }, result.map { it.id })
        assertTrue(batchSizes.size > 1 && batchSizes.all { it <= 999 })
    }

    @Test
    fun `getSongsForAlbum keeps every disc together in DAO order`() = runTest(testDispatcher) {
        fun albumTrack(id: Long, disc: Int, track: Int) =
            createSongEntity(id, "Disc $disc Track $track", "A1", "G", "/cloud/$id", "/cloud")
                .copy(discNumber = disc, trackNumber = track)
        every { mockMusicDao.getSongsByAlbumId(201L) } returns flowOf(
            listOf(
                albumTrack(1L, disc = 1, track = 1),
                albumTrack(2L, disc = 1, track = 2),
                albumTrack(3L, disc = 2, track = 1),
                albumTrack(4L, disc = 2, track = 2)
            )
        )

        val result = musicRepository.getSongsForAlbum(201L).first()

        assertEquals(
            listOf("Disc 1 Track 1", "Disc 1 Track 2", "Disc 2 Track 1", "Disc 2 Track 2"),
            result.map { it.title }
        )
    }

    @Test
    fun `getGenres deduplicates normalized genre ids`() = runTest(testDispatcher) {
        stubGenreCounts("Rock" to 2, " Rock " to 1, "rock" to 1)

        val result = musicRepository.getGenres().first()

        assertEquals(1, result.size)
        assertEquals("rock", result.first().id)
        assertEquals("Rock", result.first().name)
        assertEquals(4, result.first().songCount)
    }

    @Test
    fun `getGenres splits multi-genre values into single genres with summed counts`() = runTest(testDispatcher) {
        stubGenreCounts(
            "Alternative; Indie Rock" to 2,
            "Alternative" to 3,
            "House|Electronic" to 1,
            "Rap/Hip-Hop" to 1
        )

        val result = musicRepository.getGenres().first()

        assertEquals(
            listOf("Alternative" to 5, "Electronic" to 1, "House" to 1, "Indie Rock" to 2, "Rap/Hip-Hop" to 1),
            result.map { it.name to it.songCount }
        )
        assertEquals("indie_rock", result.single { it.name == "Indie Rock" }.id)
    }

    @Test
    fun `getGenres names a genre after its most used spelling`() = runTest(testDispatcher) {
        stubGenreCounts("hip hop" to 1, "Hip Hop" to 3)

        val result = musicRepository.getGenres().first()

        assertEquals("Hip Hop", result.single().name)
        assertEquals("hip_hop", result.single().id)
    }

    @Test
    fun `getGenres folds untagged and unknown values into one Unknown genre`() = runTest(testDispatcher) {
        stubGenreCounts(null to 2, "" to 1, "Unknown" to 1, " unknown " to 1, "Rock" to 1)

        val result = musicRepository.getGenres().first()

        assertEquals(listOf("rock", "unknown"), result.map { it.id })
        assertEquals("Unknown", result.last().name)
        assertEquals(5, result.last().songCount)
    }

    @Test
    fun `getGenres appends unknown only when needed`() = runTest(testDispatcher) {
        stubGenreCounts("Rock" to 1)

        val result = musicRepository.getGenres().first()

        assertEquals(1, result.size)
        assertTrue(result.none { it.id == "unknown" })
    }

    @Test
    fun `getMusicByGenre returns songs that list the genre as a whole genre`() = runTest(testDispatcher) {
        every { mockUserPreferencesRepository.mockGenresEnabledFlow } returns flowOf(false)
        val patternSlot = slot<String>()
        every { mockMusicDao.getSongsWithGenreLike(capture(patternSlot)) } returns flowOf(
            listOf(
                createSongEntity(1L, "Both", "Artist", "Alternative; Indie Rock", "/m/1.mp3", "/m"),
                createSongEntity(2L, "Only", "Artist", "alternative", "/m/2.mp3", "/m"),
                createSongEntity(3L, "Other", "Artist", "Alternative Rock", "/m/3.mp3", "/m")
            )
        )

        val result = musicRepository.getMusicByGenre("Alternative").first()

        assertEquals(listOf("1", "2"), result.map { it.id })
        assertEquals("%Alternative%", patternSlot.captured)
    }

    @Test
    fun `getMusicByGenre keeps NUL separated lists only when they name the genre`() = runTest(testDispatcher) {
        every { mockUserPreferencesRepository.mockGenresEnabledFlow } returns flowOf(false)
        // The DAO returns every value holding a NUL, since SQLite LIKE cannot read past one.
        every { mockMusicDao.getSongsWithGenreLike(any()) } returns flowOf(
            listOf(
                createSongEntity(1L, "Listed second", "Artist", "Rock\u0000Pop", "/m/1.mp3", "/m"),
                createSongEntity(2L, "Other list", "Artist", "Rock\u0000Jazz", "/m/2.mp3", "/m"),
                createSongEntity(3L, "Plain", "Artist", "Pop", "/m/3.mp3", "/m")
            )
        )

        val result = musicRepository.getMusicByGenre("Pop").first()

        assertEquals(listOf("1", "3"), result.map { it.id })
    }

    @Test
    fun `getMusicByGenre for Unknown keeps only songs without any genre`() = runTest(testDispatcher) {
        every { mockUserPreferencesRepository.mockGenresEnabledFlow } returns flowOf(false)
        val noGenreCharactersSlot = slot<String>()
        every {
            mockMusicDao.getUnknownGenreSongCandidates(capture(noGenreCharactersSlot))
        } returns flowOf(
            listOf(
                createSongEntity(1L, "Untagged", "Artist", null, "/m/1.mp3", "/m"),
                createSongEntity(2L, "Placeholder", "Artist", "<unknown>", "/m/2.mp3", "/m"),
                createSongEntity(3L, "Tagged", "Artist", "Unknown Pleasures; Post-Punk", "/m/3.mp3", "/m"),
                createSongEntity(4L, "Tab and separators", "Artist", ";\t|", "/m/4.mp3", "/m"),
                createSongEntity(5L, "Ideographic space", "Artist", "\u3000", "/m/5.mp3", "/m"),
                createSongEntity(6L, "NUL placeholder", "Artist", "\u0000Unknown", "/m/6.mp3", "/m"),
                createSongEntity(7L, "NUL list", "Artist", "Rock\u0000Pop", "/m/7.mp3", "/m")
            )
        )

        val result = musicRepository.getMusicByGenre("unknown").first()

        assertEquals(listOf("1", "2", "4", "5", "6"), result.map { it.id })
        assertEquals(GenreParser.noGenreCharacters, noGenreCharactersSlot.captured)
    }

    private fun stubGenreCounts(vararg rows: Pair<String?, Int>) {
        every {
            mockMusicDao.getGenreSongCounts()
        } returns flowOf(rows.map { (genre, count) -> GenreSongCountRow(genre, count) })
    }

    @Nested
    @DisplayName("Search filters")
    inner class SearchFilters {
        private val auroraSongs = listOf(
            createSongEntity(1L, "Afterglow", "Aurora Fields", "Indie Rock", "/music/a/afterglow.mp3", "/music/a"),
            createSongEntity(2L, "Aurora Borealis", "Neon Duo", "Electronic", "/music/n/aurora.mp3", "/music/n")
        )

        private val playlistRows = MutableStateFlow(
            listOf(PlaylistEntity(id = "p1", name = "Aurora mornings"), PlaylistEntity(id = "p2", name = "Gym"))
        )

        @BeforeEach
        fun stubSearchSources() {
            every { mockUserPreferencesRepository.minTracksPerAlbumFlow } returns flowOf(1)
            every { mockUserPreferencesRepository.minTracksPerArtistFlow } returns flowOf(2)
            every { mockUserPreferencesRepository.groupByAlbumArtistFlow } returns flowOf(true)
            every { mockMusicDao.searchSongs("aurora", 0, false, any()) } returns flowOf(auroraSongs)
            every { mockMusicDao.searchAlbums("aurora", 1, 0) } returns
                flowOf(listOf(AlbumEntity(201L, "Low Tide", "Aurora Fields", 101L, null, 3, 0L, 2021)))
            every { mockMusicDao.searchArtists("aurora", 2, true, 0) } returns
                flowOf(listOf(ArtistEntity(101L, "Aurora Fields", 8, null)))
            every { mockPlaylistPreferencesRepository.playlistRowsFlow } returns playlistRows
            coEvery { mockPlaylistPreferencesRepository.getPlaylistsOnce(listOf("p1")) } returns
                listOf(Playlist(id = "p1", name = "Aurora mornings", songIds = listOf("1")))
        }

        @Test
        fun `songs filter keeps the songs All lists for an artist match`() = runTest(testDispatcher) {
            val all = musicRepository.searchAll("aurora", SearchFilterType.ALL).first()

            val songs = musicRepository.searchAll("aurora", SearchFilterType.SONGS).first()

            assertEquals(all.filterIsInstance<SearchResultItem.SongItem>(), songs)
            assertEquals(listOf("1", "2"), songs.map { (it as SearchResultItem.SongItem).song.id })
        }

        @Test
        fun `lyrics filter finds a phrase in a later batch without running metadata search`() = runTest {
            val tracker = mockk<InvalidationTracker>()
            every { mockDatabase.invalidationTracker } returns tracker
            every { tracker.createFlow("songs", "lyrics", "excluded_folders", emitInitialState = true) } returns
                flowOf(setOf("songs", "lyrics"))
            val earlyBatch = (1L..32L).map { SongLyricSearchRow(it, "Another verse") }
            coEvery { mockMusicDao.getSongLyricSearchBatch(Long.MIN_VALUE, 32) } returns earlyBatch
            coEvery { mockMusicDao.getSongLyricSearchBatch(32L, 32) } returns listOf(
                SongLyricSearchRow(33L, "[00:11.10]We'll meet—again")
            )
            coEvery { mockMusicDao.getSongsByIdsListSimple(listOf(33L)) } returns listOf(
                auroraSongs.first().copy(id = 33L)
            )

            val results = musicRepository.searchAll("well meet again", SearchFilterType.LYRICS).first()

            assertEquals(listOf("33"), results.filterIsInstance<SearchResultItem.SongItem>().map { it.song.id })
            verify(exactly = 0) { mockMusicDao.searchSongs(any(), any(), any(), any()) }
        }

        @Test
        fun `searches ignore accents, case and Turkish dotless i`() = runTest(testDispatcher) {
            playlistRows.value = listOf(PlaylistEntity(id = "p1", name = "Işık Şarkıları"))

            val songs = musicRepository.searchAll(" ÁURORA ", SearchFilterType.SONGS).first()
            val playlists = musicRepository.searchAll("isik sarki", SearchFilterType.PLAYLISTS).first()

            assertEquals(2, songs.size)
            assertEquals(1, playlists.size)
        }

        @Test
        fun `playlist results follow playlists created while the query stays`() = runTest(testDispatcher) {
            coEvery { mockPlaylistPreferencesRepository.getPlaylistsOnce(any<List<String>>()) } answers {
                firstArg<List<String>>().map { Playlist(id = it, name = it, songIds = emptyList()) }
            }

            musicRepository.searchAll("aurora", SearchFilterType.PLAYLISTS).test {
                assertEquals(listOf("p1"), awaitItem().map { (it as SearchResultItem.PlaylistItem).playlist.id })
                playlistRows.value += PlaylistEntity(id = "p3", name = "Aurora merged")
                assertEquals(listOf("p1", "p3"), awaitItem().map { (it as SearchResultItem.PlaylistItem).playlist.id })
                cancelAndIgnoreRemainingEvents()
            }
        }

        @Test
        fun `the section with the best match leads All and stays there while the library changes`() = runTest(testDispatcher) {
            val artist = ArtistEntity(101L, "Aurora", 8, null)
            val artists = MutableStateFlow(listOf(artist))
            every { mockMusicDao.searchArtists("aurora", 2, true, 0) } returns artists

            musicRepository.searchAll("aurora", SearchFilterType.ALL).test {
                assertInstanceOf(SearchResultItem.ArtistItem::class.java, awaitItem().first())

                artists.value = listOf(artist.copy(name = "Neon Aurora"))
                var results = awaitItem()
                while ((results.first() as? SearchResultItem.ArtistItem)?.artist?.name == "Aurora") results = awaitItem()
                assertEquals("Neon Aurora", (results.first() as SearchResultItem.ArtistItem).artist.name)
                cancelAndIgnoreRemainingEvents()
            }
        }

        @Test
        fun `each type filter returns exactly its section of the All results`() = runTest(testDispatcher) {
            val all = musicRepository.searchAll("aurora", SearchFilterType.ALL).first()

            val albums = musicRepository.searchAll("aurora", SearchFilterType.ALBUMS).first()
            val artists = musicRepository.searchAll("aurora", SearchFilterType.ARTISTS).first()
            val playlists = musicRepository.searchAll("aurora", SearchFilterType.PLAYLISTS).first()

            assertEquals(listOf(201L), albums.map { (it as SearchResultItem.AlbumItem).album.id })
            assertEquals(all.filterIsInstance<SearchResultItem.AlbumItem>(), albums)
            assertEquals(listOf(101L), artists.map { (it as SearchResultItem.ArtistItem).artist.id })
            assertEquals(all.filterIsInstance<SearchResultItem.ArtistItem>(), artists)
            assertEquals(listOf("p1"), playlists.map { (it as SearchResultItem.PlaylistItem).playlist.id })
            assertEquals(all.filterIsInstance<SearchResultItem.PlaylistItem>(), playlists)
        }
    }

    @Test
    fun `getSongsForArtist ignores group by album artist setting`() = runTest {
        // Issues #292/#299: with the setting on, the artist page used to filter by album
        // artist only. The DAO union query backs the page in both modes now.
        every { mockUserPreferencesRepository.groupByAlbumArtistFlow } returns flowOf(true)
        every { mockMusicDao.getSongsForArtist(101L) } returns flowOf(
            listOf(
                createSongEntity(1L, "Guest Track", "Artist 1", "Pop", "/music/1.mp3", "/music"),
                createSongEntity(2L, "Own Track", "Artist 1", "Pop", "/music/2.mp3", "/music")
            )
        )

        val songs = musicRepository.getSongsForArtist(101L).first()

        assertEquals(listOf("1", "2"), songs.map { it.id })
        verify(exactly = 1) { mockMusicDao.getSongsForArtist(101L) }
    }

    @Test
    fun `random songs keep the library order across the batches they are loaded in`() = runTest {
        val libraryIds = (1L..3_000L).shuffled(kotlin.random.Random(5))
        val deletedMeanwhile = libraryIds[1_200]
        coEvery { mockMusicDao.getSongIdsSorted("song_default_order", any(), any()) } returns libraryIds
        coEvery { mockMusicDao.getSongsByIdsListSimple(any()) } answers {
            // SQLite returns the rows of an IN query in id order, whatever order was asked for.
            firstArg<List<Long>>().sorted().filter { it != deletedMeanwhile }.map { id ->
                createSongEntity(id, "Song $id", "Artist 1", "Pop", "/music/$id.mp3", "/music")
            }
        }

        val everySong = musicRepository.getRandomSongs(3_000).map { it.id }
        assertEquals((libraryIds - deletedMeanwhile).map(Long::toString), everySong)

        val sample = musicRepository.getRandomSongs(2_000).map { it.id }
        assertTrue(sample.size in 1_999..2_000)
        assertEquals(everySong.filter(sample.toSet()::contains), sample)
    }

    private fun createSongEntity(
        id: Long,
        title: String,
        artistName: String,
        genre: String?,
        filePath: String,
        parentDirectoryPath: String
    ): SongEntity {
        return SongEntity(
            id = id,
            title = title,
            artistName = artistName,
            artistId = 101L,
            albumName = "Album1",
            albumId = 201L,
            contentUriString = "uri_$id",
            albumArtUriString = "art_$id",
            duration = 180,
            genre = genre,
            filePath = filePath,
            parentDirectoryPath = parentDirectoryPath,
            year = 2023,
            trackNumber = 1
        )
    }
}
