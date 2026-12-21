package com.lostf1sh.pixelplayeross.data.navidrome

import android.content.Context
import android.content.SharedPreferences
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.AlbumEntity
import com.lostf1sh.pixelplayeross.data.database.ArtistEntity
import com.lostf1sh.pixelplayeross.data.database.FavoritesDao
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.database.NavidromeSongEntity
import com.lostf1sh.pixelplayeross.data.database.SongArtistCrossRef
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.SourceType
import com.lostf1sh.pixelplayeross.data.favorites.mapBackedPrefs
import com.lostf1sh.pixelplayeross.data.image.RemoteArtworkCache
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistOp
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistRetryScheduler
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBackStore
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncStateStore
import com.lostf1sh.pixelplayeross.data.navidrome.sync.navidromeServerKey
import com.lostf1sh.pixelplayeross.data.navidrome.sync.navidromeServerKeyDigest
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer.Companion.ok
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistCredit
import com.lostf1sh.pixelplayeross.data.worker.NavidromeSyncWorker
import dagger.Lazy
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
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
    private val syncedArtists = slot<List<ArtistEntity>>()
    private val deletedIds = slot<List<Long>>()
    private val crossRefs = slot<List<SongArtistCrossRef>>()
    private val artistDelimiters = MutableStateFlow(UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS)
    private val store by lazy { NavidromeSyncStateStore(stateDir) }
    private val serverKey = navidromeServerKey("https://music.example", "alice")

    private val workManager: WorkManager = mockk(relaxed = true)

    @AfterEach
    fun resetCoverPartition() {
        RemoteArtworkCache.navidromeCachePartition = null
    }

    private fun repository(
        signedIn: Boolean = false,
        api: NavidromeApiService = mockk(relaxed = true),
        playlistWriteBack: NavidromePlaylistWriteBack = mockk(relaxed = true),
        prefs: SharedPreferences? = null,
        playlistPreferences: PlaylistPreferencesRepository = mockk(relaxed = true)
    ): NavidromeRepository {
        every { userPreferencesRepository.groupByAlbumArtistFlow } returns flowOf(true)
        every { userPreferencesRepository.artistDelimitersFlow } returns artistDelimiters
        every { userPreferencesRepository.artistWordDelimitersFlow } returns
            flowOf(UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS)
        every { userPreferencesRepository.extractArtistsFromTitleFlow } returns flowOf(false)
        every { userPreferencesRepository.navidromeSelectedMusicFolderIdsFlow } returns flowOf(emptySet())
        coEvery { musicDao.getAllNavidromeSongIds() } returns emptyList()
        coEvery { musicDao.getNavidromeSongCount() } returns 0
        coEvery {
            musicDao.incrementalSyncMusicData(
                capture(syncedSongs), capture(syncedAlbums), capture(syncedArtists), capture(crossRefs),
                capture(deletedIds)
            )
        } just Runs
        val context = mockk<Context>(relaxed = true) {
            every { getString(any()) } returns ""
            every { getString(any(), *anyVararg()) } returns ""
        }
        val resolvedPrefs = prefs ?: if (signedIn) {
            mapBackedPrefs(
                mutableMapOf(
                    "server_url" to "https://music.example",
                    "username" to "alice",
                    "password" to "sesame"
                )
            )
        } else {
            null
        }
        if (resolvedPrefs != null) {
            every { context.getSharedPreferences(any(), any()) } returns resolvedPrefs
        }
        return NavidromeRepository(
            api = api,
            dao = navidromeDao,
            musicDao = musicDao,
            favoritesDao = mockk<FavoritesDao>(relaxed = true),
            playlistPreferencesRepository = playlistPreferences,
            userPreferencesRepository = userPreferencesRepository,
            playlistWriteBack = playlistWriteBack,
            workManager = Lazy { workManager },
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

    @Test
    fun `full sync with pending playlist edit completes without deadlocking on syncMutex`() = runTest {
        val server = FakeSubsonicServer()
        val api = NavidromeApiService(server.client)
        server.on("ping", ok { put("openSubsonic", true).put("type", "navidrome").put("serverVersion", "0.58.0") })
        server.on("getOpenSubsonicExtensions", ok { put("openSubsonicExtensions", JSONArray()) })
        server.on("getScanStatus", ok { put("scanStatus", JSONObject().put("scanning", false).put("count", 1).put("lastScan", "2026-01-01T00:00:00Z")) })
        server.on("getIndexes", ok { put("indexes", JSONObject().put("lastModified", 1_000L)) })
        server.on("search3", ok {
            put("searchResult3", JSONObject().put("song", JSONArray().put(JSONObject().put("id", "s1").put("title", "One"))))
        }, ok { put("searchResult3", JSONObject()) })
        server.on("getAlbumList2", ok { put("albumList2", JSONObject()) })
        server.on("updatePlaylist", ok())
        server.on("getPlaylists", ok {
            put("playlists", JSONObject().put("playlist", JSONArray().put(
                JSONObject().put("id", "p1").put("name", "Renamed").put("songCount", 1).put("changed", "2026-03-01T00:00:00Z")
            )))
        })
        server.on("getPlaylist", ok {
            put("playlist", JSONObject().put("id", "p1").put("name", "Renamed").put("entry", JSONArray().put(JSONObject().put("id", "s1"))))
        })

        coEvery { navidromeDao.getLibrarySongCountOnce() } returns 0
        coEvery { navidromeDao.replaceLibrarySongs(any()) } just Runs
        coEvery { navidromeDao.getAllPlaylistsList() } returns emptyList()
        coEvery { navidromeDao.getPlaylistById("p1") } returns NavidromePlaylistEntity("p1", "Old", null, "alice", null, 1, 0L, false, 0L)
        coEvery { navidromeDao.insertPlaylist(any()) } just Runs
        coEvery { navidromeDao.applyPlaylistSync(any(), any(), any()) } just Runs
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns listOf(
            cachedSong("s1", "One", track = 1, disc = 1)
        )

        val appPlaylists = linkedMapOf(
            "navidrome_playlist:p1" to Playlist(id = "navidrome_playlist:p1", name = "Old", songIds = listOf("navidrome_s1"), source = "NAVIDROME")
        )
        val playlistPrefs = mockk<PlaylistPreferencesRepository>(relaxed = true) {
            every { userPlaylistsFlow } returns flowOf(appPlaylists.values.toList())
            coEvery { getPlaylistsOnce() } answers { appPlaylists.values.toList() }
        }
        val wbStore = object : NavidromePlaylistWriteBackStore {
            private val ops = mutableMapOf<String, List<NavidromePlaylistOp>>()
            private val ro = mutableMapOf<String, Set<String>>()
            override fun ops(account: String) = ops[account].orEmpty()
            override fun setOps(account: String, ops: List<NavidromePlaylistOp>) { this.ops[account] = ops }
            override fun readOnlyPlaylistIds(account: String) = ro[account].orEmpty()
            override fun setReadOnlyPlaylistIds(account: String, ids: Set<String>) { ro[account] = ids }
            override fun clear(account: String) { ops.remove(account); ro.remove(account) }
        }
        lateinit var repo: NavidromeRepository
        val writeBack = NavidromePlaylistWriteBack(
            api = api,
            navidromeDao = navidromeDao,
            musicDao = musicDao,
            playlistPreferencesRepository = playlistPrefs,
            repository = Lazy { repo },
            store = wbStore,
            retryScheduler = mockk<NavidromePlaylistRetryScheduler>(relaxed = true),
            appScope = TestScope()
        )
        repo = repository(signedIn = true, api = api, playlistWriteBack = writeBack, playlistPreferences = playlistPrefs)

        // Queue a pending rename op, then run full sync — previously deadlocked on syncMutex.
        writeBack.trackEdits(listOf("navidrome_playlist:p1")) {
            appPlaylists["navidrome_playlist:p1"] = appPlaylists.getValue("navidrome_playlist:p1").copy(name = "Renamed")
        }
        assertThat(writeBack.hasPendingChanges("p1")).isTrue()

        val result = withContext(Dispatchers.IO) {
            withTimeout(5_000L) { repo.syncAllPlaylistsAndSongs(force = true) }
        }

        assertThat(result.isSuccess).isTrue()
        assertThat(writeBack.hasPendingChanges("p1")).isFalse()
        assertThat(server.requestsTo("updatePlaylist")).hasSize(1)
    }

    @Test
    fun `login persists credentials before setting cover art partition and error state`() = runTest {
        val server = FakeSubsonicServer()
        server.on("ping", ok { put("openSubsonic", true).put("type", "navidrome").put("serverVersion", "0.58.0") })
        server.on("getOpenSubsonicExtensions", ok { put("openSubsonicExtensions", JSONArray()) })
        val api = NavidromeApiService(server.client)
        val prefs = mapBackedPrefs(mutableMapOf())
        val repo = repository(signedIn = false, api = api, prefs = prefs)
        val epochBefore = repo.credentialEpoch
        assertThat(RemoteArtworkCache.navidromeCachePartition).isNull()

        val result = repo.login(
            NavidromeLoginRequest("https://music.example", "alice", "sesame", NavidromeAuthMethod.TOKEN)
        )

        assertThat(result.isSuccess).isTrue()
        assertThat(RemoteArtworkCache.navidromeCachePartition)
            .isEqualTo(navidromeServerKeyDigest(navidromeServerKey("https://music.example", "alice")))
        assertThat(repo.credentialEpoch).isGreaterThan(epochBefore)
    }

    @Test
    fun `logout cancels the unique sync worker and bumps credential epoch`() = runTest {
        coEvery { navidromeDao.getAllPlaylistsList() } returns emptyList()
        coEvery { navidromeDao.clearAllSongs() } just Runs
        coEvery { navidromeDao.clearAllPlaylists() } just Runs
        coEvery { musicDao.clearAllNavidromeSongs() } just Runs
        val repo = repository(signedIn = true)
        val epochBefore = repo.credentialEpoch

        repo.logout()

        verify { workManager.cancelUniqueWork(NavidromeSyncWorker.WORK_NAME_ALL) }
        assertThat(repo.credentialEpoch).isGreaterThan(epochBefore)
        assertThat(RemoteArtworkCache.navidromeCachePartition).isNull()
    }

    @Test
    fun `unified library sync groups word-delimited album artists and protects band names`() = runTest {
        coEvery { navidromeDao.getDistinctNavidromeSongs(NavidromeRepository.LIBRARY_PLAYLIST_ID) } returns listOf(
            cachedSong("s1", "Collab", track = 1, disc = 1).copy(
                artist = "1tbsp feat. Beaks",
                albumArtist = "1tbsp feat. Beaks"
            ),
            cachedSong("s2", "Thunderstruck", track = 2, disc = 1).copy(
                artist = "AC/DC",
                albumArtist = "AC/DC"
            ),
            cachedSong("s3", "See You Again", track = 3, disc = 1).copy(
                artist = "Tyler, The Creator",
                albumArtist = "Tyler, The Creator"
            )
        )

        repository().syncUnifiedLibrarySongsFromNavidrome()

        val artistNames = syncedArtists.captured.map { it.name }
        assertThat(artistNames).containsAtLeast("1tbsp", "Beaks", "AC/DC", "Tyler, The Creator")
        assertThat(artistNames).doesNotContain("1tbsp feat. Beaks")
        assertThat(artistNames).doesNotContain("AC")
        assertThat(artistNames).doesNotContain("Tyler")
    }
}
