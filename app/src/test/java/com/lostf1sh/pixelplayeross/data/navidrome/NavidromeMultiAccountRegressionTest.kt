package com.lostf1sh.pixelplayeross.data.navidrome

import android.content.Context
import android.net.Uri
import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import com.lostf1sh.pixelplayeross.data.backup.module.BackupSongMetadata
import com.lostf1sh.pixelplayeross.data.backup.module.BackupSongResolver
import com.lostf1sh.pixelplayeross.data.backup.module.FavoritesModuleHandler
import com.lostf1sh.pixelplayeross.data.database.FavoritesDao
import com.lostf1sh.pixelplayeross.data.database.FavoritesEntity
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.database.NavidromeSongEntity
import com.lostf1sh.pixelplayeross.data.database.OfflineTrackDao
import com.lostf1sh.pixelplayeross.data.database.OfflineTrackEntity
import com.lostf1sh.pixelplayeross.data.favorites.mapBackedPrefs
import com.lostf1sh.pixelplayeross.data.image.RemoteArtworkCache
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeScrobbleQueue
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeStreamProfileSelector
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeProfile
import com.lostf1sh.pixelplayeross.data.navidrome.playback.PendingScrobble
import com.lostf1sh.pixelplayeross.data.navidrome.sync.NavidromeSyncStateStore
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.offline.CloudOfflineRepository
import com.lostf1sh.pixelplayeross.data.offline.OfflineDownloadStatus
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.presentation.navidrome.favorites.FavoriteLinkPreviewUi
import com.lostf1sh.pixelplayeross.presentation.navidrome.favorites.NavidromeFavoriteLinkViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class NavidromeMultiAccountRegressionTest {

    @TempDir
    lateinit var tempDir: File

    private fun accountRecord(
        url: String = "https://music.example",
        user: String = "alice",
        password: String = "pw",
        authMethod: NavidromeAuthMethod = NavidromeAuthMethod.TOKEN,
        capabilities: ServerCapabilities? = null,
        legacyIds: Boolean = false,
        enabled: Boolean = true
    ) = NavidromeAccountRecord(
        credentials = NavidromeCredentials(url, user, password),
        authMethod = authMethod,
        capabilities = capabilities,
        legacyIds = legacyIds,
        enabled = enabled
    )

    @Test
    fun `NavidromeAccounts triggers pending legacy data migration eagerly on init`() = runTest {
        val prefs = mapBackedPrefs(
            mutableMapOf(
                NavidromeAccountStore.LEGACY_SERVER_URL to "https://music.example",
                NavidromeAccountStore.LEGACY_USERNAME to "alice",
                NavidromeAccountStore.LEGACY_PASSWORD to "secret"
            )
        )
        val store = NavidromeAccountStore(prefs)
        assertThat(store.pendingLegacyDataMigration).isEqualTo(store.legacyAccountId)
        val migrated = CompletableDeferred<Unit>()

        NavidromeAccounts(
            store = store,
            apiFactory = { mockk(relaxed = true) },
            repositoryFactory = { record, _ ->
                mockk(relaxed = true) {
                    every { accountId } returns record.id
                    every { isLoggedInFlow } returns MutableStateFlow(record.enabled)
                }
            },
            legacyDataMigration = { migrated.complete(Unit) },
            appScope = backgroundScope
        )

        migrated.await()
        assertThat(migrated.isCompleted).isTrue()
    }

    @Test
    fun `CloudOfflineRepository awaits legacy migration and falls back to legacy URI`() = runTest {
        val downloadedFile = File(tempDir, "track.flac").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val prefs = mapBackedPrefs(
            mutableMapOf(
                NavidromeAccountStore.LEGACY_SERVER_URL to "https://music.example",
                NavidromeAccountStore.LEGACY_USERNAME to "alice",
                NavidromeAccountStore.LEGACY_PASSWORD to "secret"
            )
        )
        val store = NavidromeAccountStore(prefs)
        val legacyAccountId = store.legacyAccountId!!
        val canonicalUri = NavidromeSongUri.build(legacyAccountId, "song-1")
        val legacyUri = "navidrome://song-1"
        val migration = mockk<NavidromeLegacyDataMigration> {
            coEvery { ensureDone() } returns Unit
        }
        val dao = mockk<OfflineTrackDao>()
        val entity = OfflineTrackEntity(
            downloadId = "dl-1",
            attemptId = "att-1",
            sourceUri = legacyUri,
            songId = "-9000000000042",
            provider = "NAVIDROME",
            title = "Track",
            mimeType = "audio/flac",
            state = OfflineDownloadStatus.COMPLETE.storageValue,
            localPath = downloadedFile.absolutePath,
            createdAt = 1L,
            updatedAt = 1L
        )
        // Simulate canonical lookup missing while unmigrated row still exists under legacyUri.
        coEvery { dao.getBySourceUri(canonicalUri) } returns null
        coEvery { dao.getBySourceUri(legacyUri) } returns entity

        mockkStatic(Uri::class)
        try {
            val expectedUri = mockk<Uri>()
            every { Uri.fromFile(downloadedFile) } returns expectedUri
            val repo = CloudOfflineRepository(
                context = mockk(relaxed = true),
                dao = dao,
                workManager = mockk(relaxed = true),
                navidromeAccountStore = { store },
                navidromeLegacyDataMigration = { migration }
            )

            val resolved = repo.resolveLocalUri(legacyUri)

            assertThat(resolved).isSameInstanceAs(expectedUri)
            coVerify(exactly = 1) { migration.ensureDone() }
        } finally {
            unmockkStatic(Uri::class)
        }
    }

    @Test
    fun `NavidromeRepository awaits data migration before reading playlists, cached songs and favorite preview`() = runTest {
        val record = accountRecord(legacyIds = true)
        val dataReady = AtomicBoolean(false)
        val playlist = NavidromePlaylistEntity(
            accountId = record.id,
            id = "pl1",
            name = "Mix",
            comment = null,
            owner = "alice",
            coverArtId = null,
            songCount = 1,
            duration = 1000L,
            public = false,
            lastSyncTime = 1L
        )
        val song = NavidromeSongEntity(
            accountId = record.id,
            id = "__library___s1",
            navidromeId = "s1",
            playlistId = "__library__",
            title = "Song",
            artist = "Artist",
            artistId = null,
            album = "Album",
            albumId = null,
            coverArtId = null,
            duration = 1000L,
            trackNumber = 1,
            discNumber = 1,
            year = 2024,
            genre = null,
            bitRate = 320,
            mimeType = "audio/mpeg",
            suffix = "mp3",
            path = "p",
            dateAdded = 1L
        )
        val dao = mockk<NavidromeDao> {
            every { getAllPlaylists(record.id) } answers {
                assertThat(dataReady.get()).isTrue()
                flowOf(listOf(playlist))
            }
            every { getLibrarySongCount(record.id) } returns flowOf(1)
            every { getSongsByPlaylist(record.id, "pl1") } answers {
                assertThat(dataReady.get()).isTrue()
                flowOf(listOf(song))
            }
            coEvery { getSongByNavidromeId(record.id, "s1") } coAnswers {
                assertThat(dataReady.get()).isTrue()
                song
            }
        }
        val musicDao = mockk<MusicDao> {
            coEvery { getNavidromeSongUriMappingsWithUriPrefix(any()) } coAnswers {
                assertThat(dataReady.get()).isTrue()
                emptyList()
            }
        }
        val repository = NavidromeRepository(
            account = record,
            accountStore = NavidromeAccountStore(mapBackedPrefs(mutableMapOf())),
            api = mockk(relaxed = true),
            dao = dao,
            musicDao = musicDao,
            favoritesDao = mockk(relaxed = true),
            playlistPreferencesRepository = mockk(relaxed = true),
            userPreferencesRepository = mockk(relaxed = true),
            playlistWriteBack = mockk(relaxed = true),
            context = mockk(relaxed = true),
            syncStateStore = NavidromeSyncStateStore(File(tempDir, "sync")),
            awaitDataReady = { dataReady.set(true) }
        )

        assertThat(repository.getPlaylists().first()).containsExactly(playlist)
        assertThat(repository.getPlaylistSongs("pl1").first()).hasSize(1)
        assertThat(repository.cachedSong("s1")).isEqualTo(song)
        assertThat(repository.previewFavoriteLink().isSuccess).isTrue()
    }

    @Test
    fun `FavoriteBackupEntry preserves metadata SerializedName and ProGuard keep rule`() = runTest {
        val favoritesDao = mockk<FavoritesDao> {
            coEvery { getAllFavoritesOnce() } returns listOf(FavoritesEntity(songId = 42L, isFavorite = true, timestamp = 99L))
        }
        val resolver = mockk<BackupSongResolver> {
            coEvery { metadataFor(listOf("42")) } returns mapOf(
                "42" to BackupSongMetadata(title = "Track", artist = "Artist", album = "Album", duration = 180_000L)
            )
        }
        val handler = FavoritesModuleHandler(favoritesDao, resolver, Gson())
        val exported = handler.export()
        val firstObj = JsonParser.parseString(exported).asJsonArray[0].asJsonObject
        assertThat(firstObj.has("metadata")).isTrue()
        assertThat(firstObj.getAsJsonObject("metadata").get("title").asString).isEqualTo("Track")

        val entryClass = Class.forName("com.lostf1sh.pixelplayeross.data.backup.module.FavoriteBackupEntry")
        val metadataField = entryClass.getDeclaredField("metadata")
        assertThat(metadataField.getAnnotation(SerializedName::class.java)?.value).isEqualTo("metadata")

        val proguardFile = File("proguard-rules.pro").takeIf { it.isFile }
            ?: File("app/proguard-rules.pro")
        assertThat(proguardFile.isFile).isTrue()
        assertThat(proguardFile.readText())
            .contains("-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.FavoriteBackupEntry { *; }")
    }

    @Test
    fun `NavidromeFavoriteLinkViewModel updates targetAccountId, serverName and preview when advancing accounts`() {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        try {
            runTest(testDispatcher) {
                val rec1 = accountRecord(url = "https://one.example", user = "alice")
                val rec2 = accountRecord(url = "https://two.example", user = "bob")
                val state1 = MutableStateFlow(NavidromeFavoriteSyncState(accountKey = rec1.key.value, choice = null))
                val state2 = MutableStateFlow(NavidromeFavoriteSyncState(accountKey = rec2.key.value, choice = null))
                val fav1 = mockk<NavidromeFavoriteSync>(relaxed = true) {
                    every { state } returns state1
                    coEvery { setChoice(any()) } coAnswers {
                        state1.value = state1.value.copy(choice = firstArg())
                    }
                }
                val fav2 = mockk<NavidromeFavoriteSync>(relaxed = true) {
                    every { state } returns state2
                }
                val repo1 = mockk<NavidromeRepository>(relaxed = true) {
                    every { accountId } returns rec1.id
                    every { accountFlow } returns MutableStateFlow(rec1.toSummary())
                    every { favoriteSync } returns fav1
                    coEvery { previewFavoriteLink() } returns Result.success(NavidromeFavoriteLinkPreview(1, 2, 3))
                }
                val repo2 = mockk<NavidromeRepository>(relaxed = true) {
                    every { accountId } returns rec2.id
                    every { accountFlow } returns MutableStateFlow(rec2.toSummary())
                    every { favoriteSync } returns fav2
                    coEvery { previewFavoriteLink() } returns Result.success(NavidromeFavoriteLinkPreview(4, 5, 6))
                }
                val accounts = mockk<NavidromeAccounts> {
                    every { enabledRepositories } returns MutableStateFlow(listOf(repo1, repo2))
                    every { repositories } returns MutableStateFlow(listOf(repo1, repo2))
                    every { this@mockk.get(rec1.id) } returns repo1
                    every { this@mockk.get(rec2.id) } returns repo2
                }

                val viewModel = NavidromeFavoriteLinkViewModel(accounts)
                val collectJob = backgroundScope.launch {
                    launch { viewModel.shouldPrompt.collect {} }
                    launch { viewModel.serverName.collect {} }
                }
                advanceUntilIdle()

                assertThat(viewModel.shouldPrompt.value).isTrue()
                assertThat(viewModel.targetAccountId.value).isEqualTo(rec1.id)
                assertThat(viewModel.serverName.value).isEqualTo("alice · one.example")
                viewModel.loadPreview()
                advanceUntilIdle()
                assertThat(viewModel.preview.value)
                    .isEqualTo(FavoriteLinkPreviewUi.Ready(NavidromeFavoriteLinkPreview(1, 2, 3)))

                // Answering Account 1 advances directly to Account 2 while shouldPrompt stays true.
                viewModel.choose(NavidromeFavoriteSyncChoice.MERGE)
                advanceUntilIdle()

                assertThat(viewModel.shouldPrompt.value).isTrue()
                assertThat(viewModel.targetAccountId.value).isEqualTo(rec2.id)
                assertThat(viewModel.serverName.value).isEqualTo("bob · two.example")

                viewModel.loadPreview()
                advanceUntilIdle()
                assertThat(viewModel.preview.value)
                    .isEqualTo(FavoriteLinkPreviewUi.Ready(NavidromeFavoriteLinkPreview(4, 5, 6)))
                collectJob.cancel()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `NavidromeStreamProxy invalidateAccount evicts cached stream URLs for that account only`() = runTest {
        val acc1 = accountRecord(url = "https://one.example", user = "alice")
        val acc2 = accountRecord(url = "https://two.example", user = "bob")
        val acc1Calls = AtomicInteger(0)
        val acc2Calls = AtomicInteger(0)
        val repo1 = mockk<NavidromeRepository> {
            every { isLoggedIn } returns true
            every { api } returns mockk(relaxed = true)
            every { getStreamUrl("s1", any()) } answers { "https://one.example/stream?v=${acc1Calls.incrementAndGet()}" }
        }
        val repo2 = mockk<NavidromeRepository> {
            every { isLoggedIn } returns true
            every { api } returns mockk(relaxed = true)
            every { getStreamUrl("s1", any()) } answers { "https://two.example/stream?v=${acc2Calls.incrementAndGet()}" }
        }
        val accounts = mockk<NavidromeAccounts> {
            every { this@mockk.get(acc1.id) } returns repo1
            every { this@mockk.get(acc2.id) } returns repo2
            every { accountIdOf(any()) } answers { firstArg<NavidromeSongRef>().accountId }
        }
        val profileSelector = mockk<NavidromeStreamProfileSelector> {
            coEvery { streamProfile(any()) } returns NavidromeTranscodeProfile.ORIGINAL
        }
        val proxy = NavidromeStreamProxy(
            accounts = { accounts },
            profileSelector = profileSelector,
            okHttpClient = OkHttpClient()
        )

        proxy.warmUpStreamUrl(NavidromeSongUri.build(acc1.id, "s1"))
        proxy.warmUpStreamUrl(NavidromeSongUri.build(acc1.id, "s1"))
        proxy.warmUpStreamUrl(NavidromeSongUri.build(acc2.id, "s1"))
        assertThat(acc1Calls.get()).isEqualTo(1)
        assertThat(acc2Calls.get()).isEqualTo(1)

        proxy.invalidateAccount(acc1.id)

        proxy.warmUpStreamUrl(NavidromeSongUri.build(acc1.id, "s1"))
        proxy.warmUpStreamUrl(NavidromeSongUri.build(acc2.id, "s1"))
        assertThat(acc1Calls.get()).isEqualTo(2)
        assertThat(acc2Calls.get()).isEqualTo(1)
    }

    @Test
    fun `NavidromeRepository onRecordChanged updates API when authMethod or capabilities change`() {
        val initial = accountRecord(authMethod = NavidromeAuthMethod.PASSWORD, capabilities = null)
        val api = mockk<NavidromeApiService>(relaxed = true)
        val repository = NavidromeRepository(
            account = initial,
            accountStore = NavidromeAccountStore(mapBackedPrefs(mutableMapOf())),
            api = api,
            dao = mockk(relaxed = true),
            musicDao = mockk(relaxed = true),
            favoritesDao = mockk(relaxed = true),
            playlistPreferencesRepository = mockk(relaxed = true),
            userPreferencesRepository = mockk(relaxed = true),
            playlistWriteBack = mockk(relaxed = true),
            context = mockk(relaxed = true),
            syncStateStore = NavidromeSyncStateStore(File(tempDir, "sync"))
        )

        val caps = ServerCapabilities(openSubsonic = true, type = "navidrome", serverVersion = "0.55.0")
        repository.onRecordChanged(initial.copy(authMethod = NavidromeAuthMethod.TOKEN, capabilities = caps))

        verify(exactly = 1) { api.setCredentials(initial.credentials, NavidromeAuthMethod.TOKEN, caps) }
    }

    @Test
    fun `disabling an account while a rebuild waits on awaitDataReady does not re-insert songs`() = runTest {
        val record = accountRecord()
        val releaseMigration = CompletableDeferred<Unit>()
        val musicDao = mockk<MusicDao>(relaxed = true)
        val navidromeDao = mockk<NavidromeDao> {
            coEvery { getDistinctNavidromeSongs(any(), any()) } returns emptyList()
        }
        val prefs = mockk<UserPreferencesRepository>(relaxed = true) {
            every { groupByAlbumArtistFlow } returns flowOf(true)
            every { artistDelimitersFlow } returns flowOf(UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS)
            every { artistWordDelimitersFlow } returns flowOf(UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS)
            every { extractArtistsFromTitleFlow } returns flowOf(false)
        }
        val repository = NavidromeRepository(
            account = record,
            accountStore = NavidromeAccountStore(mapBackedPrefs(mutableMapOf())),
            api = mockk(relaxed = true),
            dao = navidromeDao,
            musicDao = musicDao,
            favoritesDao = mockk(relaxed = true),
            playlistPreferencesRepository = mockk(relaxed = true),
            userPreferencesRepository = prefs,
            playlistWriteBack = mockk(relaxed = true),
            context = mockk(relaxed = true),
            syncStateStore = NavidromeSyncStateStore(File(tempDir, "sync")),
            awaitDataReady = { releaseMigration.await() }
        )

        val rebuildJob = launch { repository.syncUnifiedLibrarySongsFromNavidrome() }
        // Account is switched off before awaitDataReady completes.
        repository.onRecordChanged(record.copy(enabled = false))
        releaseMigration.complete(Unit)
        rebuildJob.join()

        coVerify(exactly = 0) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { navidromeDao.getDistinctNavidromeSongs(any(), any()) }
    }

    @Test
    fun `RemoteArtworkCache and NavidromeScrobbleQueue clear only the removed account files`() = runTest {
        val acc1 = accountRecord(url = "https://one.example", user = "alice")
        val acc2 = accountRecord(url = "https://two.example", user = "bob")
        val coverDir = File(tempDir, "covers").apply { mkdirs() }
        val acc1Cover = File(coverDir, RemoteArtworkCache.cacheFileName("navidrome_cover", "c1", 500, acc1.id)).apply { writeText("a") }
        val acc2Cover = File(coverDir, RemoteArtworkCache.cacheFileName("navidrome_cover", "c1", 500, acc2.id)).apply { writeText("b") }
        val jellyfinCover = File(coverDir, RemoteArtworkCache.cacheFileName("jellyfin_cover", "c1", 500)).apply { writeText("j") }

        RemoteArtworkCache.clearNavidromeAccountCache(coverDir, acc1.id)

        assertThat(acc1Cover.exists()).isFalse()
        assertThat(acc2Cover.exists()).isTrue()
        assertThat(jellyfinCover.exists()).isTrue()

        val scrobbleDir = File(tempDir, "scrobbles")
        val scrobbleQueue = NavidromeScrobbleQueue { scrobbleDir }
        scrobbleQueue.enqueue(acc1.key.value, PendingScrobble("s1", 100L))
        scrobbleQueue.enqueue(acc2.key.value, PendingScrobble("s2", 200L))

        scrobbleQueue.clear(acc1.key.value)

        assertThat(scrobbleQueue.hasPending(acc1.key.value)).isFalse()
        assertThat(scrobbleQueue.pending(acc2.key.value)).containsExactly(PendingScrobble("s2", 200L))
    }

    @Test
    fun `NavidromeAccounts remove cancels syncs and invalidates stream proxy`() = runTest {
        val prefs = mapBackedPrefs(mutableMapOf())
        val store = NavidromeAccountStore(prefs)
        val record = accountRecord()
        store.upsert(record)
        val invalidated = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        val repo = mockk<NavidromeRepository>(relaxed = true) {
            every { accountId } returns record.id
            every { accountKey } returns record.key
            every { isLoggedInFlow } returns MutableStateFlow(true)
        }
        val accounts = NavidromeAccounts(
            store = store,
            apiFactory = { mockk(relaxed = true) },
            repositoryFactory = { _, _ -> repo },
            legacyDataMigration = {},
            appScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            onAccountInvalidated = { invalidated += it },
            cancelAccountSyncs = { cancelled += it }
        )

        accounts.remove(record.id)

        assertThat(invalidated).containsExactly(record.id)
        assertThat(cancelled).containsExactly(record.id)
        coVerify(exactly = 1) { repo.removeAccountData() }
        assertThat(store.get(record.id)).isNull()
    }
}
