package com.lostf1sh.pixelplayeross.data.navidrome.sync

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.database.NavidromeSongEntity
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeResponseParser
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class NavidromePlaylistSyncTest {

    @TempDir
    lateinit var stateDir: File

    private val serverKey = navidromeServerKey("https://music.example", "alice")
    private val api: NavidromeApiService = mockk()
    private val dao: NavidromeDao = mockk()
    private val written = slot<Map<String, List<NavidromeSongEntity>>>()
    private val removed = slot<List<String>>()

    private val store by lazy { NavidromeSyncStateStore(stateDir) }
    private val sync by lazy {
        NavidromePlaylistSync(api, dao, store, NavidromeSongCacheLock(store) { serverKey })
    }

    private fun playlistJson(id: String, changed: String, songCount: Int) = JSONObject()
        .put("id", id)
        .put("name", "Playlist $id")
        .put("songCount", songCount)
        .put("changed", changed)

    private fun cached(json: JSONObject) = NavidromeResponseParser.parsePlaylist(json).let {
        NavidromePlaylistEntity(
            id = it.id, name = it.name, comment = it.comment, owner = it.owner, coverArtId = it.coverArt,
            songCount = it.songCount, duration = it.duration, public = it.public, lastSyncTime = 1L
        )
    }

    private fun fingerprint(json: JSONObject) =
        navidromePlaylistFingerprint(NavidromeResponseParser.parsePlaylist(json))!!

    private fun serve(vararg playlists: JSONObject) {
        coEvery { api.getPlaylists() } returns Result.success(playlists.toList())
        coEvery { api.getPlaylist(any()) } answers {
            Result.success(JSONObject() to listOf(JSONObject().put("id", "song-of-${firstArg<String>()}")))
        }
        coEvery { dao.applyPlaylistSync(any(), capture(removed), capture(written)) } just Runs
        coEvery { dao.insertPlaylists(any()) } just Runs
    }

    @Test
    fun `only new or changed playlists are fetched, in one write`() = runTest {
        val unchanged = playlistJson("p1", "2026-01-01T10:00:00Z", 1)
        val edited = playlistJson("p2", "2026-03-01T10:00:00Z", 2)
        val added = playlistJson("p3", "2026-03-02T10:00:00Z", 1)
        val gone = cached(playlistJson("p4", "2026-01-01T10:00:00Z", 1))
        serve(unchanged, edited, added)
        coEvery { dao.getAllPlaylistsList() } returns listOf(
            cached(unchanged),
            cached(playlistJson("p2", "2026-01-01T10:00:00Z", 1)),
            gone
        )
        store.update(serverKey) {
            it.copy(
                playlistFingerprints = mapOf(
                    "p1" to fingerprint(unchanged),
                    "p2" to fingerprint(playlistJson("p2", "2026-01-01T10:00:00Z", 1)),
                    "p4" to "old"
                )
            )
        }

        val outcome = sync.syncAll(serverKey)

        coVerify(exactly = 0) { api.getPlaylist("p1") }
        assertThat(written.captured.keys).containsExactly("p2", "p3")
        assertThat(removed.captured).containsExactly("p4")
        coVerify(exactly = 1) { dao.applyPlaylistSync(any(), any(), any()) }
        assertThat(outcome.refreshed.map { it.id }).containsExactly("p2", "p3")
        assertThat(store.read(serverKey).playlistFingerprints).containsExactly(
            "p1", fingerprint(unchanged),
            "p2", fingerprint(edited),
            "p3", fingerprint(added)
        )
    }

    @Test
    fun `unchanged playlists cause no fetch and no song write`() = runTest {
        val playlist = playlistJson("p1", "2026-01-01T10:00:00Z", 1)
        serve(playlist)
        coEvery { dao.getAllPlaylistsList() } returns listOf(cached(playlist))
        store.update(serverKey) { it.copy(playlistFingerprints = mapOf("p1" to fingerprint(playlist))) }
        val revision = store.read(serverKey).songCacheRevision

        val outcome = sync.syncAll(serverKey)

        assertThat(outcome.refreshed).isEmpty()
        coVerify(exactly = 0) { api.getPlaylist(any()) }
        coVerify(exactly = 0) { dao.applyPlaylistSync(any(), any(), any()) }
        assertThat(store.read(serverKey).songCacheRevision).isEqualTo(revision)
    }

    @Test
    fun `a failed playlist keeps its copy and is fetched again next time`() = runTest {
        val playlist = playlistJson("p1", "2026-03-01T10:00:00Z", 2)
        serve(playlist)
        coEvery { api.getPlaylist("p1") } returns Result.failure(IOException("timeout"))
        coEvery { dao.getAllPlaylistsList() } returns listOf(cached(playlistJson("p1", "2026-01-01T10:00:00Z", 1)))
        store.update(serverKey) { it.copy(playlistFingerprints = mapOf("p1" to "old")) }

        val outcome = sync.syncAll(serverKey)

        assertThat(outcome.failures.keys).containsExactly("p1")
        coVerify(exactly = 0) { dao.applyPlaylistSync(any(), any(), any()) }
        assertThat(store.read(serverKey).playlistFingerprints).doesNotContainKey("p1")
    }

    @Test
    fun `unsent local edits are sent first and a sync neither overwrites nor revives their playlists`() = runTest {
        val edited = playlistJson("p1", "2026-03-01T10:00:00Z", 3)
        val deleted = playlistJson("p2", "2026-03-01T10:00:00Z", 1)
        val added = playlistJson("p3", "2026-03-02T10:00:00Z", 1)
        serve(edited, deleted, added)
        val entities = slot<List<NavidromePlaylistEntity>>()
        coEvery { dao.applyPlaylistSync(capture(entities), capture(removed), capture(written)) } just Runs
        coEvery { dao.getAllPlaylistsList() } returns listOf(cached(playlistJson("p1", "2026-01-01T10:00:00Z", 2)))
        val writeBack = mockk<NavidromePlaylistWriteBack>(relaxed = true) {
            every { pendingDeletes() } returns setOf("p2")
            every { hasPendingChanges("p1") } returns true
        }
        val sync = NavidromePlaylistSync(api, dao, store, NavidromeSongCacheLock(store) { serverKey }, writeBack)

        sync.syncAll(serverKey)

        coVerifyOrder {
            writeBack.flush(reloadAfterFlush = false)
            api.getPlaylists()
        }
        verify { writeBack.onServerPlaylistsSynced(match { list -> list.map { it.id } == listOf("p1", "p2", "p3") }) }
        coVerify(exactly = 0) { api.getPlaylist("p1") }
        coVerify(exactly = 0) { api.getPlaylist("p2") }
        assertThat(written.captured.keys).containsExactly("p3")
        assertThat(entities.captured.map { it.id }).containsExactly("p1", "p3")
    }

    @Test
    fun `metadata-only playlist sync aborts if account logged out mid-sync`() = runTest {
        val original = playlistJson("p1", "2026-01-01T10:00:00Z", 1)
        val renamed = playlistJson("p1", "2026-01-01T10:00:00Z", 1).put("name", "Renamed")
        var activeKey: String? = serverKey
        coEvery { api.getPlaylists() } answers {
            // Simulate logout racing right as the network call returns.
            activeKey = null
            Result.success(listOf(renamed))
        }
        coEvery { dao.getAllPlaylistsList() } returns listOf(cached(original))
        coEvery { dao.insertPlaylists(any()) } just Runs
        store.update(serverKey) { it.copy(playlistFingerprints = mapOf("p1" to fingerprint(original))) }
        val guardedSync = NavidromePlaylistSync(api, dao, store, NavidromeSongCacheLock(store) { activeKey })

        val error = runCatching { guardedSync.syncAll(serverKey) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalStateException::class.java)
        coVerify(exactly = 0) { dao.insertPlaylists(any()) }
    }
}
