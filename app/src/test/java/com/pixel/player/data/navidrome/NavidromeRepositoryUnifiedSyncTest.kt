package com.pixel.player.data.navidrome

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.database.NavidromeSongEntity
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.SourceType
import com.pixel.player.data.favorites.mapBackedPrefs
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.navidrome.sync.NavidromeSyncStateStore
import com.pixel.player.data.navidrome.sync.navidromeServerKey
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.stream.CloudArtistCredit
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class NavidromeRepositoryUnifiedSyncTest {

    @TempDir
    lateinit var stateDir: File

    private val navidromeDao: NavidromeDao = mockk()
    private val musicDao: MusicDao = mockk()
    private val favoritesDao: FavoritesDao = mockk(relaxed = true)

    /** What the unified library holds before a rebuild. */
    private var storedSongs = emptyList<SongEntity>()
    private var storedAlbums = emptyList<AlbumEntity>()
    private var storedRefs = emptyList<SongArtistCrossRef>()
    private var favoriteIds = emptyList<Long>()
    private val userPreferencesRepository: UserPreferencesRepository = mockk(relaxed = true)
    private val syncedSongs = slot<List<SongEntity>>()
    private val syncedAlbums = slot<List<AlbumEntity>>()
    private val deletedIds = slot<List<Long>>()
    private val syncedArtists = slot<List<ArtistEntity>>()
    private val crossRefs = slot<List<SongArtistCrossRef>>()
    private val artistDelimiters = MutableStateFlow(UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS)
    private val store by lazy { NavidromeSyncStateStore(stateDir) }
    private val serverKey = navidromeServerKey("https://music.example", "alice")

    private val account = NavidromeAccountRecord(
        credentials = NavidromeCredentials("https://music.example", "alice", "sesame"),
        authMethod = NavidromeAuthMethod.TOKEN,
        capabilities = null
    )
    private val accountId = account.id

    private fun repository(record: NavidromeAccountRecord = account): NavidromeRepository {
        every { userPreferencesRepository.groupByAlbumArtistFlow } returns flowOf(true)
        every { userPreferencesRepository.artistDelimitersFlow } returns artistDelimiters
        every { userPreferencesRepository.artistWordDelimitersFlow } returns
            flowOf(UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS)
        every { userPreferencesRepository.extractArtistsFromTitleFlow } returns flowOf(false)
        coEvery { musicDao.getNavidromeSongsWithUriPrefix(any()) } answers { storedSongs }
        coEvery { musicDao.getCrossRefsForSongs(any()) } answers { storedRefs.filter { it.songId in firstArg<List<Long>>() } }
        coEvery { musicDao.getAlbumsByIds(any()) } answers { storedAlbums.filter { it.id in firstArg<List<Long>>() } }
        coEvery { musicDao.getArtistsByIds(any()) } returns emptyList()
        coEvery { musicDao.getNavidromeSongCountWithUriPrefix(any()) } returns 0
        coEvery { musicDao.releaseHiddenArtists(any()) } just Runs
        coEvery { favoritesDao.getFavoriteSongIdsOnce() } answers { favoriteIds }
        coEvery {
            musicDao.incrementalSyncMusicData(
                capture(syncedSongs), capture(syncedAlbums), capture(syncedArtists), capture(crossRefs),
                capture(deletedIds)
            )
        } just Runs
        val context = mockk<Context>(relaxed = true)
        return NavidromeRepository(
            account = record,
            accountStore = NavidromeAccountStore(mapBackedPrefs(mutableMapOf())),
            api = mockk(relaxed = true),
            dao = navidromeDao,
            musicDao = musicDao,
            favoritesDao = favoritesDao,
            playlistPreferencesRepository = mockk(relaxed = true),
            userPreferencesRepository = userPreferencesRepository,
            playlistWriteBack = mockk(relaxed = true),
            context = context,
            syncStateStore = store
        )
    }

    @Test
    fun `an unchanged cache skips the unified rebuild`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))
        val repository = repository()

        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        coVerify(exactly = 1) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }

        store.update(serverKey) { it.copy(songCacheRevision = it.songCacheRevision + 1) }
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        coVerify(exactly = 2) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `changing the artist delimiters rebuilds the unified library`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))
        val repository = repository()
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        artistDelimiters.value = listOf(";")
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        coVerify(exactly = 2) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `OpenSubsonic artist lists split songs whose credit joins them with another separator`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns listOf(
            cachedSong("joined", "Joined", track = 1, disc = 1)
                .copy(artist = "Alice • Bob", albumArtist = "Alice • Bob"),
            cachedSong("acdc", "Thunderstruck", track = 2, disc = 1).copy(artist = "AC/DC", albumArtist = "AC/DC")
        )
        val repository = repository()
        store.writeArtistCredits(
            serverKey,
            mapOf("joined" to CloudArtistCredit(artists = listOf("Alice", "Bob"), albumArtist = "Alice"))
        )

        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        assertThat(artistNamesOf("joined")).containsExactly("Alice", "Bob").inOrder()
        assertThat(artistNamesOf("acdc")).containsExactly("AC/DC")
        val joined = syncedSongs.captured.single { it.contentUriString == NavidromeSongUri.build(accountId, "joined") }
        assertThat(syncedArtists.captured.single { it.id == joined.albumArtistId }.name).isEqualTo("Alice")
        // The song keeps the server's credit for display.
        assertThat(joined.artistName).isEqualTo("Alice • Bob")
    }

    private fun artistNamesOf(navidromeId: String): List<String> {
        val song = syncedSongs.captured.single { it.contentUriString == NavidromeSongUri.build(accountId, navidromeId) }
        val names = syncedArtists.captured.associate { it.id to it.name }
        return crossRefs.captured.filter { it.songId == song.id }.map { names.getValue(it.artistId) }
    }

    @Test
    fun `songs missing from an incomplete catalog are not deleted`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))
        val repository = repository()
        storedSongs = listOf(storedSong(-1L))

        store.update(serverKey) { it.copy(catalogComplete = false) }
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        assertThat(deletedIds.captured).isEmpty()

        // As a catalog pass that saw no scan leaves it.
        store.update(serverKey) { it.copy(catalogComplete = true, songCacheRevision = it.songCacheRevision + 1) }
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        assertThat(deletedIds.captured).containsExactly(-1L)
    }

    private fun storedSong(id: Long) = SongEntity(
        id = id,
        title = "Gone",
        artistName = "Artist",
        artistId = 1L,
        albumName = "Album",
        albumId = 1L,
        contentUriString = NavidromeSongUri.build(accountId, "gone"),
        albumArtUriString = null,
        duration = 1L,
        genre = null,
        filePath = "",
        parentDirectoryPath = "",
        sourceType = SourceType.NAVIDROME
    )

    @Test
    fun `a rebuild writes only changed songs and leaves what the app stored on them to the database`() = runTest {
        val cached = listOf("a", "b").map { cachedSong(it, "Title $it", track = 1, disc = 1).copy(year = 0) }
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns cached
        val repository = repository()
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        // The user liked and matched song "a" since; the server knows nothing of either.
        val songA = NavidromeUnifiedIds.songId(accountId, "a")
        favoriteIds = listOf(songA)
        storedSongs = syncedSongs.captured.map { song ->
            if (song.id == songA) {
                song.copy(isFavorite = true, year = 1999, mbRecordingId = "rec", mbReleaseId = "rel", mbArtistId = "art")
            } else {
                song
            }
        }
        storedAlbums = syncedAlbums.captured
        storedRefs = crossRefs.captured
        store.update(serverKey) { it.copy(songCacheRevision = it.songCacheRevision + 1) }
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        coVerify(exactly = 1) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }

        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cached[0].copy(title = "New title"), cached[1])
        store.update(serverKey) { it.copy(songCacheRevision = it.songCacheRevision + 1) }
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        // The match read before the write can be outdated by then, so it isn't written back.
        assertThat(syncedSongs.captured.single()).isEqualTo(
            storedSongs.single { it.id == songA }.copy(
                title = "New title", isFavorite = false, year = 0,
                mbRecordingId = null, mbReleaseId = null, mbArtistId = null
            )
        )
        assertThat(deletedIds.captured).isEmpty()
    }

    @Test
    fun `albums use the album's own cover rather than a track's`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1).copy(coverArtId = "mf-a"))
        val repository = repository()
        store.writeAlbumCoverArt(serverKey, mapOf("album-1" to "al-album-1_0"))

        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        assertThat(syncedAlbums.captured.single().albumArtUriString).isEqualTo("navidrome_cover://$accountId/al-album-1_0")
        assertThat(syncedSongs.captured.single().albumArtUriString).isEqualTo("navidrome_cover://$accountId/mf-a")
    }

    private fun cachedSong(navidromeId: String, title: String, track: Int, disc: Int) =
        NavidromeSongEntity(
            accountId = accountId,
            id = "${NavidromeRepository.LIBRARY_PLAYLIST_ID}_$navidromeId",
            navidromeId = navidromeId,
            playlistId = NavidromeRepository.LIBRARY_PLAYLIST_ID,
            title = title,
            artist = "Artist",
            artistId = "artist-1",
            albumArtist = "Artist",
            album = "Double Album",
            albumId = "album-1",
            coverArtId = "cover-1",
            duration = 180_000L,
            trackNumber = track,
            discNumber = disc,
            year = 2016,
            genre = "House",
            bitRate = 320,
            mimeType = "audio/mpeg",
            suffix = "mp3",
            path = "Artist/Double Album/$navidromeId.mp3",
            dateAdded = 1_700_000_000_000L
        )

    @Test
    fun `unified library sync keeps disc numbers of multi disc albums`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns listOf(
            cachedSong("d1t1", "Disc 1 Track 1", track = 1, disc = 1),
            cachedSong("d2t1", "Disc 2 Track 1", track = 1, disc = 2),
            cachedSong("d1t2", "Disc 1 Track 2", track = 2, disc = 1),
            cachedSong("d2t2", "Disc 2 Track 2", track = 2, disc = 2)
        )

        repository().syncUnifiedLibrarySongsFromNavidromeIfChanged()

        val discAndTrackByTitle = syncedSongs.captured.associate {
            it.title to (it.discNumber to it.trackNumber)
        }
        assertThat(discAndTrackByTitle).containsExactly(
            "Disc 1 Track 1", 1 to 1,
            "Disc 2 Track 1", 2 to 1,
            "Disc 1 Track 2", 1 to 2,
            "Disc 2 Track 2", 2 to 2
        )
        assertThat(syncedSongs.captured.map { it.sourceType }.distinct())
            .containsExactly(SourceType.NAVIDROME)
    }

    @Test
    fun `unified library sync stores no disc when the server reports none`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns listOf(
            cachedSong("single", "Single", track = 1, disc = 0)
        )

        repository().syncUnifiedLibrarySongsFromNavidromeIfChanged()

        assertThat(syncedSongs.captured.single().discNumber).isNull()
    }

    @Test
    fun `a new account derives 64-bit ids from the account and the server id`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))

        repository().syncUnifiedLibrarySongsFromNavidromeIfChanged()

        val song = syncedSongs.captured.single()
        assertThat(song.id).isEqualTo(NavidromeUnifiedIds.songId(accountId, "a"))
        assertThat(song.albumId).isEqualTo(NavidromeUnifiedIds.albumId(accountId, "album-1", "Double Album"))
        assertThat(song.contentUriString).isEqualTo("navidrome://$accountId/a")
    }

    @Test
    fun `every song derives a stable 64-bit id without legacy song id table`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("old", "Old", track = 1, disc = 1), cachedSong("new", "New", track = 2, disc = 1))
        val repository = repository(account)

        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        val idsByTitle = syncedSongs.captured.associate { it.title to it.id }
        assertThat(idsByTitle["Old"]).isEqualTo(NavidromeUnifiedIds.songId(accountId, "old"))
        assertThat(idsByTitle["New"]).isEqualTo(NavidromeUnifiedIds.songId(accountId, "new"))
        assertThat(syncedAlbums.captured.single().id).isEqualTo(NavidromeUnifiedIds.albumId(accountId, "album-1", "Double Album"))
    }

    @Test
    fun `a switched off account adds nothing to the library`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))

        repository(account.copy(enabled = false)).syncUnifiedLibrarySongsFromNavidromeIfChanged()

        coVerify(exactly = 0) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `deletions only consider songs of the account being rebuilt`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(any(), NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))
        val repository = repository()
        storedSongs = listOf(storedSong(-5L))
        store.update(serverKey) { it.copy(catalogComplete = true) }

        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        coVerify { musicDao.getNavidromeSongsWithUriPrefix(NavidromeSongUri.accountPrefix(accountId)) }
        assertThat(deletedIds.captured).containsExactly(-5L)
    }
}
