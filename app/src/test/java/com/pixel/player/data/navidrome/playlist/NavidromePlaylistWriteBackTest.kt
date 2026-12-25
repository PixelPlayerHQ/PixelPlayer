package com.pixel.player.data.navidrome.playlist

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.NavidromeDao
import com.pixel.player.data.database.NavidromePlaylistEntity
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.navidrome.NavidromeAccountKey
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.accountsLoader
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.navidrome.model.NavidromePlaylist
import com.pixel.player.data.network.navidrome.FakeSubsonicServer
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.failed
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.http
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.ok
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.param
import com.pixel.player.data.network.navidrome.paramValues
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.editPlaylistsIn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap

class NavidromePlaylistWriteBackTest {

    private val server = FakeSubsonicServer()
    private val api = NavidromeApiService(server.client).apply {
        setCredentials(NavidromeCredentials("https://music.example", "alice", "sesame"), NavidromeAuthMethod.TOKEN)
    }
    private val store = InMemoryStore()
    private val retryScheduler: NavidromePlaylistRetryScheduler = mockk(relaxed = true)
    private val repository: NavidromeRepository = account(ACCOUNT, "https://music.example|alice", "alice", api, legacyIds = true)

    private val otherServer = FakeSubsonicServer()
    private val otherApi = NavidromeApiService(otherServer.client).apply {
        setCredentials(NavidromeCredentials("https://other.example", "bob", "pw"), NavidromeAuthMethod.TOKEN)
    }
    private val otherRepository: NavidromeRepository =
        account(OTHER_ACCOUNT, "https://other.example|bob", "bob", otherApi, legacyIds = false)

    private fun account(
        id: String,
        key: String,
        user: String,
        api: NavidromeApiService,
        legacyIds: Boolean
    ): NavidromeRepository = mockk(relaxed = true) {
        every { accountId } returns id
        every { accountKey } returns NavidromeAccountKey(key)
        every { username } returns user
        every { this@mockk.legacyIds } returns legacyIds
        every { this@mockk.api } returns api
        every { isLoggedIn } returns true
    }

    private val accounts: NavidromeAccounts = mockk {
        val byId = mapOf(ACCOUNT to repository, OTHER_ACCOUNT to otherRepository)
        every { this@mockk.get(any<String>()) } answers { byId[firstArg<String>()] }
        every { legacyAccountId } returns ACCOUNT
        every { repositories } returns MutableStateFlow(listOf(repository, otherRepository))
        every { enabledRepositories } returns MutableStateFlow(listOf(repository, otherRepository))
        every { hasEnabledAccountFlow } returns MutableStateFlow(true)
        every { enabledSummaries } returns MutableStateFlow(emptyList())
    }
    private val navidromeDao: NavidromeDao = mockk(relaxed = true)
    private val musicDao: MusicDao = mockk()

    /** App playlists by id, standing in for the playlist store. */
    private val appPlaylists = linkedMapOf<String, Playlist>()
    private val movedIds = mutableMapOf<String, String>()
    private val playlistPreferences: PlaylistPreferencesRepository = mockk {
        coEvery { getPlaylistsOnce() } answers { appPlaylists.values.toList() }
        coEvery { getPlaylistsOnce(any()) } answers { firstArg<List<String>>().mapNotNull(appPlaylists::get) }
        coEvery { getPlaylistRowsOnce() } answers { appPlaylists.values.map { it.toEntity() } }
        editPlaylistsIn(appPlaylists)
        coEvery { deletePlaylist(any()) } answers { appPlaylists.remove(firstArg<String>()) }
        coEvery { currentPlaylistId(any()) } answers { movedIds[firstArg<String>()] ?: firstArg() }
        coEvery { rekeyPlaylist(any(), any(), any()) } answers {
            val moved = appPlaylists.remove(firstArg<String>())
            if (moved != null) {
                appPlaylists[secondArg()] = moved.copy(id = secondArg(), source = thirdArg())
                movedIds[firstArg()] = secondArg()
            }
            moved != null
        }
    }

    // Launched flushes never run: each test flushes explicitly, so the order is deterministic.
    private val idleAppScope = TestScope()

    private fun newWriteBack(appScope: CoroutineScope) = NavidromePlaylistWriteBack(
        navidromeDao = navidromeDao,
        musicDao = musicDao,
        playlistPreferencesRepository = playlistPreferences,
        accounts = accountsLoader(appScope) { accounts },
        store = store,
        retryScheduler = retryScheduler,
        appScope = appScope
    ).apply {
        onAccountSignedIn(ACCOUNT)
        onAccountSignedIn(OTHER_ACCOUNT)
    }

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
        server.on("getPlaylist", playlistReply("a"))
        server.on("updatePlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + listOf("navidrome_b", "navidrome_c")) }
        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)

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
        server.on("getPlaylist", playlistReply())
        server.on("updatePlaylist", ok())

        val notOnServer = edit("navidrome_playlist:p1") { it.copy(songIds = listOf("-9000000000042", "17")) }
        writeBack.flush(ACCOUNT)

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
        writeBack.flush(ACCOUNT)

        val request = server.requestsTo("updatePlaylist").single()
        assertThat(request.paramValues("songIndexToRemove")).containsExactly("1", "3").inOrder()
        assertThat(request.paramValues("songIdToAdd")).isEmpty()
    }

    @Test
    fun `removing one copy of a repeated song leaves the others on the server`() = runTest {
        serverPlaylist("p1", "navidrome_a", "navidrome_b", "navidrome_a", "navidrome_a")
        server.on("getPlaylist", playlistReply("a", "x", "b", "a", "a"))
        server.on("updatePlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = listOf("navidrome_a", "navidrome_b", "navidrome_a")) }
        writeBack.flush(ACCOUNT)

        assertThat(server.requestsTo("updatePlaylist").single().paramValues("songIndexToRemove")).hasSize(1)
        assertThat(server.requestsTo("createPlaylist")).isEmpty()
    }

    @Test
    fun `reordering rewrites the server list keeping duplicates and unknown songs`() = runTest {
        serverPlaylist("p1", "navidrome_a", "navidrome_b", "navidrome_c")
        server.on("getPlaylist", playlistReply("a", "b", "x", "c", "a"))
        server.on("createPlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = listOf("navidrome_c", "navidrome_a", "navidrome_b")) }
        assertThat(queued()).containsExactly(NavidromePlaylistOp.Reorder("p1", listOf("c", "a", "b")))
        writeBack.flush(ACCOUNT)

        val request = server.requestsTo("createPlaylist").single()
        assertThat(request.param("playlistId")).isEqualTo("p1")
        assertThat(request.param("name")).isNull()
        assertThat(request.paramValues("songId")).containsExactly("c", "a", "a", "b", "x").inOrder()
    }

    @Test
    fun `renaming sends the new name and keeps it in the cached playlist`() = runTest {
        serverPlaylist("p1", "navidrome_a", name = "Old")
        val cached = NavidromePlaylistEntity(ACCOUNT, "p1", "Old", null, "alice", null, 1, 0L, false, 0L)
        coEvery { navidromeDao.getPlaylistById(ACCOUNT, "p1") } returns cached
        server.on("updatePlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(name = "New") }
        writeBack.flush(ACCOUNT)

        val request = server.requestsTo("updatePlaylist").single()
        assertThat(request.param("name")).isEqualTo("New")
        assertThat(request.paramValues("songIdToAdd")).isEmpty()
        coVerify { navidromeDao.insertPlaylist(cached.copy(name = "New")) }
    }

    @Test
    fun `deleting sends deletePlaylist and keeps the playlist out of the next sync until sent`() = runTest {
        server.on("deletePlaylist", http(503), ok())

        assertThat(writeBack.enqueueDeletes(ACCOUNT, listOf("p1"))).containsExactly("p1")
        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.RETRY)
        assertThat(writeBack.pendingDeletes(ACCOUNT)).containsExactly("p1")

        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        assertThat(writeBack.pendingDeletes(ACCOUNT)).isEmpty()
        assertThat(server.requestsTo("deletePlaylist").map { it.param("id") }).containsExactly("p1", "p1")
        coVerify(exactly = 0) { repository.syncPlaylistSongs(any()) }
    }

    @Test
    fun `creating sends name and songs then moves the app playlist to the server id`() = runTest {
        val pendingId = writeBack.newPendingPlaylistId(ACCOUNT)
        appPlaylists[pendingId] = Playlist(
            id = pendingId, name = "Road trip", songIds = listOf("navidrome_a", "navidrome_b"),
            coverColorArgb = 7, source = "NAVIDROME"
        )
        server.on("getPlaylists", playlistsReply())
        server.on("createPlaylist", ok {
            put("playlist", JSONObject().put("id", "new-1").put("name", "Road trip").put("owner", "alice"))
        })

        writeBack.enqueueCreate(pendingId)
        writeBack.flush(ACCOUNT)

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
        server.on("getPlaylist", playlistReply("a"))
        server.on("updatePlaylist", http(503), ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + "navidrome_b") }
        edit("navidrome_playlist:p1") { it.copy(name = "Renamed") }

        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.RETRY)
        assertThat(queued()).hasSize(2)
        assertThat(writeBack.hasPendingChanges(ACCOUNT, "p1")).isTrue()
        coVerify(exactly = 0) { repository.syncPlaylistSongs(any()) }

        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        val sent = server.requestsTo("updatePlaylist")
        assertThat(sent).hasSize(3)
        assertThat(sent[1].paramValues("songIdToAdd")).containsExactly("b")
        assertThat(sent[2].param("name")).isEqualTo("Renamed")
        assertThat(store.ops.values.flatten()).isEmpty()
    }

    @Test
    fun `a refused change is dropped and the playlist reloaded from the server`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("getPlaylist", playlistReply("a"))
        server.on("updatePlaylist", failed(50, "Not owner"))

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + "navidrome_b") }

        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        assertThat(store.ops.values.flatten()).isEmpty()
        // Should this reload fail too, the next sync must not take the playlist for unchanged.
        verify { repository.markPlaylistOutdated("p1") }
        coVerify { repository.syncPlaylistSongs("p1") }
    }

    @Test
    fun `an edit is sent right away and a failure schedules a retry`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("getPlaylist", playlistReply("a"))
        server.on("updatePlaylist", http(503))
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sending = newWriteBack(appScope)

        edit("navidrome_playlist:p1", sending) { it.copy(songIds = it.songIds + "navidrome_b") }
        // The write-back also keeps following the accounts in this scope, so wait for the retry.
        verify(timeout = 5_000) { retryScheduler.scheduleRetry() }
        appScope.coroutineContext.job.cancel()

        assertThat(server.requestsTo("updatePlaylist")).hasSize(1)
        assertThat(queued()).hasSize(1)
    }

    @Test
    fun `read-only and foreign playlists can't be edited or deleted`() = runTest {
        serverPlaylist("smart", "navidrome_a")
        serverPlaylist("bobs", "navidrome_a")
        serverPlaylist("mine", "navidrome_a")
        writeBack.onServerPlaylistsSynced(
            ACCOUNT,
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
        assertThat(writeBack.enqueueDeletes(ACCOUNT, listOf("smart"))).isEmpty()
        assertThat(writeBack.deletePlaylists(listOf("navidrome_playlist:bobs")))
            .containsExactly("navidrome_playlist:bobs")

        assertThat(store.ops.values.flatten()).isEmpty()
        writeBack.flush(ACCOUNT)
        assertThat(server.requests).isEmpty()
        coVerify(exactly = 0) { repository.deletePlaylists(any()) }
    }

    @Test
    fun `queued changes belong to the account that made them`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + "navidrome_b") }

        assertThat(writeBack.hasPendingChanges(OTHER_ACCOUNT, "p1")).isFalse()
        assertThat(writeBack.flush(OTHER_ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        assertThat(otherServer.requests).isEmpty()
        assertThat(writeBack.hasPendingChanges(ACCOUNT, "p1")).isTrue()
    }

    @Test
    fun `a playlist of another account is edited on its own server with its own songs`() = runTest {
        val appId = "navidrome_playlist:$OTHER_ACCOUNT:p9"
        appPlaylists[appId] = Playlist(id = appId, name = "Theirs", songIds = emptyList(), source = "NAVIDROME")
        val theirs = mockk<SongEntity> {
            every { id } returns -42L
            every { contentUriString } returns "navidrome://$OTHER_ACCOUNT/song-9"
        }
        val ours = mockk<SongEntity> {
            every { id } returns -43L
            every { contentUriString } returns "navidrome://$ACCOUNT/song-1"
        }
        coEvery { musicDao.getSongsByIdsListSimple(any()) } returns listOf(theirs, ours)
        otherServer.on("getPlaylist", playlistReply())
        otherServer.on("updatePlaylist", ok())

        val notOnServer = edit(appId) { it.copy(songIds = listOf("-42", "-43")) }
        writeBack.flushAll()

        // The other account's song can't go into this server's playlist.
        assertThat(notOnServer).isEqualTo(1)
        assertThat(otherServer.requestsTo("updatePlaylist").single().paramValues("songIdToAdd")).containsExactly("song-9")
        assertThat(server.requests).isEmpty()
        coVerify { otherRepository.syncPlaylistSongs("p9") }
    }

    @Test
    fun `flush without playlist reload skips syncPlaylistSongs to avoid syncMutex re-entry`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("getPlaylist", playlistReply("a"))
        server.on("updatePlaylist", ok())
        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + "navidrome_b") }

        assertThat(writeBack.flush(ACCOUNT, reloadSyncedPlaylists = false))
            .isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)
        assertThat(server.requestsTo("updatePlaylist").single().paramValues("songIdToAdd")).containsExactly("b")
        coVerify(exactly = 0) { repository.syncPlaylistSongs(any()) }
    }

    @Test
    fun `account-scoped direct song ids match only their own non-legacy server`() = runTest {
        val appId = "navidrome_playlist:$OTHER_ACCOUNT:p9"
        appPlaylists[appId] = Playlist(id = appId, name = "Theirs", songIds = emptyList(), source = "NAVIDROME")
        otherServer.on("getPlaylist", playlistReply())
        otherServer.on("updatePlaylist", ok())

        val notOnServer = edit(appId) {
            it.copy(songIds = listOf("navidrome_$OTHER_ACCOUNT:song-9", "navidrome_$ACCOUNT:song-1", "navidrome_legacy"))
        }
        writeBack.flush(OTHER_ACCOUNT, reloadSyncedPlaylists = false)

        assertThat(notOnServer).isEqualTo(2)
        assertThat(otherServer.requestsTo("updatePlaylist").single().paramValues("songIdToAdd")).containsExactly("song-9")
    }

    @Test
    fun `songs whose lost answer left them on the server are not added again`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("getPlaylist", playlistReply("a", "b"))
        server.on("updatePlaylist", ok())

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + listOf("navidrome_b", "navidrome_c")) }
        writeBack.flush(ACCOUNT)

        assertThat(server.requestsTo("updatePlaylist").single().paramValues("songIdToAdd")).containsExactly("c")
    }

    private suspend fun pendingPlaylist(vararg appSongIds: String): String {
        val pendingId = writeBack.newPendingPlaylistId(ACCOUNT)
        appPlaylists[pendingId] =
            Playlist(id = pendingId, name = "Road trip", songIds = appSongIds.toList(), source = "NAVIDROME")
        writeBack.enqueueCreate(pendingId)
        return pendingId
    }

    private fun roadTrip(id: String) = JSONObject().put("id", id).put("name", "Road trip").put("owner", "alice")

    private fun playlistsReply(vararg ids: String) =
        ok { put("playlists", JSONObject().put("playlist", JSONArray(ids.map(::roadTrip)))) }

    @Test
    fun `a creation whose answer was lost takes over the playlist it left instead of a second one`() = runTest {
        // "old" was made on another device, with the same name and songs, and isn't known here yet.
        server.on("createPlaylist", http(503))
        server.on("getPlaylists", playlistsReply("old"), playlistsReply("old", "new-1"))
        server.on("getPlaylist", playlistReply("a"))
        server.on("updatePlaylist", ok())
        val pendingId = pendingPlaylist("navidrome_a")
        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.RETRY)

        // Edited here before the next attempt.
        edit(pendingId) { it.copy(songIds = it.songIds + "navidrome_b") }
        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)

        assertThat(server.requestsTo("createPlaylist")).hasSize(1)
        assertThat(appPlaylists.keys).containsExactly("navidrome_playlist:new-1")
        assertThat(appPlaylists.getValue("navidrome_playlist:new-1").songIds)
            .containsExactly("navidrome_a", "navidrome_b").inOrder()
        val added = server.requestsTo("updatePlaylist").single()
        assertThat(added.param("playlistId")).isEqualTo("new-1")
        assertThat(added.paramValues("songIdToAdd")).containsExactly("b")
    }

    @Test
    fun `a creation that never reached the server doesn't take over someone else's playlist`() = runTest {
        server.on("getPlaylists", playlistsReply("old"))
        server.on("getPlaylist", playlistReply())
        server.on("createPlaylist", http(503), ok { put("playlist", roadTrip("new-1")) })
        pendingPlaylist()

        writeBack.flush(ACCOUNT)
        writeBack.flush(ACCOUNT)

        assertThat(server.requestsTo("createPlaylist")).hasSize(2)
        assertThat(appPlaylists.keys).containsExactly("navidrome_playlist:new-1")
    }

    @Test
    fun `an answer read before an edit was sent doesn't overwrite it`() = runTest {
        serverPlaylist("p1", "navidrome_a")
        server.on("getPlaylist", playlistReply("a"))
        server.on("updatePlaylist", ok())
        val revision = writeBack.editRevision(ACCOUNT, "p1")

        edit("navidrome_playlist:p1") { it.copy(songIds = it.songIds + "navidrome_b") }
        writeBack.flush(ACCOUNT)
        assertThat(writeBack.hasPendingChanges(ACCOUNT, "p1")).isFalse()

        assertThat(writeBack.saveFromServer(ACCOUNT, "p1", revision) { error("Must not run") }).isFalse()
        val current = writeBack.editRevision(ACCOUNT, "p1")
        assertThat(writeBack.saveFromServer(ACCOUNT, "p1", current) { }).isTrue()
    }

    @Test
    fun `an edit and a deletion under the pending id reach the playlist created meanwhile`() = runTest {
        server.on("getPlaylists", playlistsReply())
        server.on("createPlaylist", ok { put("playlist", roadTrip("new-1")) })
        server.on("getPlaylist", playlistReply("a"))
        server.on("updatePlaylist", ok())
        val pendingId = pendingPlaylist("navidrome_a")
        writeBack.flush(ACCOUNT)

        // The open screen still knows the playlist by its old id.
        writeBack.trackEdits(listOf(pendingId)) {
            val id = playlistPreferences.currentPlaylistId(pendingId)
            appPlaylists[id] = appPlaylists.getValue(id).copy(songIds = listOf("navidrome_a", "navidrome_b"))
        }
        writeBack.flush(ACCOUNT)
        assertThat(server.requestsTo("updatePlaylist").single().paramValues("songIdToAdd")).containsExactly("b")

        assertThat(writeBack.deletePlaylists(listOf(pendingId))).isEmpty()
        coVerify { repository.deletePlaylists(listOf("new-1")) }
    }

    @Test
    fun `a refused creation leaves a local playlist and says so`() = runTest {
        server.on("getPlaylists", playlistsReply())
        server.on("createPlaylist", failed(50, "Not allowed to create playlists"))
        pendingPlaylist("navidrome_a")

        assertThat(writeBack.flush(ACCOUNT)).isEqualTo(NavidromePlaylistWriteBack.FlushResult.DONE)

        val kept = appPlaylists.values.single()
        assertThat(writeBack.isServerPlaylist(kept.id)).isFalse()
        assertThat(kept.source).isEqualTo("LOCAL")
        assertThat(kept.songIds).containsExactly("navidrome_a")
        assertThat(store.ops.values.flatten()).isEmpty()
        assertThat(writeBack.playlistsKeptLocally.first()).isEqualTo("Road trip")
    }

    private class InMemoryStore : NavidromePlaylistWriteBackStore {
        val ops = ConcurrentHashMap<String, List<NavidromePlaylistOp>>()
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

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
        const val OTHER_ACCOUNT = "fedcba9876543210"
    }
}
