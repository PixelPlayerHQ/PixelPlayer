package com.pixel.player.data.jellyfin.playlist

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.JellyfinDao
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.jellyfin.model.JellyfinCredentials
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp
import com.pixel.player.data.network.jellyfin.JellyfinApiService
import com.pixel.player.data.network.jellyfin.JellyfinDeviceId
import com.pixel.player.data.network.jellyfin.JellyfinHttpException
import com.pixel.player.data.network.jellyfin.JellyfinPlaylistEntry
import com.pixel.player.data.network.jellyfin.JellyfinPlaylistNotReplaceableException
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.editPlaylistsIn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.jupiter.api.Test
import java.io.IOException

class JellyfinPlaylistWriteBackTest {

    private val server = FakeJellyfinPlaylists()
    private val store = InMemoryStore()
    private val retryScheduler: JellyfinPlaylistRetryScheduler = mockk(relaxed = true)
    private val repository: JellyfinRepository = mockk(relaxed = true)
    private val jellyfinDao: JellyfinDao = mockk(relaxed = true)
    private val musicDao: MusicDao = mockk()

    /** App playlists by id, standing in for the playlist store. */
    private val appPlaylists = linkedMapOf<String, Playlist>()
    private val playlistPreferences: PlaylistPreferencesRepository = mockk {
        coEvery { getPlaylistsOnce() } answers { appPlaylists.values.toList() }
        coEvery { getPlaylistsOnce(any()) } answers { firstArg<List<String>>().mapNotNull { appPlaylists[it] } }
        coEvery { getPlaylistRowsOnce() } answers {
            appPlaylists.values.map { PlaylistEntity(id = it.id, name = it.name, source = it.source) }
        }
        editPlaylistsIn(appPlaylists)
        coEvery { deletePlaylist(any()) } answers { appPlaylists.remove(firstArg<String>()) }
        coEvery { currentPlaylistId(any()) } answers { firstArg() }
        coEvery { rekeyPlaylist(any(), any(), any()) } answers {
            val moved = appPlaylists.remove(firstArg<String>())
            if (moved != null) appPlaylists[secondArg()] = moved.copy(id = secondArg(), source = thirdArg())
            moved != null
        }
    }

    // Launched flushes never run: each test flushes explicitly, so the order is deterministic.
    private val writeBack = JellyfinPlaylistWriteBack(
        api = server.api,
        jellyfinDao = jellyfinDao,
        musicDao = musicDao,
        playlistPreferencesRepository = playlistPreferences,
        repository = { repository },
        store = store,
        retryScheduler = retryScheduler,
        appScope = TestScope()
    ).apply { onLoggedIn("user-1") }

    private fun jellyfinPlaylist(id: String, vararg songIds: String, name: String = "Mix") {
        appPlaylists["jellyfin_playlist:$id"] = Playlist(
            id = "jellyfin_playlist:$id",
            name = name,
            songIds = songIds.map { "jellyfin_search_$it" },
            source = "JELLYFIN"
        )
        server.playlists[id] = songIds.toMutableList()
    }

    /** A playlist made here that the server doesn't have yet. */
    private suspend fun pendingPlaylist(name: String, vararg songIds: String) {
        val id = writeBack.newPendingPlaylistId()
        appPlaylists[id] =
            Playlist(id = id, name = name, songIds = songIds.map { "jellyfin_search_$it" }, source = "JELLYFIN")
        writeBack.enqueueCreate(id)
    }

    private suspend fun edit(playlistId: String, change: (List<String>) -> List<String>): Int =
        writeBack.trackEdits(listOf("jellyfin_playlist:$playlistId")) {
            val playlist = appPlaylists.getValue("jellyfin_playlist:$playlistId")
            val songs = change(playlist.songIds.map { it.removePrefix("jellyfin_search_") })
            appPlaylists[playlist.id] = playlist.copy(songIds = songs.map { "jellyfin_search_$it" })
        }

    @Test
    fun `adds, removals and a new order reach the server playlist`() = runTest {
        jellyfinPlaylist("p1", "a", "b", "c")

        edit("p1") { listOf("c", "d", "a") }
        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.DONE)

        assertThat(server.playlists.getValue("p1")).containsExactly("c", "d", "a").inOrder()
        assertThat(store.ops.values.flatten()).isEmpty()
        coVerify { repository.syncPlaylistSongs("p1") }
    }

    @Test
    fun `dragging one song costs one move`() = runTest {
        jellyfinPlaylist("p1", "a", "b", "c", "d", "e")

        edit("p1") { listOf("b", "c", "d", "e", "a") }
        writeBack.flush()

        assertThat(server.playlists.getValue("p1")).containsExactly("b", "c", "d", "e", "a").inOrder()
        assertThat(server.moves).isEqualTo(1)
    }

    @Test
    fun `removing a song removes every copy the server has`() = runTest {
        jellyfinPlaylist("p1", "a", "b", "c")
        server.playlists.getValue("p1").add(1, "b")

        edit("p1") { it - "b" }
        writeBack.flush()

        assertThat(server.playlists.getValue("p1")).containsExactly("a", "c").inOrder()
    }

    @Test
    fun `removing one copy of a repeated song leaves the others on the server`() = runTest {
        jellyfinPlaylist("p1", "a", "b", "a", "c", "a")

        edit("p1") { listOf("a", "b", "c", "a") }
        writeBack.flush()

        assertThat(server.playlists.getValue("p1")).containsExactly("a", "b", "c", "a").inOrder()
    }

    @Test
    fun `one copy is removed or moved on a server whose copies share an entry id`() = runTest {
        server.entryIdsAreSongIds = true
        jellyfinPlaylist("p1", "a", "x", "b", "x")

        edit("p1") { listOf("x", "a", "x", "b") }
        writeBack.flush()
        assertThat(server.playlists.getValue("p1")).containsExactly("x", "a", "x", "b").inOrder()

        edit("p1") { listOf("x", "a", "b") }
        writeBack.flush()
        assertThat(server.playlists.getValue("p1")).containsExactly("x", "a", "b").inOrder()
    }

    @Test
    fun `a change the server could only make by losing songs is given up`() = runTest {
        server.entryIdsAreSongIds = true
        jellyfinPlaylist("p1", "a", "x", "b", "x")
        server.failure = JellyfinPlaylistNotReplaceableException("adds each song only once")

        edit("p1") { listOf("x", "a", "x", "b") }

        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.DONE)
        assertThat(store.ops.values.flatten()).isEmpty()
        assertThat(writeBack.canEdit("jellyfin_playlist:p1")).isTrue()
        coVerify { repository.syncPlaylistSongs("p1") }
    }

    @Test
    fun `the server's songs don't replace an edit that still waits to be sent`() = runTest {
        jellyfinPlaylist("p1", "a")
        edit("p1") { it + "b" }

        writeBack.saveFromServer("p1") { error("Must not run") }

        writeBack.flush()
        var isSaved = false
        writeBack.saveFromServer("p1") { isSaved = true }
        assertThat(isSaved).isTrue()
    }

    @Test
    fun `library songs resolve through their content uri and local songs are taken back out`() = runTest {
        jellyfinPlaylist("p1")
        val librarySong = mockk<SongEntity> {
            every { id } returns -12_000_000_000_042L
            every { contentUriString } returns "jellyfin://abc"
        }
        coEvery { musicDao.getSongsByIdsListSimple(listOf(-12_000_000_000_042L)) } returns listOf(librarySong)

        val notOnServer = writeBack.trackEdits(listOf("jellyfin_playlist:p1")) {
            appPlaylists["jellyfin_playlist:p1"] =
                appPlaylists.getValue("jellyfin_playlist:p1").copy(songIds = listOf("-12000000000042", "17"))
        }
        writeBack.flush()

        // "17" is a MediaStore song: it can't be in a Jellyfin playlist.
        assertThat(notOnServer).isEqualTo(1)
        assertThat(appPlaylists.getValue("jellyfin_playlist:p1").songIds).containsExactly("-12000000000042")
        assertThat(server.playlists.getValue("p1")).containsExactly("abc")
    }

    @Test
    fun `an unreachable server keeps the change queued for a retry`() = runTest {
        jellyfinPlaylist("p1", "a")
        server.failure = IOException("offline")

        edit("p1") { it + "b" }

        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.RETRY)
        assertThat(store.ops.values.single()).containsExactly(NavidromePlaylistOp.AddSongs("p1", listOf("b")))
        assertThat(writeBack.hasPendingChanges("p1")).isTrue()

        server.failure = null
        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.DONE)
        assertThat(server.playlists.getValue("p1")).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `a playlist the server refuses to change becomes read-only and its queue is dropped`() = runTest {
        jellyfinPlaylist("p1", "a")
        edit("p1") { it + "b" }
        edit("p1") { listOf("b", "a") }
        server.failure = JellyfinHttpException(403, "Forbidden")

        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.DONE)

        assertThat(store.ops.values.flatten()).isEmpty()
        assertThat(writeBack.canEdit("jellyfin_playlist:p1")).isFalse()
        assertThat(writeBack.readOnlyPlaylistIds.value).containsExactly("jellyfin_playlist:p1")
        // The app copy goes back to what the server has.
        coVerify { repository.syncPlaylistSongs("p1") }
        assertThat(writeBack.enqueueDeletes(listOf("p1"))).isEmpty()
        assertThat(writeBack.deletePlaylists(listOf("jellyfin_playlist:p1"))).containsExactly("jellyfin_playlist:p1")
    }

    @Test
    fun `a refused deletion brings the playlist back`() = runTest {
        jellyfinPlaylist("p1", "a")
        writeBack.enqueueDeletes(listOf("p1"))
        assertThat(writeBack.pendingDeletes()).containsExactly("p1")
        server.failure = JellyfinHttpException(403, "Forbidden")

        writeBack.flush()

        assertThat(writeBack.pendingDeletes()).isEmpty()
        coVerify { repository.syncPlaylists() }
        coVerify { repository.syncPlaylistSongs("p1") }
        // Someone it is shared with may edit a playlist without being allowed to delete it.
        assertThat(writeBack.canEdit("jellyfin_playlist:p1")).isTrue()
    }

    @Test
    fun `a playlist already gone from the server counts as deleted`() = runTest {
        writeBack.enqueueDeletes(listOf("gone"))

        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.DONE)

        assertThat(writeBack.pendingDeletes()).isEmpty()
        coVerify(exactly = 0) { repository.syncPlaylists() }
    }

    @Test
    fun `a playlist created here is created on the server and keyed to its server id`() = runTest {
        val pendingId = writeBack.newPendingPlaylistId()
        appPlaylists[pendingId] = Playlist(
            id = pendingId,
            name = "Road trip",
            songIds = listOf("jellyfin_search_a", "jellyfin_search_b"),
            source = "JELLYFIN"
        )
        writeBack.enqueueCreate(pendingId)

        writeBack.flush()

        val createdId = server.createdIds.single()
        assertThat(server.playlists.getValue(createdId)).containsExactly("a", "b").inOrder()
        assertThat(appPlaylists.keys).containsExactly("jellyfin_playlist:$createdId")
        assertThat(appPlaylists.getValue("jellyfin_playlist:$createdId").name).isEqualTo("Road trip")
    }

    @Test
    fun `a creation whose answer was lost takes over the playlist it left instead of a second one`() = runTest {
        // A playlist of the same name with the same songs that was there before.
        jellyfinPlaylist("old", "a", name = "Road trip")
        server.names["old"] = "Road trip"
        pendingPlaylist("Road trip", "a")

        server.losesCreateAnswers = true
        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.RETRY)
        server.losesCreateAnswers = false
        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.DONE)

        val createdId = server.createdIds.single()
        assertThat(appPlaylists.keys).containsExactly("jellyfin_playlist:old", "jellyfin_playlist:$createdId")
    }

    @Test
    fun `a creation that never arrived doesn't take over a playlist made on another device`() = runTest {
        // Not synced yet, so only the server knows it.
        server.playlists["theirs"] = mutableListOf()
        pendingPlaylist("Mix")

        server.failure = IOException("offline")
        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.RETRY)
        server.failure = null
        writeBack.flush()

        assertThat(appPlaylists.keys).containsExactly("jellyfin_playlist:${server.createdIds.single()}")
    }

    @Test
    fun `a song added while the server creates the playlist gets there after an interruption`() = runTest {
        pendingPlaylist("Mix", "a")
        coEvery { playlistPreferences.rekeyPlaylist(any(), any(), any()) } answers {
            val moved = appPlaylists.remove(firstArg<String>())
            if (moved != null) {
                // "b" was added after the request went out.
                appPlaylists[secondArg()] = moved.copy(id = secondArg(), songIds = moved.songIds + "jellyfin_search_b")
            }
            moved != null
        }
        // The process ends once the playlist has its server id.
        var interrupted = false
        coEvery { jellyfinDao.insertPlaylist(any()) } answers {
            if (!interrupted) {
                interrupted = true
                throw CancellationException("process ends")
            }
        }

        assertThat(runCatching { writeBack.flush() }.exceptionOrNull()).isInstanceOf(CancellationException::class.java)
        val createdId = server.createdIds.single()
        assertThat(writeBack.hasPendingChanges(createdId)).isTrue()

        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.DONE)

        assertThat(server.createdIds).containsExactly(createdId)
        assertThat(server.playlists.getValue(createdId)).containsExactly("a", "b").inOrder()
        assertThat(store.ops.values.flatten()).isEmpty()
    }

    @Test
    fun `songs whose lost answer left them on the server are not added again`() = runTest {
        jellyfinPlaylist("p1", "a")
        edit("p1") { it + listOf("b", "c") }
        server.playlists.getValue("p1").add("b")

        writeBack.flush()

        assertThat(server.playlists.getValue("p1")).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `a refused create converts the pending playlist to local instead of leaving a zombie`() = runTest {
        val pendingId = writeBack.newPendingPlaylistId()
        appPlaylists[pendingId] = Playlist(
            id = pendingId,
            name = "Shared Attempt",
            songIds = listOf("jellyfin_search_a"),
            source = "JELLYFIN"
        )
        writeBack.enqueueCreate(pendingId)
        server.failure = JellyfinHttpException(403, "Forbidden")

        assertThat(writeBack.flush()).isEqualTo(JellyfinPlaylistWriteBack.FlushResult.DONE)

        assertThat(store.ops.values.flatten()).isEmpty()
        assertThat(appPlaylists).doesNotContainKey(pendingId)
        val converted = appPlaylists.values.single()
        assertThat(converted.id.startsWith(JellyfinPlaylistWriteBack.APP_PLAYLIST_PREFIX)).isFalse()
        assertThat(converted.source).isEqualTo("LOCAL")
        assertThat(converted.name).isEqualTo("Shared Attempt")
        assertThat(converted.songIds).containsExactly("jellyfin_search_a")
    }

    @Test
    fun `playlist api endpoints fail cleanly without NPE when credentials lack userId`() = runTest {
        val api = JellyfinApiService({ OkHttpClient() }, JellyfinDeviceId { "test-device" }).apply {
            setCredentials(
                JellyfinCredentials(
                    serverUrl = "https://jellyfin.example",
                    username = "alice",
                    password = "pw",
                    accessToken = "tok",
                    userId = null
                )
            )
        }

        assertThat(api.getPlaylistEntries("p1").isFailure).isTrue()
        assertThat(api.createPlaylist("Mix", listOf("a")).isFailure).isTrue()
        assertThat(api.renamePlaylist("p1", "Renamed").isFailure).isTrue()
        assertThat(api.addToPlaylist("p1", listOf("a")).isFailure).isTrue()
    }

    @Test
    fun `logging out forgets queued changes and playlists that never reached the server`() = runTest {
        jellyfinPlaylist("p1", "a")
        val pendingId = writeBack.newPendingPlaylistId()
        appPlaylists[pendingId] = Playlist(id = pendingId, name = "Draft", songIds = emptyList(), source = "JELLYFIN")
        writeBack.enqueueCreate(pendingId)
        edit("p1") { it + "b" }

        writeBack.onLoggedOut()

        assertThat(store.ops.values.flatten()).isEmpty()
        assertThat(appPlaylists.keys).containsExactly("jellyfin_playlist:p1")
        assertThat(writeBack.isAvailable.value).isFalse()
    }

    @Test
    fun `moves turn any order into the wanted one`() {
        val current = listOf("a", "b", "c", "d", "e", "b")
        val orders = listOf(
            listOf("e", "d", "c", "b", "a"),
            listOf("b", "a", "c", "d", "e"),
            listOf("a", "c", "d", "e", "b"),
            listOf("c", "a", "e", "b", "d")
        )
        orders.forEach { wanted ->
            val entries = current.mapIndexed { index, item -> JellyfinPlaylistEntry("entry-$index", item) }
            val working = entries.toMutableList()
            jellyfinPlaylistMoves(entries, wanted).forEach { (entryId, newIndex) ->
                val entry = working.single { it.entryId == entryId }
                working.remove(entry)
                working.add(newIndex, entry)
            }
            // The server's second "b" follows its first copy.
            val expected = wanted.flatMap { item -> List(current.count { it == item }) { item } }
            assertThat(working.map { it.itemId }).isEqualTo(expected)
        }
        val unchanged = current.mapIndexed { index, item -> JellyfinPlaylistEntry("entry-$index", item) }
        assertThat(jellyfinPlaylistMoves(unchanged, listOf("a", "b", "c", "d", "e"))).hasSize(1)
        assertThat(jellyfinPlaylistMoves(unchanged.take(5), listOf("a", "b", "c", "d", "e"))).isEmpty()
    }

    /** A Jellyfin server's playlists, kept as item id lists, behind a mocked [JellyfinApiService]. */
    private class FakeJellyfinPlaylists {
        val playlists = linkedMapOf<String, MutableList<String>>()
        val names = HashMap<String, String>()
        val createdIds = mutableListOf<String>()
        var moves = 0

        /** Creates playlists as asked, but the connection breaks before the answer. */
        var losesCreateAnswers = false

        /** As since Jellyfin 10.10: a change to an entry hits every copy of its song. */
        var entryIdsAreSongIds = false

        /** When set, every write fails with it. */
        var failure: Throwable? = null

        // Entry ids stay with their entry while it moves, as on a real server.
        private val entryIds = HashMap<String, MutableList<String>>()
        private var nextEntry = 0

        private fun entries(playlistId: String): MutableList<String> {
            val items = playlists[playlistId] ?: throw JellyfinHttpException(404, "Not Found")
            if (entryIdsAreSongIds) return items.toMutableList()
            val ids = entryIds.getOrPut(playlistId) { mutableListOf() }
            while (ids.size < items.size) ids += "e${nextEntry++}"
            return ids
        }

        private inline fun <T> write(block: () -> T): Result<T> {
            failure?.let { return Result.failure(it) }
            return runCatching(block)
        }

        val api: JellyfinApiService = mockk {
            coEvery { getPlaylistEntries(any()) } answers {
                val id = firstArg<String>()
                runCatching {
                    val ids = entries(id)
                    playlists.getValue(id).mapIndexed { index, item -> JellyfinPlaylistEntry(ids[index], item) }
                }
            }
            coEvery { addToPlaylist(any(), any()) } answers {
                write {
                    val id = firstArg<String>()
                    entries(id)
                    playlists.getValue(id).addAll(secondArg())
                    entries(id)
                    Unit
                }
            }
            coEvery { removeFromPlaylist(any(), any()) } answers {
                write {
                    val id = firstArg<String>()
                    val remove = secondArg<List<String>>().toSet()
                    val ids = entries(id)
                    val items = playlists.getValue(id)
                    for (index in ids.indices.reversed()) {
                        if (ids[index] in remove) {
                            ids.removeAt(index)
                            items.removeAt(index)
                        }
                    }
                }
            }
            coEvery { movePlaylistItem(any(), any(), any()) } answers {
                write {
                    val id = firstArg<String>()
                    val ids = entries(id)
                    val items = playlists.getValue(id)
                    val from = ids.indexOf(secondArg<String>())
                    val to = thirdArg<Int>()
                    ids.add(to, ids.removeAt(from))
                    items.add(to, items.removeAt(from))
                    moves++
                    Unit
                }
            }
            coEvery { replacePlaylistItems(any(), any(), any()) } answers {
                write { playlists[firstArg()] = thirdArg<List<String>>().toMutableList() }
            }
            coEvery { renamePlaylist(any(), any()) } answers { write { } }
            coEvery { deleteItem(any()) } answers {
                write {
                    if (playlists.remove(firstArg()) == null) throw JellyfinHttpException(404, "Not Found")
                }
            }
            coEvery { createPlaylist(any(), any()) } answers {
                write {
                    val id = "new${createdIds.size}"
                    createdIds += id
                    names[id] = firstArg()
                    playlists[id] = secondArg<List<String>>().toMutableList()
                    if (losesCreateAnswers) throw IOException("connection reset")
                    id
                }
            }
            coEvery { getPlaylists() } answers {
                Result.success(playlists.keys.map { JSONObject().put("Id", it).put("Name", names[it] ?: "Mix") })
            }
        }
    }

    private class InMemoryStore : JellyfinPlaylistWriteBackStore {
        val ops = mutableMapOf<String, List<NavidromePlaylistOp>>()
        private val readOnly = mutableMapOf<String, Set<String>>()

        override fun ops(account: String): List<NavidromePlaylistOp> = ops[account].orEmpty()
        override suspend fun setOps(account: String, ops: List<NavidromePlaylistOp>) {
            this.ops[account] = ops
        }

        override fun readOnlyPlaylistIds(account: String): Set<String> = readOnly[account].orEmpty()
        override fun setReadOnlyPlaylistIds(account: String, ids: Set<String>) {
            readOnly[account] = ids
        }

        override fun clear(account: String) {
            ops.remove(account)
            readOnly.remove(account)
        }
    }
}
