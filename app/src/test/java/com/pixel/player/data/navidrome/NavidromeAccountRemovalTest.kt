package com.pixel.player.data.navidrome

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.favorites.mapBackedPrefs
import com.pixel.player.data.image.RemoteArtworkCache
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.navidrome.playlist.NavidromeAppPlaylistIds
import com.pixel.player.data.navidrome.sync.NavidromeSyncStateStore
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.stream.CloudAccountRef
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class NavidromeAccountRemovalTest {

    @TempDir
    lateinit var tempDir: File

    private val previousPartition = RemoteArtworkCache.legacyNavidromePartition
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = NavidromeAccountStore(mapBackedPrefs(ConcurrentHashMap<String, Any?>()))
    private val cancelledSyncs = Collections.synchronizedList(mutableListOf<String>())
    private val hiddenNotices = AtomicInteger()
    private val hiddenRepositories = Collections.synchronizedList(mutableListOf<NavidromeRepository>())
    private val removedData = Collections.synchronizedList(mutableListOf<CloudAccountRef>())

    /** What clearing an account's data does. */
    private var clearData: suspend () -> Unit = {}

    /** What clearing its downloads and queue entries does. */
    private var cleanUp: suspend () -> Unit = {}

    private val clearing = CompletableDeferred<Unit>()
    private val finishClearing = CompletableDeferred<Unit>()

    private fun holdRemovalWhileClearing() {
        clearData = {
            clearing.complete(Unit)
            finishClearing.await()
        }
    }

    private val api = mockk<NavidromeApiService>(relaxed = true) {
        coEvery { ping() } returns Result.success(true)
        coEvery { serverCapabilities(any()) } returns Result.failure(IOException("offline"))
        every { activeAuthMethod } returns NavidromeAuthMethod.TOKEN
    }

    private fun record(password: String = "old") = NavidromeAccountRecord(
        credentials = NavidromeCredentials("https://music.example", "alice", password),
        authMethod = NavidromeAuthMethod.TOKEN,
        capabilities = null
    )

    private fun accounts() = NavidromeAccounts(
        store = store,
        apiFactory = { api },
        repositoryFactory = { record, _ ->
            mockk<NavidromeRepository>(relaxed = true) {
                every { accountId } returns record.id
                every { accountKey } returns record.key
                every { isLoggedInFlow } returns MutableStateFlow(record.enabled)
                every { isLoggedIn } returns record.enabled
                coEvery { removeAccountData() } coAnswers { clearData() }
                coEvery { hideFromLibrary() } coAnswers { hiddenRepositories += self as NavidromeRepository }
            }
        },
        appScope = appScope,
        cancelAccountSyncs = { cancelledSyncs += it },
        onSongsHidden = { hiddenNotices.incrementAndGet() },
        onDataRemoved = {
            cleanUp()
            removedData += it
        }
    )

    @AfterEach
    fun tearDown() {
        appScope.cancel()
        RemoteArtworkCache.legacyNavidromePartition = previousPartition
    }

    @Test
    fun `an account is removed to the end after the screen that asked for it is gone`() = runTest {
        holdRemovalWhileClearing()
        val account = store.upsert(record())
        val accounts = accounts()

        val screen = launch(Dispatchers.Default) { accounts.remove(account.id) }
        clearing.await()
        screen.cancelAndJoin()
        // If the process ended here, the account would come back switched off.
        assertThat(store.get(account.id)?.enabled).isFalse()
        finishClearing.complete(Unit)

        accounts.repositories.first { it.isEmpty() }
        assertThat(store.get(account.id)).isNull()
        assertThat(removedData).containsExactly(CloudAccountRef.Navidrome(account.id, ownsLegacyUris = true))
    }

    @Test
    fun `signing in again waits for the removal, which then leaves the new sign-in alone`() = runTest {
        holdRemovalWhileClearing()
        val old = store.upsert(record(password = "old"))
        val accounts = accounts()
        val oldRepository = accounts.get(old.id)

        val removal = launch(Dispatchers.Default) { accounts.remove(old.id) }
        clearing.await()
        val signIn = async {
            accounts.login(
                NavidromeLoginRequest("https://music.example", "alice", "new", NavidromeAuthMethod.TOKEN)
            )
        }
        // On a real dispatcher, so that this is real time: the sign-in itself takes only moments.
        val finishedEarly = withContext(Dispatchers.Default) { withTimeoutOrNull(300) { signIn.join() } }
        assertThat(finishedEarly).isNull()

        finishClearing.complete(Unit)
        removal.join()
        assertThat(signIn.await().isSuccess).isTrue()

        val saved = store.get(old.id)
        assertThat(saved?.credentials?.password).isEqualTo("new")
        assertThat(saved?.enabled).isTrue()
        assertThat(accounts.get(old.id)).isNotNull()
        assertThat(accounts.get(old.id)).isNotSameInstanceAs(oldRepository)
        assertThat(removedData).hasSize(1)
    }

    @Test
    fun `an account whose data, downloads or queue entries are left can be removed again`() = runTest {
        clearData = { throw IOException("disk full") }
        val account = store.upsert(record())
        val accounts = accounts()
        val firstRepository = accounts.get(account.id)

        accounts.remove(account.id)

        assertThat(store.get(account.id)?.enabled).isFalse()
        assertThat(accounts.get(account.id)).isNotNull()
        assertThat(accounts.get(account.id)).isNotSameInstanceAs(firstRepository)

        clearData = {}
        cleanUp = { throw IOException("disk full") }
        accounts.remove(account.id)
        assertThat(store.get(account.id)?.enabled).isFalse()

        cleanUp = {}
        accounts.remove(account.id)
        assertThat(store.accounts.value).isEmpty()
        assertThat(removedData).hasSize(1)
    }

    @Test
    fun `switching an account off stops its syncs and hides its playlists but keeps its data`() = runTest {
        val account = store.upsert(record())
        val accounts = accounts()
        val playlistId = NavidromeAppPlaylistIds.forServerPlaylist(account.id, legacyIds = false, "p1")

        accounts.setEnabled(account.id, false)

        assertThat(cancelledSyncs).containsExactly(account.id)
        assertThat(hiddenRepositories).hasSize(1)
        assertThat(hiddenNotices.get()).isEqualTo(1)
        assertThat(removedData).isEmpty()
        assertThat(accounts.isSwitchedOffPlaylist(playlistId)).isTrue()
        assertThat(accounts.isSwitchedOffPlaylist("local-playlist")).isFalse()

        accounts.setEnabled(account.id, true)
        assertThat(accounts.isSwitchedOffPlaylist(playlistId)).isFalse()
    }

    @Test
    fun `removing a switched-off account deletes the likes and lyrics of its hidden songs`() = runTest {
        val account = record().copy(enabled = false)
        val otherSongId = -7L
        val hiddenSongIds = listOf("a", "b").map { NavidromeUnifiedIds.songId(account.id, it) }
        val lyricsDir = File(tempDir, "lyrics").apply { mkdirs() }
        (hiddenSongIds + otherSongId).forEach { File(lyricsDir, "$it.json").writeText("{}") }
        val deletedSongIds = slot<List<Long>>()
        // Its songs are out of the library, only the cached rows still name them.
        val dao = mockk<NavidromeDao>(relaxed = true) {
            coEvery { getAllPlaylistsList(account.id) } returns emptyList()
            coEvery { getCachedSongIds(account.id) } returns listOf("a", "b")
        }
        val musicDao = mockk<MusicDao>(relaxed = true) {
            coEvery { getNavidromeSongIdsWithUriPrefix(any()) } returns emptyList()
            coEvery { deleteSongsAndRelatedData(capture(deletedSongIds)) } just Runs
        }
        val repository = NavidromeRepository(
            account = account,
            accountStore = store,
            api = api,
            dao = dao,
            musicDao = musicDao,
            favoritesDao = mockk(relaxed = true),
            playlistPreferencesRepository = mockk(relaxed = true),
            userPreferencesRepository = mockk(relaxed = true),
            playlistWriteBack = mockk(relaxed = true),
            context = mockk<Context>(relaxed = true) {
                every { filesDir } returns tempDir
                every { cacheDir } returns tempDir
            },
            syncStateStore = NavidromeSyncStateStore(File(tempDir, "sync"))
        )

        repository.removeAccountData()

        assertThat(deletedSongIds.captured).containsExactlyElementsIn(hiddenSongIds)
        coVerify { musicDao.releaseHiddenArtists(listOf(NavidromeSongUri.accountPrefix(account.id))) }
        assertThat(lyricsDir.list()).asList().containsExactly("$otherSongId.json")
    }
}
