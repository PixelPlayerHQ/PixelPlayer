package com.lostf1sh.pixelplayeross.data.navidrome.sync

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeSongEntity
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAlbum
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeArtistRef
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicArtistIndex
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicScanStatus
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistCredit
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class NavidromeLibrarySyncTest {

    @TempDir
    lateinit var stateDir: File

    private val serverKey = navidromeServerKey("https://music.example", "alice")
    private val api: NavidromeApiService = mockk()
    private val dao: NavidromeDao = mockk()
    private val committed = slot<List<NavidromeSongEntity>>()

    private val store by lazy { NavidromeSyncStateStore(stateDir) }

    private fun librarySync(capabilities: ServerCapabilities = navidrome) = NavidromeLibrarySync(
        accountId = ACCOUNT,
        api = api,
        dao = dao,
        stateStore = store,
        songCacheLock = NavidromeSongCacheLock(store) { serverKey }
    ).also {
        coEvery { api.serverCapabilities(any()) } returns Result.success(capabilities)
        coEvery { api.getScanStatus() } returns Result.success(SubsonicScanStatus(scanning = false, count = 2, lastScan = 1_000L))
        coEvery { api.getIndexes(any(), any()) } returns Result.success(SubsonicArtistIndex(lastModified = 1_000L))
        coEvery { dao.replaceLibrarySongs(ACCOUNT, capture(committed)) } just Runs
    }

    private fun song(id: String) =
        NavidromeSong(id = id, title = id, artist = "Artist", album = "Album", albumId = "al-1", duration = 1_000L)

    @Test
    fun `an unchanged server skips the catalog pass`() = runTest {
        val sync = librarySync()
        coEvery { api.search3Songs(any(), any(), any(), any()) } answers {
            Result.success(if (thirdArg<Int>() == 0) listOf(song("a"), song("b")) else emptyList())
        }
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } returns Result.success(emptyList())
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 0
        assertThat(sync.sync(serverKey, listOf(null), force = false))
            .isEqualTo(NavidromeLibrarySync.Outcome.Committed(2))

        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 2
        val second = sync.sync(serverKey, listOf(null), force = false)

        assertThat(second).isEqualTo(NavidromeLibrarySync.Outcome.Unchanged(2))
        coVerify(exactly = 1) { api.search3Songs(any(), any(), 0, any()) }
        coVerify(exactly = 1) { dao.replaceLibrarySongs(any(), any()) }
        // The unchanged index was asked for only what changed since the stored reading.
        coVerify { api.getIndexes(null, 1_000L) }
    }

    @Test
    fun `a catalog pass records the OpenSubsonic artist lists its credits don't spell out`() = runTest {
        val sync = librarySync()
        val joined = song("a").copy(
            artist = "Alice • Bob",
            artists = listOf(NavidromeArtistRef("1", "Alice"), NavidromeArtistRef("2", "Bob"))
        )
        val single = song("b").copy(artists = listOf(NavidromeArtistRef("3", "Artist")))
        coEvery { api.search3Songs(any(), any(), any(), any()) } answers {
            Result.success(if (thirdArg<Int>() == 0) listOf(joined, single) else emptyList())
        }
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } returns Result.success(emptyList())
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 0

        sync.sync(serverKey, listOf(null), force = false)

        assertThat(store.readArtistCredits(serverKey))
            .containsExactly("a", CloudArtistCredit(artists = listOf("Alice", "Bob")))
    }

    @Test
    fun `a cache without recorded artist lists runs one catalog pass to record them`() = runTest {
        val sync = librarySync()
        coEvery { api.search3Songs(any(), any(), any(), any()) } answers {
            Result.success(if (thirdArg<Int>() == 0) listOf(song("a"), song("b")) else emptyList())
        }
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } returns Result.success(emptyList())
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 0
        sync.sync(serverKey, listOf(null), force = false)
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 2
        // As an install from before artist lists were recorded has it.
        stateDir.listFiles { file -> file.name.endsWith(".artist_credits.json") }!!.forEach { it.delete() }

        assertThat(sync.sync(serverKey, listOf(null), force = false))
            .isEqualTo(NavidromeLibrarySync.Outcome.Committed(2))
        assertThat(sync.sync(serverKey, listOf(null), force = false))
            .isEqualTo(NavidromeLibrarySync.Outcome.Unchanged(2))
    }

    @Test
    fun `a forced sync, a rescan or a cleared cache runs the catalog pass again`() = runTest {
        val sync = librarySync()
        coEvery { api.search3Songs(any(), any(), any(), any()) } answers {
            Result.success(if (thirdArg<Int>() == 0) listOf(song("a")) else emptyList())
        }
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } returns Result.success(emptyList())
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 1
        sync.sync(serverKey, listOf(null), force = false)

        assertThat(sync.sync(serverKey, listOf(null), force = true))
            .isInstanceOf(NavidromeLibrarySync.Outcome.Committed::class.java)

        coEvery { api.getScanStatus() } returns Result.success(SubsonicScanStatus(scanning = false, count = 1, lastScan = 2_000L))
        assertThat(sync.sync(serverKey, listOf(null), force = false))
            .isInstanceOf(NavidromeLibrarySync.Outcome.Committed::class.java)

        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 0
        assertThat(sync.sync(serverKey, listOf(null), force = false))
            .isInstanceOf(NavidromeLibrarySync.Outcome.Committed::class.java)
    }

    @Test
    fun `a server without change signals always runs the catalog pass`() = runTest {
        val sync = librarySync()
        coEvery { api.getScanStatus() } returns Result.success(SubsonicScanStatus(scanning = false, count = 1))
        coEvery { api.getIndexes(any(), any()) } returns Result.success(SubsonicArtistIndex(lastModified = 0L))
        coEvery { api.search3Songs(any(), any(), any(), any()) } answers {
            Result.success(if (thirdArg<Int>() == 0) listOf(song("a")) else emptyList())
        }
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } returns Result.success(emptyList())
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 1

        sync.sync(serverKey, listOf(null), force = false)
        sync.sync(serverKey, listOf(null), force = false)

        coVerify(exactly = 2) { dao.replaceLibrarySongs(any(), any()) }
    }

    @Test
    fun `a failed album keeps the previous library and stops deletions`() = runTest {
        val sync = librarySync(ServerCapabilities(openSubsonic = false))
        store.update(serverKey) { it.copy(catalogComplete = true) }
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 40
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } returns Result.success(
            listOf(
                NavidromeAlbum(id = "al-1", name = "One", artist = "A"),
                NavidromeAlbum(id = "al-2", name = "Two", artist = "A")
            )
        )
        coEvery { api.getAlbum("al-1") } returns Result.success(listOf(JSONObject().put("id", "x1")))
        coEvery { api.getAlbum("al-2") } returns Result.failure(IOException("connection reset"))

        val error = runCatching { sync.sync(serverKey, listOf(null), force = true) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IOException::class.java)
        coVerify(exactly = 0) { dao.replaceLibrarySongs(any(), any()) }
        assertThat(store.read(serverKey).catalogComplete).isFalse()
    }

    @Test
    fun `an empty answer next to a cached library keeps the library`() = runTest {
        val sync = librarySync()
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 40
        coEvery { api.search3Songs(any(), any(), any(), any()) } returns Result.success(emptyList())
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } returns Result.success(emptyList())

        val error = runCatching { sync.sync(serverKey, listOf(null), force = true) }.exceptionOrNull()

        assertThat(error).isInstanceOf(NavidromeEmptyCatalogException::class.java)
        coVerify(exactly = 0) { dao.replaceLibrarySongs(any(), any()) }
    }

    @Test
    fun `a committed pass stores the album covers`() = runTest {
        val sync = librarySync()
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 0
        coEvery { api.search3Songs(any(), any(), any(), any()) } answers {
            Result.success(if (thirdArg<Int>() == 0) listOf(song("a")) else emptyList())
        }
        coEvery { api.getAlbumList2(any(), any(), any(), any(), any(), any(), any()) } returns
            Result.success(listOf(NavidromeAlbum(id = "al-1", name = "Album", artist = "A", coverArt = "al-1_0")))

        sync.sync(serverKey, listOf(null), force = false)

        assertThat(committed.captured.map { it.navidromeId }).containsExactly("a")
        assertThat(store.readAlbumCoverArt(serverKey)).containsExactly("al-1", "al-1_0")
        assertThat(store.read(serverKey).catalogComplete).isTrue()
    }

    @Test
    fun `a failed catalog pass after logout does not recreate deleted sync state files`() = runTest {
        var activeKey: String? = serverKey
        val guardedSync = NavidromeLibrarySync(
            accountId = ACCOUNT,
            api = api,
            dao = dao,
            stateStore = store,
            songCacheLock = NavidromeSongCacheLock(store) { activeKey }
        )
        coEvery { api.serverCapabilities(any()) } returns Result.success(navidrome)
        coEvery { api.getScanStatus() } returns Result.success(SubsonicScanStatus(scanning = false, count = 1, lastScan = 1_000L))
        coEvery { api.getIndexes(any(), any()) } returns Result.success(SubsonicArtistIndex(lastModified = 1_000L))
        coEvery { dao.getLibrarySongCountOnce(ACCOUNT) } returns 0
        coEvery { api.search3Songs(any(), any(), any(), any()) } answers {
            // Simulate account removal clearing state mid-sync right before the request fails.
            activeKey = null
            store.clear(serverKey)
            Result.failure(IOException("cancelled"))
        }

        val error = runCatching { guardedSync.sync(serverKey, listOf(null), force = true) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IOException::class.java)
        assertThat(stateDir.listFiles().orEmpty()).isEmpty()
    }

    private companion object {
        val navidrome = ServerCapabilities(openSubsonic = true, type = "navidrome", serverVersion = "0.55.0")
        const val ACCOUNT = "0123456789abcdef"
    }
}
