package com.lostf1sh.pixelplayeross.data.navidrome

import android.content.Context
import android.content.SharedPreferences
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.AlbumEntity
import com.lostf1sh.pixelplayeross.data.database.ArtistEntity
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeSongEntity
import com.lostf1sh.pixelplayeross.data.database.SongArtistCrossRef
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.SourceType
import com.lostf1sh.pixelplayeross.data.image.RemoteArtworkCache
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncStateStore
import com.lostf1sh.pixelplayeross.data.navidrome.sync.navidromeServerKey
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistCredit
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
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class NavidromeRepositoryUnifiedSyncTest {

    @TempDir
    lateinit var stateDir: File

    private val navidromeDao: NavidromeDao = mockk()
    private val musicDao: MusicDao = mockk()
    private val userPreferencesRepository: UserPreferencesRepository = mockk(relaxed = true)
    private val syncedSongs = slot<List<SongEntity>>()
    private val syncedAlbums = slot<List<AlbumEntity>>()
    private val deletedIds = slot<List<Long>>()
    private val syncedArtists = slot<List<ArtistEntity>>()
    private val crossRefs = slot<List<SongArtistCrossRef>>()
    private val artistDelimiters = MutableStateFlow(UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS)
    private val store by lazy { NavidromeSyncStateStore(stateDir) }
    private val serverKey = navidromeServerKey("https://music.example", "alice")

    @AfterEach
    fun resetCoverPartition() {
        RemoteArtworkCache.navidromeCachePartition = null
    }

    private fun repository(signedIn: Boolean = false): NavidromeRepository {
        every { userPreferencesRepository.groupByAlbumArtistFlow } returns flowOf(true)
        every { userPreferencesRepository.artistDelimitersFlow } returns artistDelimiters
        every { userPreferencesRepository.artistWordDelimitersFlow } returns
            flowOf(UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS)
        every { userPreferencesRepository.extractArtistsFromTitleFlow } returns flowOf(false)
        coEvery { musicDao.getAllNavidromeSongIds() } returns emptyList()
        coEvery { musicDao.getNavidromeSongCount() } returns 0
        coEvery {
            musicDao.incrementalSyncMusicData(
                capture(syncedSongs), capture(syncedAlbums), capture(syncedArtists), capture(crossRefs),
                capture(deletedIds)
            )
        } just Runs
        val context = mockk<Context>(relaxed = true)
        if (signedIn) {
            val prefs = mockk<SharedPreferences>(relaxed = true) {
                every { getString("server_url", any()) } returns "https://music.example"
                every { getString("username", any()) } returns "alice"
                every { getString("password", any()) } returns "sesame"
            }
            every { context.getSharedPreferences(any(), any()) } returns prefs
        }
        return NavidromeRepository(
            api = mockk(relaxed = true),
            dao = navidromeDao,
            musicDao = musicDao,
            favoritesDao = mockk(relaxed = true),
            playlistPreferencesRepository = mockk(relaxed = true),
            userPreferencesRepository = userPreferencesRepository,
            playlistWriteBack = mockk(relaxed = true),
            context = context,
            syncStateStore = store
        )
    }

    @Test
    fun `an unchanged cache skips the unified rebuild`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))
        val repository = repository(signedIn = true)

        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        coVerify(exactly = 1) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }

        store.update(serverKey) { it.copy(songCacheRevision = it.songCacheRevision + 1) }
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        coVerify(exactly = 2) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `changing the artist delimiters rebuilds the unified library`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))
        val repository = repository(signedIn = true)
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        artistDelimiters.value = listOf(";")
        repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()

        coVerify(exactly = 2) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `OpenSubsonic artist lists split songs whose credit joins them with another separator`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns listOf(
            cachedSong("joined", "Joined", track = 1, disc = 1)
                .copy(artist = "Alice • Bob", albumArtist = "Alice • Bob"),
            cachedSong("acdc", "Thunderstruck", track = 2, disc = 1).copy(artist = "AC/DC", albumArtist = "AC/DC")
        )
        val repository = repository(signedIn = true)
        store.writeArtistCredits(
            serverKey,
            mapOf("joined" to CloudArtistCredit(artists = listOf("Alice", "Bob"), albumArtist = "Alice"))
        )

        repository.syncUnifiedLibrarySongsFromNavidrome()

        assertThat(artistNamesOf("joined")).containsExactly("Alice", "Bob").inOrder()
        assertThat(artistNamesOf("acdc")).containsExactly("AC/DC")
        val joined = syncedSongs.captured.single { it.contentUriString == NavidromeSongUri.build("joined") }
        assertThat(syncedArtists.captured.single { it.id == joined.albumArtistId }.name).isEqualTo("Alice")
        // The song keeps the server's credit for display.
        assertThat(joined.artistName).isEqualTo("Alice • Bob")
    }

    private fun artistNamesOf(navidromeId: String): List<String> {
        val song = syncedSongs.captured.single { it.contentUriString == NavidromeSongUri.build(navidromeId) }
        val names = syncedArtists.captured.associate { it.id to it.name }
        return crossRefs.captured.filter { it.songId == song.id }.map { names.getValue(it.artistId) }
    }

    @Test
    fun `songs missing from an incomplete catalog are not deleted`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1))
        val repository = repository(signedIn = true)
        coEvery { musicDao.getAllNavidromeSongIds() } returns listOf(-1L)

        store.update(serverKey) { it.copy(catalogComplete = false) }
        repository.syncUnifiedLibrarySongsFromNavidrome()
        assertThat(deletedIds.captured).isEmpty()

        store.update(serverKey) { it.copy(catalogComplete = true) }
        repository.syncUnifiedLibrarySongsFromNavidrome()
        assertThat(deletedIds.captured).containsExactly(-1L)
    }

    @Test
    fun `albums use the album's own cover rather than a track's`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns
            listOf(cachedSong("a", "A", track = 1, disc = 1).copy(coverArtId = "mf-a"))
        val repository = repository(signedIn = true)
        store.writeAlbumCoverArt(serverKey, mapOf("album-1" to "al-album-1_0"))

        repository.syncUnifiedLibrarySongsFromNavidrome()

        assertThat(syncedAlbums.captured.single().albumArtUriString).isEqualTo("navidrome_cover://al-album-1_0")
        assertThat(syncedSongs.captured.single().albumArtUriString).isEqualTo("navidrome_cover://mf-a")
    }

    private fun cachedSong(navidromeId: String, title: String, track: Int, disc: Int) =
        NavidromeSongEntity(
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
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns listOf(
            cachedSong("d1t1", "Disc 1 Track 1", track = 1, disc = 1),
            cachedSong("d2t1", "Disc 2 Track 1", track = 1, disc = 2),
            cachedSong("d1t2", "Disc 1 Track 2", track = 2, disc = 1),
            cachedSong("d2t2", "Disc 2 Track 2", track = 2, disc = 2)
        )

        repository().syncUnifiedLibrarySongsFromNavidrome()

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
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns listOf(
            cachedSong("single", "Single", track = 1, disc = 0)
        )

        repository().syncUnifiedLibrarySongsFromNavidrome()

        assertThat(syncedSongs.captured.single().discNumber).isNull()
    }
}
