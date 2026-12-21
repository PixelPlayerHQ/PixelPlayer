package com.lostf1sh.pixelplayeross.data.navidrome.playlist

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.database.NavidromePlaylistEntity
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromePlaylist
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer.Companion.failed
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer.Companion.http
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer.Companion.ok
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.param
import com.lostf1sh.pixelplayeross.data.network.navidrome.paramValues
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test

class NavidromePlaylistWriteBackTest {

    private val server = FakeSubsonicServer()
    private val api = NavidromeApiService(server.client).apply {
        setCredentials(NavidromeCredentials("https://music.example", "alice", "sesame"), NavidromeAuthMethod.TOKEN)
    }
    private val store = InMemoryStore()
    private val retryScheduler: NavidromePlaylistRetryScheduler = mockk(relaxed = true)
    private val repository: NavidromeRepository = mockk(relaxed = true)
    private val navidromeDao: NavidromeDao = mockk(relaxed = true)
    private val musicDao: MusicDao = mockk()

    /** App playlists by id, standing in for the playlist store. */
    private val appPlaylists = linkedMapOf<String, Playlist>()
    private val playlistPreferences: PlaylistPreferencesRepository = mockk {
        coEvery { getPlaylistsOnce() } answers { appPlaylists.values.toList() }
        coEvery { updatePlaylist(any()) } answers { firstArg<Playlist>().let { appPlaylists[it.id] = it } }
        coEvery { deletePlaylist(any()) } answers { appPlaylists.remove(firstArg<String>()) }
        coEvery { replacePlaylistSongs(any(), any()) } answers {
            val id = firstArg<String>()
            appPlaylists[id]?.let { appPlaylists[id] = it.copy(songIds = secondArg()) } != null
        }
    }

    // Launched flushes never run: each test flushes explicitly, so the order is deterministic.
    private val idleAppScope = TestScope()

    private fun newWriteBack(appScope: CoroutineScope) = NavidromePlaylistWriteBack(
        api = api,
        navidromeDao = navidromeDao,
        musicDao = musicDao,
        playlistPreferencesRepository = playlistPreferences,
        repository = { repository },
        store = store,
        retryScheduler = retryScheduler,
        appScope = appScope
    ).apply { onLoggedIn("https://music.example", "alice") }

    private val writeBack = newWriteBack(idleAppScope)

    private fun serverPlaylist(id: String, vararg appSongIds: String, name: String = "Mix") {
        appPlaylists["navidrome_playlist:$id"] =
            Playlist(id = "navidrome_playlist:$id", name = name, songIds = appSongIds.toList(), source = "NAVIDROME")
    }

    private fun playlistReply(vararg songIds: String) = ok {
        put("playlist", JSONObject().put("id", "p1").put("entry", JSONArray(songIds.map { JSONObject().put("id", it) })))
    }

    private suspend fun edit(
        playlistId: String,
        target: NavidromePlaylistWriteBack = writeBack,
        change: (Playlist) -> Playlist
    ): Int =
        target.trackEdits(listOf(playlistId)) {
            appPlaylists[playlistId] = change(appPlaylists.getValue(playlistId))
        }

    private fun queued() = store.ops.values.single()

    @Test
    fun `adding songs sends updatePlaylist with songIdToAdd`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("updatePlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + listOf("navidrome_b", "navidrome_c")) }
        assertThat(writeBack.flush()).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)

        val request = server.requestsTo("updatePlaylist").single()
        assertThat(request.param("playlistId")).isEqualTo("p1")
        assertThat(request.paramValues("songIdToAdd")).containsExactly("b", "c").inOrder()
        assertThat(request.paramValues("songIndexToRemove")).isEmpty()
        coVerify { repository.syncPlaylistSongs("p1") }
    }

    @Test
    fun `library song ids resolve to server ids through their content uri`() = runTest {
        serverPlaylist("p1")
        val librarySong = mockk<SongEntity> {
            every { id } returns -9_000_000_000_042L
            every { contentUriString } returns "navidrome://song%3Aone"
        }
        coEvery { musicDao.getSongsByIdsListSimple(listOf(-9_000_000_000_042L)) } returns listOf(librarySong)
        server.on("updatePlaylist", ok())

        val notOnServer = edit("navidrome_playlist:p1") { it.copy(songIds = listOf("-9000000000042", "17")) }
        writeBack.flush()

        // "17" is a MediaStore song: it can't be in a server playlist, so it is taken back out.
        assertThat(notOnServer).isEqualTo(1)
        assertThat(appPlaylists.getValue("navidrome_playlist:p1").songIds).containsExactly("-9000000000042")
        assertThat(server.requestsTo("updatePlaylist").single().paramValues("songIdToAdd")).containsExactly("song:one")
    }

    @Test
    fun `removing a song removes every server copy by its current position`() = runTest {
        serverPlaylist("p1", "navidrome_a", "navidrome_b", "navidrome_c")
        server.on("getPlaylist", playlistReply("a", "b", "x", "b", "c"))
        server.on("updatePlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds - "navidrome_b") }
        writeBack.flush()

        val request = server.requestsTo("updatePlaylist").single()
        assertThat(request.paramValues("songIndexToRemove")).containsExactly("1", "3").inOrder()
        assertThat(request.paramValues("songIdToAdd")).isEmpty()
    }

    @Test
    fun `reordering rewrites the server list keeping duplicates and unknown songs`() = runTest {
        serverPlaylist("p1", "navidrome_a", "navidrome_b", "navidrome_c")
        server.on("getPlaylist", playlistReply("a", "b", "x", "c", "a"))
        server.on("createPlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = listOf("navidrome_c", "navidrome_a", "navidrome_b")) }
        assertThat(queued()).containsExactly(NavidromePlaylistOp.Reorder("p1", listOf("c", "a", "b")))
        writeBack.flush()

        val request = server.requestsTo("createPlaylist").single()
        assertThat(request.param("playlistId")).isEqualTo("p1")
        assertThat(request.param("name")).isNull()
        assertThat(request.paramValues("songId")).containsExactly("c", "a", "a", "b", "x").inOrder()
    }

    @Test
    fun `renaming sends the new name and keeps it in the cached playlist`() = runTest {
        serverPlaylist("p1", "navidrome_a", name = "Old")
        val cached = NavidromePlaylistEntity("p1", "Old", null, "alice", null, 1, 0L, false, 0L)
        coEvery { navidromeDao.getPlaylistById("p1") } returns cached
        server.on("updatePlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(name = "New") }
        writeBack.flush()

        val request = server.requestsTo("updatePlaylist").single()
        assertThat(request.param("name")).isEqualTo("New")
        assertThat(request.paramValues("songIdToAdd")).isEmpty()
        coVerify { navidromeDao.insertPlaylist(cached.copy(name = "New")) }
    }

    @Test
    fun `deleting sends deletePlaylist and keeps the playlist out of the next sync until sent`() = runTest {
        server.on("deletePlaylist", http(503), ok())

        assertThat(writeBack.enqueueDelete("p1")).isTrue()
        assertThat(writeBack.flush()).isEqualTo(NavidromePlaylistWriteBack.FlushResult.RETRY)
        assertThat(writeBack.pendingDeletes()).containsExactly("p1")

        assertThat(writeBack.flush()).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        assertThat(writeBack.pendingDeletes()).isEmpty()
        assertThat(server.requestsTo("deletePlaylist").map { it.param("id") }).containsExactly("p1", "p1")
        coVerify(exactly = 0) { repository.syncPlaylistSongs(any()) }
    }

    @Test
    fun `creating sends name and songs then moves the app playlist to the server id`() = runTest {
        val pendingId = writeBack.newPendingPlaylistId()
        appPlaylists[pendingId] = Playlist(
            id = pendingId, name = "Road trip", songIds = listOf("navidrome_a", "navidrome_b"),
            coverColorArgb = 7, source = "NAVIDROME"
        )
        server.on("createPlaylist", ok {
            put("playlist", JSONObject().put("id", "new-1").put("name", "Road trip").put("owner", "alice"))
        })

        writeBack.enqueueCreate(pendingId)
        writeBack.flush()

        val request = server.requestsTo("createPlaylist").single()
        assertThat(request.param("name")).isEqualTo("Road trip")
        assertThat(request.param("playlistId")).isNull()
        assertThat(request.paramValues("songId")).containsExactly("a", "b").inOrder()
        assertThat(appPlaylists.keys).containsExactly("navidrome_playlist:new-1")
        assertThat(appPlaylists.getValue("navidrome_playlist:new-1").coverColorArgb).isEqualTo(7)
        coVerify { navidromeDao.insertPlaylist(match { it.id == "new-1" && it.songCount == 2 }) }
        coVerify { repository.syncPlaylistSongs("new-1") }
    }

    @Test
    fun `offline failures stay queued in order and are sent on the next flush`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("updatePlaylist", http(503), ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + "navidrome_b") }
        edit("navidrome_playlist:p1") { it.copy(name = "Renamed") }

        assertThat(writeBack.flush()).isEqualTo(NavidromePlaylistWriteBack.FlushResult.RETRY)
        assertThat(queued()).hasSize(2)
        assertThat(writeBack.hasPendingChanges("p1")).isTrue()
        coVerify(exactly = 0) { repository.syncPlaylistSongs(any()) }

        assertThat(writeBack.flush()).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        val sent = server.requestsTo("updatePlaylist")
        assertThat(sent).hasSize(3)
        assertThat(sent[1].paramValues("songIdToAdd")).containsExactly("b")
        assertThat(sent[2].param("name")).isEqualTo("Renamed")
        assertThat(store.ops.values.flatten()).isEmpty()
    }

    @Test
    fun `a refused change is dropped and the playlist reloaded from the server`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("updatePlaylist", failed(50, "Not owner"))

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + "navidrome_b") }

        assertThat(writeBack.flush()).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        assertThat(store.ops.values.flatten()).isEmpty()
        coVerify { repository.syncPlaylistSongs("p1") }
    }

    @Test
    fun `an edit is sent right away and a failure schedules a retry`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("updatePlaylist", http(503))
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sending = newWriteBack(appScope)

        edit("navidrome_playlist:p1", sending) { it.copy(songIds = it.songIds + "navidrome_b") }
        appScope.coroutineContext.job.children.forEach { it.join() }

        assertThat(server.requestsTo("updatePlaylist")).hasSize(1)
        verify { retryScheduler.scheduleRetry() }
        assertThat(queued()).hasSize(1)
    }

    @Test
    fun `read-only and foreign playlists can't be edited or deleted`() = runTest {
        serverPlaylist("smart", "navidrome_a")
        serverPlaylist("bobs", "navidrome_a")
        serverPlaylist("mine", "navidrome_a")
        writeBack.onServerPlaylistsSynced(
            listOf(
                NavidromePlaylist(id = "smart", name = "Smart", owner = "alice", readOnly = true),
                NavidromePlaylist(id = "bobs", name = "Bob's", owner = "bob"),
                NavidromePlaylist(id = "mine", name = "Mine", owner = "Alice")
            )
        )

        assertThat(writeBack.canEdit("navidrome_playlist:smart")).isFalse()
        assertThat(writeBack.canEdit("navidrome_playlist:bobs")).isFalse()
        assertThat(writeBack.canEdit("navidrome_playlist:mine")).isTrue()
        assertThat(writeBack.readOnlyPlaylistIds.value)
            .containsExactly("navidrome_playlist:smart", "navidrome_playlist:bobs")

        edit("navidrome_playlist:bobs") { it.copy(songIds = it.songIds + "navidrome_b") }
        assertThat(writeBack.enqueueDelete("smart")).isFalse()
        assertThat(writeBack.deletePlaylist("navidrome_playlist:bobs")).isFalse()

        assertThat(store.ops.values.flatten()).isEmpty()
        writeBack.flush()
        assertThat(server.requests).isEmpty()
        coVerify(exactly = 0) { repository.deletePlaylist(any()) }
    }

    @Test
    fun `queued changes belong to the account that made them`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + "navidrome_b") }

        writeBack.onLoggedIn("https://other.example", "alice")
        assertThat(writeBack.hasPendingChanges("p1")).isFalse()
        assertThat(writeBack.flush()).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        assertThat(server.requests).isEmpty()

        writeBack.onLoggedIn("https://music.example/", " alice ")
        assertThat(writeBack.hasPendingChanges("p1")).isTrue()
    }

    private class InMemoryStore : NavidromePlaylistWriteBackStore {
        val ops = mutableMapOf<String, List<NavidromePlaylistOp>>()
        private val readOnly = mutableMapOf<String, Set<String>>()

        override fun ops(account: String) = ops[account].orEmpty()
        override fun setOps(account: String, ops: List<NavidromePlaylistOp>) {
            this.ops[account] = ops
        }
        override fun readOnlyPlaylistIds(account: String) = readOnly[account].orEmpty()
        override fun setReadOnlyPlaylistIds(account: String, ids: Set<String>) {
            readOnly[account] = ids
        }
        override fun clear(account: String) {
            ops.remove(account)
            readOnly.remove(account)
        }
    }
}
