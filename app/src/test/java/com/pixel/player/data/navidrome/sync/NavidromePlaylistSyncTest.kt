package com.pixel.player.data.navidrome.sync

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.database.NavidromePlaylistEntity
import com.pixel.player.data.database.NavidromeSongEntity
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.NavidromeResponseParser
import com.pixel.player.data.network.navidrome.SubsonicScanStatus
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
    private val appPlaylists = FakeAppPlaylists()
    private val sync by lazy {
        NavidromePlaylistSync(ACCOUNT, api, dao, store, NavidromeSongCacheLock(store) { serverKey }, appPlaylists)
    }

    /** The app's playlists as server playlist id to server song ids. */
    private class FakeAppPlaylists : NavidromeAppPlaylists {
        val songs = linkedMapOf<String, List<String>>()

        override suspend fun serverPlaylistIds(): Set<String> = songs.keys.toSet()

        override suspend fun hasSongsMissingFrom(playlist: NavidromePlaylistSync.RefreshedPlaylist): Boolean =
            songs[playlist.id].orEmpty().any { id -> playlist.songs.none { it.navidromeId == id } }

        /** Playlists edited here while the sync reads them. */
        val edited = mutableSetOf<String>()

        override suspend fun save(playlist: NavidromePlaylistSync.RefreshedPlaylist): Boolean {
            if (playlist.id in edited) return false
            songs[playlist.id] = playlist.songs.map { it.navidromeId }
            return true
        }

        override suspend fun delete(serverPlaylistId: String) {
            songs.remove(serverPlaylistId)
        }
    }

    private fun playlistJson(id: String, changed: String, songCount: Int) = JSONObject()
        .put("id", id)
        .put("name", "Playlist $id")
        .put("songCount", songCount)
        .put("changed", changed)

    private fun cached(json: JSONObject) = NavidromeResponseParser.parsePlaylist(json).let {
        NavidromePlaylistEntity(
            accountId = ACCOUNT, id = it.id, name = it.name, comment = it.comment, owner = it.owner, coverArtId = it.coverArt,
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
        coEvery { dao.applyPlaylistSync(ACCOUNT, any(), capture(removed), capture(written)) } just Runs
        coEvery { dao.insertPlaylists(any()) } just Runs
        coEvery { dao.getCachedDatesAdded(ACCOUNT, any()) } returns emptyList()
        coEvery { dao.getPlaylistById(ACCOUNT, any()) } returns null
        coEvery { dao.hasSongsOutsideLibrary(ACCOUNT, any()) } returns true
        coEvery { dao.countLibrarySongs(ACCOUNT, any()) } returns 0
        coEvery { api.getScanStatus() } returns Result.success(SubsonicScanStatus(scanning = false))
    }

    /** `getPlaylist` answers with [songIds]. */
    private fun songsReply(vararg songIds: String) =
        Result.success(JSONObject() to songIds.map { JSONObject().put("id", it) })

    @Test
    fun `only new or changed playlists are fetched, in one write`() = runTest {
        val unchanged = playlistJson("p1", "2026-01-01T10:00:00Z", 1)
        val edited = playlistJson("p2", "2026-03-01T10:00:00Z", 2)
        val added = playlistJson("p3", "2026-03-02T10:00:00Z", 1)
        val gone = cached(playlistJson("p4", "2026-01-01T10:00:00Z", 1))
        serve(unchanged, edited, added)
        listOf("p1", "p2", "p4").forEach { appPlaylists.songs[it] = listOf("song-of-$it") }
        coEvery { dao.getAllPlaylistsList(ACCOUNT) } returns listOf(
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
        coVerify(exactly = 1) { dao.applyPlaylistSync(any(), any(), any(), any()) }
        assertThat(outcome.refreshed.map { it.id }).containsExactly("p2", "p3")
        assertThat(appPlaylists.songs.keys).containsExactly("p1", "p2", "p3")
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
        appPlaylists.songs["p1"] = listOf("song-of-p1")
        coEvery { dao.getAllPlaylistsList(ACCOUNT) } returns listOf(cached(playlist))
        store.update(serverKey) { it.copy(playlistFingerprints = mapOf("p1" to fingerprint(playlist))) }
        val revision = store.read(serverKey).songCacheRevision

        val outcome = sync.syncAll(serverKey)

        assertThat(outcome.refreshed).isEmpty()
        coVerify(exactly = 0) { api.getPlaylist(any()) }
        coVerify(exactly = 0) { dao.applyPlaylistSync(any(), any(), any(), any()) }
        assertThat(store.read(serverKey).songCacheRevision).isEqualTo(revision)
    }

    @Test
    fun `a failed playlist keeps its copy and is fetched again next time`() = runTest {
        val playlist = playlistJson("p1", "2026-03-01T10:00:00Z", 2)
        serve(playlist)
        appPlaylists.songs["p1"] = listOf("a")
        coEvery { api.getPlaylist("p1") } returns Result.failure(IOException("timeout"))
        coEvery { dao.getAllPlaylistsList(ACCOUNT) } returns listOf(cached(playlistJson("p1", "2026-01-01T10:00:00Z", 1)))
        store.update(serverKey) { it.copy(playlistFingerprints = mapOf("p1" to "old")) }

        val outcome = sync.syncAll(serverKey)

        assertThat(outcome.failures.keys).containsExactly("p1")
        coVerify(exactly = 0) { dao.applyPlaylistSync(any(), any(), any(), any()) }
        assertThat(store.read(serverKey).playlistFingerprints).doesNotContainKey("p1")
    }

    @Test
    fun `unsent local edits are sent first and a sync neither overwrites nor revives their playlists`() = runTest {
        val edited = playlistJson("p1", "2026-03-01T10:00:00Z", 3)
        val deleted = playlistJson("p2", "2026-03-01T10:00:00Z", 1)
        val added = playlistJson("p3", "2026-03-02T10:00:00Z", 1)
        serve(edited, deleted, added)
        appPlaylists.songs["p1"] = listOf("a", "b")
        val entities = slot<List<NavidromePlaylistEntity>>()
        coEvery { dao.applyPlaylistSync(ACCOUNT, capture(entities), capture(removed), capture(written)) } just Runs
        coEvery { dao.getAllPlaylistsList(ACCOUNT) } returns listOf(cached(playlistJson("p1", "2026-01-01T10:00:00Z", 2)))
        val writeBack = mockk<NavidromePlaylistWriteBack>(relaxed = true) {
            every { pendingDeletes(ACCOUNT) } returns setOf("p2")
            every { hasPendingChanges(ACCOUNT, "p1") } returns true
        }
        val sync = NavidromePlaylistSync(
            ACCOUNT, api, dao, store, NavidromeSongCacheLock(store) { serverKey }, appPlaylists, writeBack
        )

        sync.syncAll(serverKey)

        coVerifyOrder {
            writeBack.flush(ACCOUNT, reloadSyncedPlaylists = false)
            api.getPlaylists()
        }
        verify { writeBack.onServerPlaylistsSynced(ACCOUNT, match { list -> list.map { it.id } == listOf("p1", "p2", "p3") }) }
        coVerify(exactly = 0) { api.getPlaylist("p1") }
        coVerify(exactly = 0) { api.getPlaylist("p2") }
        assertThat(written.captured.keys).containsExactly("p3")
        assertThat(entities.captured.map { it.id }).containsExactly("p1", "p3")
        assertThat(appPlaylists.songs["p1"]).containsExactly("a", "b")
    }

    @Test
    fun `metadata-only playlist upsert aborts if the account was removed mid-sync`() = runTest {
        val updated = playlistJson("p1", "2026-01-01T10:00:00Z", 1).put("name", "Renamed on server")
        serve(updated)
        appPlaylists.songs["p1"] = listOf("song-of-p1")
        coEvery { dao.getAllPlaylistsList(ACCOUNT) } returns listOf(cached(playlistJson("p1", "2026-01-01T10:00:00Z", 1)))
        store.update(serverKey) { it.copy(playlistFingerprints = mapOf("p1" to fingerprint(updated))) }
        var activeKey: String? = serverKey
        coEvery { api.getPlaylists() } coAnswers {
            activeKey = null
            Result.success(listOf(updated))
        }
        val guardedSync = NavidromePlaylistSync(
            ACCOUNT, api, dao, store, NavidromeSongCacheLock(store) { activeKey }, appPlaylists
        )

        val error = runCatching { guardedSync.syncAll(serverKey) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalStateException::class.java)
        coVerify(exactly = 0) { dao.insertPlaylists(any()) }
    }

    /** `p1` cached with songs a and b, unchanged since the last sync unless [changed] says otherwise. */
    private fun cachedPlaylist(changed: String = "2026-01-01T10:00:00Z") {
        val before = playlistJson("p1", "2026-01-01T10:00:00Z", 2)
        serve(playlistJson("p1", changed, 2))
        coEvery { dao.getAllPlaylistsList(ACCOUNT) } returns listOf(cached(before))
        store.update(serverKey) { it.copy(playlistFingerprints = mapOf("p1" to fingerprint(before))) }
        appPlaylists.songs["p1"] = listOf("a", "b")
    }

    @Test
    fun `a playlist the server lists short while it may be scanning is kept and read again later`() = runTest {
        val scanning = Result.success(SubsonicScanStatus(scanning = true))
        val idle = Result.success(SubsonicScanStatus(scanning = false))
        val unread = Result.failure<SubsonicScanStatus>(IOException("timeout"))
        for (answers in listOf(listOf(scanning), listOf(idle, unread))) {
            cachedPlaylist(changed = "2026-03-01T10:00:00Z")
            coEvery { api.getPlaylist("p1") } returns songsReply("a")
            coEvery { api.getScanStatus() } returnsMany answers

            assertThat(sync.syncAll(serverKey).failures).isEmpty()

            assertThat(appPlaylists.songs["p1"]).containsExactly("a", "b")
            assertThat(store.read(serverKey).playlistFingerprints).doesNotContainKey("p1")
        }
        coVerify(exactly = 0) { dao.applyPlaylistSync(any(), any(), any(), any()) }
    }

    @Test
    fun `a playlist edited while it was read is read again next time`() = runTest {
        cachedPlaylist(changed = "2026-03-01T10:00:00Z")
        coEvery { api.getPlaylist("p1") } returns songsReply("a", "b", "c")
        appPlaylists.edited += "p1"

        sync.syncAll(serverKey)

        assertThat(appPlaylists.songs["p1"]).containsExactly("a", "b")
        assertThat(store.read(serverKey).playlistFingerprints).doesNotContainKey("p1")
    }

    @Test
    fun `a short list next to a finished scan is read once more before it counts`() = runTest {
        cachedPlaylist(changed = "2026-03-01T10:00:00Z")
        coEvery { api.getPlaylist("p1") } returnsMany listOf(songsReply("a"), songsReply("a", "b", "c"))

        sync.syncAll(serverKey)

        assertThat(appPlaylists.songs["p1"]).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `an unchanged playlist whose app copy is missing is fetched again`() = runTest {
        cachedPlaylist()
        appPlaylists.songs.clear()

        sync.syncAll(serverKey)

        assertThat(appPlaylists.songs.keys).containsExactly("p1")
    }

    @Test
    fun `a playlist deleted here while a sync reads it does not come back`() = runTest {
        cachedPlaylist(changed = "2026-03-01T10:00:00Z")
        coEvery { api.getPlaylist("p1") } coAnswers {
            sync.deleteHere(serverKey, listOf("p1"))
            songsReply("a", "b")
        }

        val outcome = sync.syncAll(serverKey)

        assertThat(outcome.refreshed).isEmpty()
        assertThat(appPlaylists.songs).isEmpty()
        assertThat(store.read(serverKey).playlistFingerprints).isEmpty()
    }

    @Test
    fun `only songs outside the library make a changed playlist rebuild it`() = runTest {
        cachedPlaylist(changed = "2026-03-01T10:00:00Z")
        coEvery { api.getPlaylist("p1") } returns songsReply("a", "b", "c")
        coEvery { dao.hasSongsOutsideLibrary(ACCOUNT, any()) } returns false
        coEvery { dao.countLibrarySongs(ACCOUNT, any()) } answers { secondArg<List<String>>().size }
        val revision = store.read(serverKey).songCacheRevision

        sync.syncAll(serverKey)
        assertThat(appPlaylists.songs["p1"]).containsExactly("a", "b", "c").inOrder()
        assertThat(store.read(serverKey).songCacheRevision).isEqualTo(revision)

        coEvery { dao.countLibrarySongs(ACCOUNT, any()) } answers { secondArg<List<String>>().size - 1 }
        sync.syncOne(serverKey, "p1")
        assertThat(store.read(serverKey).songCacheRevision).isEqualTo(revision + 1)
    }

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
    }
}
