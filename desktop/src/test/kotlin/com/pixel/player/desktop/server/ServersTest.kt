package com.pixel.player.desktop.server

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.desktop.engine.NativeAudioEngine
import com.pixel.player.desktop.engine.TestAudio
import com.pixel.player.desktop.library.FakeProbe
import com.pixel.player.desktop.library.LibraryImpl
import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.library.SystemFolderWatcher
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.library.song
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.PlayerImpl
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import kotlin.io.path.createDirectories
import kotlin.io.path.readBytes
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

/** The library with servers beside its folders, from the network to the index, against servers on this machine. */
class ServersTest {
    @TempDir
    lateinit var temp: Path

    private class MemorySecrets : Secrets {
        val all = ConcurrentHashMap<String, String>()
        /** The keychain may ask a person first. */
        @Volatile var answer = CountDownLatch(0)
        override fun load(account: String): String? {
            answer.await()
            return all[account]
        }
        override fun store(account: String, label: String, secret: String) = true.also { all[account] = secret }
        override fun remove(account: String) {
            all.remove(account)
        }
    }

    private val secrets = MemorySecrets()
    private val subsonic = FakeSubsonicServer()
    private val jellyfin = FakeJellyfinServer()
    private val both = listOf(ServerKind.Subsonic to subsonic, ServerKind.Jellyfin to jellyfin)

    @AfterEach
    fun close() {
        subsonic.close()
        jellyfin.close()
    }

    private fun open(name: String = "data", dispatcher: CoroutineDispatcher = Dispatchers.Default) =
        LibraryImpl(temp.resolve(name), FakeProbe(), SystemFolderWatcher, settleTime = 50.milliseconds, SystemHttp, secrets, reconnectTime = 300.milliseconds, dispatcher)

    /** Runs [action] after each possible number of steps of the start, the rest of which comes later. */
    private suspend fun duringStart(action: suspend (LibraryImpl) -> Unit, check: suspend (LibraryImpl) -> Unit) {
        for (steps in 0..MAX_START_STEPS) {
            val dispatcher = HeldDispatcher()
            open("start$steps", dispatcher).use { library ->
                val isStarting = (1..steps).all { dispatcher.step() }
                coroutineScope {
                    val acting = launch(Dispatchers.IO) { action(library) }
                    // It may have to wait for the start.
                    withTimeoutOrNull(60.milliseconds) { acting.join() }
                    dispatcher.release()
                }
                try {
                    check(library)
                } catch (e: Throwable) {
                    throw AssertionError("After $steps steps of the start", e)
                }
                if (!isStarting) return
            }
        }
    }

    private fun login(kind: ServerKind, server: FakeMusicServer) =
        ServerLogin(kind, server.url, FakeMusicServer.USER, FakeMusicServer.PASSWORD)

    private suspend fun LibraryImpl.add(kind: ServerKind, server: FakeMusicServer): Long {
        servers.add(servers.test(login(kind, server)))
        return servers.state.value.all.last().server.id.also { await(it) }
    }

    /** Until nothing is being read of the server. */
    private suspend fun LibraryImpl.await(id: Long, condition: (ServerStatus) -> Boolean = { it.syncedAtMs > 0 }): ServerStatus =
        withTimeout(20.seconds) { servers.state.first { state -> state[id]?.let { it.sync == null && condition(it) } == true }[id]!! }

    private suspend fun LibraryImpl.syncAgain(id: Long, condition: (ServerStatus) -> Boolean = { true }): ServerStatus {
        val before = servers.state.value[id]!!.syncedAtMs
        delay(2)
        servers.sync(id)
        return await(id) { (it.syncedAtMs > before || it.problem != null) && condition(it) }
    }

    /** Also when the server does not list everything. */
    private suspend fun LibraryImpl.syncOnce(id: Long): ServerStatus {
        subsonic.lastScan = Instant.now().toString()
        servers.sync(id)
        serversImpl.awaitSync(id)
        return servers.state.value[id]!!
    }

    private suspend fun eventually(what: String, condition: suspend () -> Boolean) {
        withTimeout(20.seconds) { while (!condition()) delay(20) }
        assertWithMessage(what).that(condition()).isTrue()
    }

    private fun List<Track>.titles() = map { it.title }

    @Test
    fun `songs of a server are a library of their own beside the files`() = runBlocking<Unit> {
        temp.resolve("music").createDirectories().song("a.flac", "title" to "On this Mac", "artist" to "Me")
        open().use { library ->
            library.addFolder(temp.resolve("music").toString())
            withTimeout(20.seconds) { library.state.first { it.trackCount == 1 } }
            val own = library.tracks().single()
            library.playlists.create("Mine", listOf(own))

            for ((kind, server) in both) {
                server.fill(23)
                server.favorites += "s4"
                server.playlists["Road"] = listOf("s3", "s0", "s3")
                val id = library.add(kind, server)
                val state = library.state.first { it.source == id && it.trackCount == 23 }
                val tracks = library.tracks()
                assertWithMessage("$kind").that(tracks).hasSize(23)
                assertThat(tracks.all { it.serverId == id && it.hasCover }).isTrue()
                assertThat(library.tracks(filter = TrackFilter.Favorites).titles()).containsExactly("Song s4")
                assertThat(state.favorites).contains(tracks.first { it.title == "Song s4" }.id)
                assertThat(library.albums().map { it.title to it.trackCount }).containsExactly("Album 0" to 10, "Album 1" to 10, "Album 2" to 3).inOrder()
                assertThat(library.artists().map { it.name to it.trackCount }).containsExactly("Artist" to 23)
                val playlist = library.playlists.state.value.all.single()
                assertThat(playlist.name to playlist.isFromServer).isEqualTo("Road" to true)
                assertThat(library.playlists.entries(playlist.id).map { it.track.title }).containsExactly("Song s3", "Song s0", "Song s3").inOrder()
                assertThat(library.playlists.tracks(SmartList.RecentlyAdded)).hasSize(23)
                var folder = library.folder(null)
                while (folder.tracks.isEmpty()) folder = library.folder(folder.folders.first().path)
                assertThat(folder.tracks.map { it.album }.distinct()).containsExactly("Album 0")
            }

            library.servers.select(0)
            library.state.first { it.source == 0L }
            assertThat(library.tracks().titles()).containsExactly("On this Mac")
            withTimeout(20.seconds) { library.playlists.state.first { it.all.singleOrNull()?.name == "Mine" } }
            // A scan of the folders leaves the servers alone.
            library.rescan()
            delay(300)
            library.servers.select(1)
            library.state.first { it.source == 1L }
            assertThat(library.tracks()).hasSize(23)
        }
    }

    @Test
    fun `reading again finds what is new, changed and gone`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(12)
                val id = library.add(kind, server)
                val before = library.tracks().associate { it.title to it.id }
                server.songs += FakeSong("new", savedAt = Instant.now().epochSecond)
                server.songs.removeIf { it.id == "s5" }
                server.songs.replaceAll { if (it.id == "s1") it.copy(title = "Retagged", savedAt = Instant.now().epochSecond) else it }
                server.playlists["Later"] = listOf("new")
                subsonic.lastScan = Instant.now().toString()
                library.syncAgain(id)
                val after = library.tracks().associate { it.title to it.id }
                assertWithMessage("$kind").that(after.keys - before.keys).containsExactly("Song new", "Retagged")
                assertWithMessage("$kind").that(before.keys - after.keys).containsExactly("Song s5", "Song s1")
                assertThat(after["Retagged"]).isEqualTo(before["Song s1"])
                assertThat(library.playlists.state.value.all.map { it.name }).containsExactly("Later")

                // Nothing happened since, so Subsonic does not even list its songs.
                subsonic.endpoints.clear()
                server.playlists.clear()
                library.syncAgain(id)
                assertThat(subsonic.endpoints).doesNotContainKey("search3")
                assertThat(library.playlists.state.value.all).isEmpty()
                assertThat(library.tracks()).hasSize(12)
            }
        }
    }

    @Test
    fun `what was read stays when a server fails in the middle`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(1_200)
                server.failsAfter = 500
                library.servers.add(library.servers.test(login(kind, server)))
                val id = library.servers.state.value.all.last().server.id
                val failed = library.await(id) { it.problem != null }
                assertThat(failed.problem).isEqualTo(ServerProblem.Failed(500))
                assertThat(failed.songCount).isEqualTo(500)
                server.failsAfter = Int.MAX_VALUE
                assertThat(library.syncAgain(id) { it.problem == null }.songCount).isEqualTo(1_200)
                // An empty answer is rather a disk that is not there.
                server.songs.clear()
                assertThat(library.syncOnce(id).songCount).isEqualTo(1_200)
            }
        }
    }

    @Test
    fun `nothing goes unless the server has listed everything`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(1_200)
                server.files["s700.flac"] = ByteArray(1_000)
                server.favorites += listOf("s1", "s700")
                server.playlists["Road"] = listOf("s1", "s700")
                server.playlists["Work"] = listOf("s2")
                val id = library.add(kind, server)
                library.servers.download(library.tracks().filter { it.title == "Song s700" })
                withTimeout(20.seconds) { library.servers.files.first { it.downloaded.isNotEmpty() } }
                val before = library.servers.state.value[id]!!

                suspend fun isAllThere(): Boolean = library.tracks().size == 1_200 && library.servers.files.value.downloaded.size == 1 &&
                    library.tracks(filter = TrackFilter.Favorites).titles().containsAll(listOf("Song s1", "Song s700")) &&
                    library.playlists.state.value.all.associate { it.name to it.trackCount }.let { it["Road"] == 2 && it["Work"] == 1 }
                assertWithMessage("$kind").that(isAllThere()).isTrue()

                // Half of its disk is away, and what it says about the rest is no better.
                server.listsUpTo = 500
                jellyfin.tellsTotals = false
                server.favorites -= "s700"
                server.playlists["Road"] = listOf("s1")
                server.playlists -= "Work"
                // What is new still comes.
                server.favorites += "s2"
                server.playlists["New"] = listOf("s2")
                val after = library.syncOnce(id)
                assertWithMessage("$kind").that(isAllThere()).isTrue()
                assertThat(library.tracks(filter = TrackFilter.Favorites)).hasSize(3)
                assertThat(library.playlists.state.value.all.map { it.name }).contains("New")
                assertWithMessage("it is read again soon").that(after.syncedAtMs).isEqualTo(before.syncedAtMs)

                server.songs.removeIf { it.id == "s700" }
                server.listsUpTo = Int.MAX_VALUE
                jellyfin.tellsTotals = true
                library.syncOnce(id)
                assertThat(library.tracks()).hasSize(1_199)
                assertThat(library.tracks(filter = TrackFilter.Favorites).titles()).containsExactly("Song s1", "Song s2")
                assertThat(library.playlists.state.value.all.associate { it.name to it.trackCount }).containsExactly("Road", 1, "New", 1)
                assertThat(library.servers.files.value.downloaded).isEmpty()
            }
        }
    }

    @Test
    fun `favorites and plays reach the server, if need be later`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(5)
                server.favorites += "s0"
                val id = library.add(kind, server)
                val tracks = library.tracks()
                library.setFavorite(tracks[1].id, true)
                eventually("$kind hears of it") { "s1" in server.favorites }

                server.status = 503
                library.setFavorite(tracks[0].id, false)
                library.setFavorite(tracks[2].id, true)
                library.serversImpl.countPlay(tracks[3], isReported = false)
                library.await(id) { it.problem != null }
                server.status = null
                server.favorites += "s4"
                library.syncAgain(id) { it.problem == null }
                assertWithMessage("$kind").that(server.favorites).containsExactly("s1", "s2", "s4")
                assertThat(server.reports.single()).contains("s3")
                assertThat(library.tracks(filter = TrackFilter.Favorites).titles()).containsExactly("Song s1", "Song s2", "Song s4")
            }
        }
    }

    @Test
    fun `a heart waits until the server has really taken it`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(3)
                val id = library.add(kind, server)
                val tracks = library.tracks()
                // Too many requests, something in between that answers everything, and a server that is not well.
                for ((index, status) in listOf(429, 200, 404).withIndex()) {
                    server.requests.clear()
                    server.status = status
                    library.setFavorite(tracks[index].id, true)
                    eventually("$kind is asked") { server.count("avorite") + server.count("star") > 0 }
                    delay(if (kind == ServerKind.Subsonic && status == 429) 2_500 else 200)
                    server.status = null
                    if (status == 429) eventually("$kind hears it later") { "s0" in server.favorites } else library.syncOnce(id)
                    assertWithMessage("$kind after $status").that(server.favorites).contains("s$index")
                    assertThat(library.tracks(filter = TrackFilter.Favorites)).hasSize(index + 1)
                }

                // One that the server does not know is no reason to wait for ever.
                val gone = server.songs.removeFirst()
                library.setFavorite(tracks.first { it.title == gone.title }.id, false)
                library.setFavorite(tracks.first { it.title == "Song s2" }.id, false)
                eventually("$kind hears the next one") { "s2" !in server.favorites }
                library.syncOnce(id)
                assertThat(library.tracks(filter = TrackFilter.Favorites).titles()).containsExactly("Song s1")
            }
        }
    }

    @Test
    fun `a server that comes back is found without being asked for`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(2)
                val id = library.add(kind, server)
                server.status = 503
                library.setFavorite(library.tracks()[0].id, true)
                library.await(id) { it.problem != null }
                server.fill(4)
                server.status = null
                library.await(id) { it.problem == null && it.songCount == 4 }
                assertThat(server.favorites).containsExactly("s0")
            }
        }
    }

    @Test
    fun `a server asks to sign in again and goes on from there`() = runBlocking<Unit> {
        open().use { library ->
            jellyfin.fill(3)
            val id = library.add(ServerKind.Jellyfin, jellyfin)
            jellyfin.tokens.clear()
            assertThat(library.syncAgain(id) { it.problem != null }.problem).isEqualTo(ServerProblem.WrongLogin)
            assertThat(library.tracks()).hasSize(3)

            assertThrows<ServerException> { runBlocking { library.servers.test(ServerLogin(ServerKind.Jellyfin, jellyfin.url, "ann", "wrong")) } }
            library.servers.change(id, library.servers.test(login(ServerKind.Jellyfin, jellyfin), replacing = id))
            assertThat(library.await(id) { it.problem == null }.server.id).isEqualTo(id)
            assertThat(secrets.all.values).containsExactly(jellyfin.tokens.single())
        }
    }

    @Test
    fun `no song is lost wherever in the reading a login expires`() = runBlocking<Unit> {
        open().use { library ->
            jellyfin.fill(1_200)
            jellyfin.playlists["Road"] = listOf("s1")
            val id = library.add(ServerKind.Jellyfin, jellyfin)
            val first = library.servers.state.value[id]!!.syncedAtMs
            var requests = 0
            do {
                // Only a look at everything finds what is gone, and only that removes songs.
                jellyfin.songs.removeLast()
                jellyfin.tokens.clear()
                jellyfin.requestsLeft.set(requests)
                library.servers.change(id, library.servers.test(login(ServerKind.Jellyfin, jellyfin), replacing = id))
                val status = library.await(id) { it.problem != null || it.syncedAtMs > first }
                assertWithMessage("after $requests requests").that(library.tracks().titles()).containsAtLeastElementsIn(jellyfin.songs.map { it.title })
                requests++
            } while (status.problem == ServerProblem.WrongLogin)
            assertThat(requests).isGreaterThan(5)
            assertThat(library.tracks()).hasSize(jellyfin.songs.size)
        }
    }

    @Test
    fun `another account gets nothing of the one before`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(5)
                server.files["s3.flac"] = ByteArray(1_000)
                server.users += "bob"
                val id = library.add(kind, server)
                library.servers.rename(id, "Living room")
                library.servers.download(library.tracks().filter { it.title == "Song s3" })
                withTimeout(20.seconds) { library.servers.files.first { it.downloaded.isNotEmpty() } }
                library.servers.setOffline(id, true)
                library.setFavorite(library.tracks().first { it.title == "Song s1" }.id, true)

                if (kind == ServerKind.Jellyfin) jellyfin.userId = "u2"
                val bob = library.servers.test(ServerLogin(kind, server.url, "bob", FakeMusicServer.PASSWORD), replacing = id)
                // First it only tells what would be gone.
                assertThat(library.servers.change(id, bob)).isEqualTo(ServerLoss(downloads = 1, bytes = 1_000, favorites = 1))
                assertThat(library.servers.state.value[id]!!.server.userName).isEqualTo("ann")
                assertThat(library.servers.files.value.downloaded).hasSize(1)
                assertThat(library.servers.change(id, bob, mayLose = true)).isNull()
                eventually("$kind: the old one goes") { library.servers.state.value.all.none { it.server.id == id } && library.servers.files.value.downloaded.isEmpty() }
                val status = library.await(library.servers.state.value.all.last().server.id)
                assertThat(status.server.name to status.server.userName).isEqualTo("Living room" to "bob")
                assertThat(library.state.value.source).isEqualTo(status.server.id)
                assertThat(library.tracks()).hasSize(5)
                assertWithMessage("$kind").that(server.favorites).isEmpty()
                assertThat(library.tracks(filter = TrackFilter.Favorites)).isEmpty()
            }
            eventually("the old secrets go") { secrets.all.size == 2 }
        }
    }

    @Test
    fun `an account with nothing to lose changes without a question`() = runBlocking<Unit> {
        open().use { library ->
            subsonic.fill(3)
            subsonic.users += "bob"
            val id = library.add(ServerKind.Subsonic, subsonic)
            val bob = ServerLogin(ServerKind.Subsonic, subsonic.url, "bob", FakeMusicServer.PASSWORD)
            assertThat(library.servers.change(id, library.servers.test(bob, replacing = id))).isNull()
            eventually("bob has come") { library.servers.state.value.all.singleOrNull()?.server?.userName == "bob" }
        }
    }

    @Test
    fun `an account keeps what it has when its server moves`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(30)
                server.files["s3.flac"] = ByteArray(1_000)
                val id = library.add(kind, server)
                library.servers.download(library.tracks().filter { it.title == "Song s3" })
                withTimeout(20.seconds) { library.servers.files.first { it.downloaded.isNotEmpty() } }
                val moved = if (kind == ServerKind.Subsonic) FakeSubsonicServer() else FakeJellyfinServer()
                moved.use {
                    moved.songs += server.songs
                    library.servers.change(id, library.servers.test(login(kind, moved), replacing = id))
                    assertWithMessage("$kind").that(library.await(id) { it.server.url == moved.url }.songCount).isEqualTo(30)
                    assertThat(library.servers.files.value.downloaded).hasSize(1)
                }
                // Somebody else's server can have an ann and an s1 too.
                val other = if (kind == ServerKind.Subsonic) FakeSubsonicServer() else FakeJellyfinServer().apply { userId = "u9" }
                other.use {
                    repeat(30) { number -> other.songs += FakeSong("s$number", title = "Other $number") }
                    library.servers.change(id, library.servers.test(login(kind, other), replacing = id), mayLose = true)
                    eventually("$kind starts afresh") { library.servers.state.value.all.none { it.server.id == id } && library.servers.files.value.downloaded.isEmpty() }
                }
            }
        }
    }

    @Test
    fun `a source that is chosen while the library still opens stays chosen`() = runBlocking<Unit> {
        jellyfin.fill(3)
        duringStart(action = { it.servers.add(it.servers.test(login(ServerKind.Jellyfin, jellyfin))) }) { library ->
            val id = library.await(1).server.id
            library.state.first { it.isReady }
            assertThat(library.tracks()).hasSize(3)
            assertThat(library.state.value.source).isEqualTo(id)
        }
        // The next starts show the server again, unless this Mac is chosen.
        duringStart(action = { it.servers.select(0) }) { library ->
            library.state.first { it.isReady }
            delay(100)
            assertThat(library.tracks()).isEmpty()
            assertThat(library.state.value.source).isEqualTo(0)
        }
    }

    @Test
    fun `everything is there after a restart, and nothing secret is on the disk`() = runBlocking<Unit> {
        jellyfin.fill(3)
        subsonic.fill(4)
        open().use { library ->
            library.add(ServerKind.Subsonic, subsonic)
            val id = library.add(ServerKind.Jellyfin, jellyfin)
            library.servers.rename(id, "Living room")
            library.servers.setOffline(id, true)
            assertThat(assertThrows<ServerException> { runBlocking { library.servers.test(login(ServerKind.Subsonic, subsonic)) } }.problem).isEqualTo(ServerProblem.Duplicate)
            delay(200)
        }
        val content = Files.walk(temp.resolve("data")).use { files -> files.filter(Files::isRegularFile).map { it.readBytes().decodeToString() }.toList() }
        for (secret in secrets.all.values) assertThat(content.none { secret in it }).isTrue()

        jellyfin.requests.clear()
        open().use { library ->
            val state = library.state.first { it.isReady }
            assertThat(state.source to state.trackCount).isEqualTo(2L to 3)
            val status = library.servers.state.value[2]!!
            assertThat(status.server.name to status.isOffline).isEqualTo("Living room" to true)
            delay(200)
            assertThat(jellyfin.requests).isEmpty()

            library.servers.remove(2)
            library.state.first { it.source == 0L }
            eventually("its secret goes") { secrets.all.size == 1 }
            library.servers.remove(1)
            eventually("nothing is left") { secrets.all.isEmpty() && library.servers.state.value.all.isEmpty() }
        }
    }

    @Test
    fun `an album has one cover for all its songs`() = runBlocking<Unit> {
        val cover = temp.resolve("cover.png")
        TestAudio.ffmpeg("-f", "lavfi", "-i", "color=red:size=300x300", "-frames:v", "1", cover.toString())
        open().use { library ->
            for ((kind, server) in both) {
                server.fill(10)
                val id = library.add(kind, server)
                val tracks = library.tracks()
                // Without an answer there may be one later.
                server.status = 503
                assertThat(library.covers.load(tracks[0].id, 60)).isNull()
                server.status = null
                server.files["cover"] = cover.readBytes()
                server.requests.clear()
                for (track in tracks) assertThat(library.covers.load(track.id, 60)!!.width).isEqualTo(60)
                assertThat(server.count("getCoverArt") + server.count("/Images/")).isEqualTo(1)
                assertThat(library.covers.seedColor(tracks[3].id)).isNotNull()
                library.servers.sync(id)
            }
        }
    }

    // Playing

    private fun makeSongs(server: FakeMusicServer) {
        for (name in listOf("one", "two", "three")) {
            val file = temp.resolve("$name.flac")
            TestAudio.ffmpeg("-f", "lavfi", "-i", "anoisesrc=d=4:r=44100", "-ac", "2", file.toString())
            server.files["$name.flac"] = file.readBytes()
            server.songs += FakeSong(name, title = name, seconds = 4, track = server.songs.size + 1)
        }
    }

    private suspend fun LibraryImpl.inOrder() = tracks(filter = TrackFilter.OfAlbum(albums().single().id)).sortedBy { it.trackNumber }

    @Test
    fun `what plays and what comes next are kept, and play without the server`() = runBlocking<Unit> {
        open().use { library ->
            for ((kind, server) in both) {
                makeSongs(server)
                val id = library.add(kind, server)
                val tracks = library.inOrder()
                PlayerImpl(NativeAudioEngine(), temp.resolve("player$id"), songs = library.serversImpl).use { player ->
                    player.play(tracks)
                    withTimeout(20.seconds) { library.servers.files.first { it.isHere(tracks[0].id) && it.isHere(tracks[1].id) } }
                    assertWithMessage("$kind").that(library.servers.files.value.isHere(tracks[2].id)).isFalse()
                    eventually("it plays") { player.positionMs() > 200 }

                    server.status = 503
                    library.syncAgain(id) { it.problem != null }
                    // The third song would have to come from the server.
                    player.play(tracks.reversed())
                    eventually("the next one that is here plays") { player.state.value.current == tracks[1] && player.positionMs() > 200 }
                    player.next()
                    eventually("the one after it") { player.state.value.current == tracks[0] && player.positionMs() > 200 }
                    server.status = null
                }
            }
        }
    }

    @Test
    fun `no address of a song or a cover holds the login where a form is possible`() = runBlocking<Unit> {
        makeSongs(subsonic)
        subsonic.files["cover"] = temp.resolve("cover.png").also {
            TestAudio.ffmpeg("-f", "lavfi", "-i", "color=red:size=30x30", "-frames:v", "1", it.toString())
        }.readBytes()
        subsonic.refusesTokens = true
        subsonic.extensions = listOf("formPost")
        open().use { library ->
            library.add(ServerKind.Subsonic, subsonic)
            subsonic.requests.clear()
            val tracks = library.inOrder()
            assertThat(library.covers.load(tracks[0].id, 30)).isNotNull()
            library.servers.download(tracks)
            withTimeout(20.seconds) { library.servers.files.first { it.downloaded.size == 3 } }
            assertThat(Path.of(library.serversImpl.fileOf(tracks[0])!!).readBytes()).isEqualTo(subsonic.files["one.flac"])
            assertThat(subsonic.requests.toSet()).containsExactly("/rest/getCoverArt.view", "/rest/stream.view")
        }
    }

    @Test
    fun `a song that is played before the keychain has answered waits for it`() = runBlocking<Unit> {
        makeSongs(jellyfin)
        for (isAllowed in listOf(true, false)) {
            // Each without songs that are here already.
            open("$isAllowed").use { it.add(ServerKind.Jellyfin, jellyfin) }
            if (!isAllowed) secrets.all.clear()
            secrets.answer = CountDownLatch(1)
            open("$isAllowed").use { library ->
                try {
                    library.state.first { it.isReady }
                    playEarly(library, isAllowed)
                } finally {
                    secrets.answer.countDown()
                }
            }
        }
    }

    private suspend fun playEarly(library: LibraryImpl, isAllowed: Boolean) {
        val tracks = library.inOrder()
        PlayerImpl(NativeAudioEngine(), temp.resolve("player-$isAllowed"), songs = library.serversImpl).use { player ->
            player.play(tracks)
            eventually("it waits") { player.state.value.isLoading }
            delay(300)
            assertThat(player.state.value.current).isEqualTo(tracks[0])
            assertThat(player.state.value.isPlaying).isTrue()
            secrets.answer.countDown()
            if (isAllowed) {
                eventually("it plays") { player.positionMs() > 100 }
                assertThat(player.state.value.current).isEqualTo(tracks[0])
            } else {
                eventually("it gives up") { !player.state.value.isPlaying }
                assertThat(library.servers.state.value.all.single().problem).isEqualTo(ServerProblem.PasswordNotKept)
            }
        }
    }

    @Test
    fun `a download is loaded again when the server gets another file`() = runBlocking<Unit> {
        fun LibraryImpl.fileOfOne(tracks: List<Track>) = serversImpl.fileOf(tracks[0])?.let { Path.of(it).readBytes() }
        open().use { library ->
            for ((kind, server) in both) {
                makeSongs(server)
                fun replaceOne() {
                    server.files["one.flac"] = server.files.getValue("one.flac").let { it + it.copyOf(10_000) }
                    server.songs.replaceAll { if (it.id == "one") it.copy(savedAt = Instant.now().epochSecond) else it }
                }
                val id = library.add(kind, server)
                val tracks = library.inOrder()
                library.servers.download(tracks.take(1))
                withTimeout(20.seconds) { library.servers.files.first { tracks[0].id in it.downloaded } }
                replaceOne()
                library.syncOnce(id)
                withTimeout(10.seconds) { library.servers.files.first { tracks[0].id in it.downloaded && it.loading.isEmpty() } }
                assertWithMessage("$kind").that(library.fileOfOne(tracks)).isEqualTo(server.files["one.flac"])

                // In the middle of a download, whose first part is from the old file.
                library.servers.removeDownloads(tracks)
                withTimeout(20.seconds) { library.servers.files.first { tracks[0].id !in it.downloaded } }
                server.bytesPerSecond = 300_000
                server.dropAfter = 100_000
                server.drops.set(1)
                server.ranges.clear()
                library.servers.download(tracks.take(1))
                eventually("$kind sends it") { server.ranges.isNotEmpty() }
                replaceOne()
                eventually("$kind is asked for the rest") { server.ranges.size > 1 }
                delay(200)
                assertThat(library.servers.files.value.loading).containsKey(tracks[0].id)
                server.bytesPerSecond = 0
                library.syncOnce(id)
                withTimeout(10.seconds) { library.servers.files.first { tracks[0].id in it.downloaded } }
                assertWithMessage("$kind").that(library.fileOfOne(tracks)).isEqualTo(server.files["one.flac"])
            }
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS) // where nobody can be kept from writing into a folder of his own this easily
    fun `a download that can't be stored is not loaded again and again`() = runBlocking<Unit> {
        makeSongs(subsonic)
        open().use { library ->
            val id = library.add(ServerKind.Subsonic, subsonic)
            val track = library.inOrder()[0]
            val folder = temp.resolve("data/songs").toFile()
            check(folder.setWritable(false))
            try {
                library.servers.download(listOf(track))
                eventually("it is loaded") { subsonic.count("/stream") > 0 }
                delay(1_500)
                assertThat(subsonic.count("/stream")).isEqualTo(1)
                assertThat(folder.resolve("loading").list()).isEmpty()
                assertThat(library.servers.files.value.loading).containsKey(track.id)
            } finally {
                folder.setWritable(true)
            }
            library.servers.setOffline(id, false)
            withTimeout(20.seconds) { library.servers.files.first { track.id in it.downloaded } }
            assertThat(Path.of(library.serversImpl.fileOf(track)!!).readBytes()).isEqualTo(subsonic.files["one.flac"])
        }
    }

    @Test
    fun `offline, nothing more is loaded`() = runBlocking<Unit> {
        makeSongs(subsonic)
        open().use { library ->
            val id = library.add(ServerKind.Subsonic, subsonic)
            val tracks = library.inOrder()
            PlayerImpl(NativeAudioEngine(), temp.resolve("player"), songs = library.serversImpl).use { player ->
                subsonic.bytesPerSecond = 150_000
                player.play(tracks.take(1))
                eventually("it plays") { player.positionMs() > 100 }
                library.servers.download(tracks)
                // The downloads let what plays go first.
                library.servers.setOffline(id, true)
                delay(300)
                val sent = subsonic.sentBytes.get()
                delay(700)
                assertThat(subsonic.sentBytes.get()).isEqualTo(sent)
                assertThat(library.servers.files.value.loading.keys).containsExactlyElementsIn(tracks.map { it.id })
                eventually("what is not here stops") { !player.state.value.isPlaying }
                assertThat(library.servers.state.value[id]!!.problem).isNull()

                library.servers.setOffline(id, false)
                eventually("a download goes on") { subsonic.sentBytes.get() > sent }
                library.servers.setOffline(id, true)
                delay(300)
                val again = subsonic.sentBytes.get()
                delay(500)
                assertThat(subsonic.sentBytes.get()).isEqualTo(again)

                subsonic.bytesPerSecond = 0
                library.servers.setOffline(id, false)
                withTimeout(20.seconds) { library.servers.files.first { it.downloaded.size == 3 && it.loading.isEmpty() } }
                assertThat(Path.of(library.serversImpl.fileOf(tracks[0])!!).readBytes()).isEqualTo(subsonic.files["one.flac"])
            }
        }
    }

    @Test
    fun `downloads stay, go and survive a restart`() = runBlocking<Unit> {
        makeSongs(subsonic)
        open().use { library ->
            val id = library.add(ServerKind.Subsonic, subsonic)
            val tracks = library.inOrder()
            library.servers.download(tracks.take(2))
            withTimeout(20.seconds) { library.servers.files.first { it.downloaded.size == 2 } }
            assertThat(library.tracks(filter = TrackFilter.Downloaded).map { it.title }).containsExactly("one", "two")
            val file = Path.of(library.serversImpl.fileOf(tracks[0])!!)
            assertThat(file.readBytes()).isEqualTo(subsonic.files["one.flac"])

            library.servers.removeDownloads(listOf(tracks[0]))
            withTimeout(20.seconds) { library.servers.files.first { it.downloaded == setOf(tracks[1].id) } }
            eventually("its file goes") { !Files.exists(file) }

            // One that can't be had now waits for the server.
            subsonic.status = 503
            library.syncAgain(id) { it.problem != null }
            library.servers.download(listOf(tracks[2]))
            library.servers.files.first { tracks[2].id in it.loading }
        }
        subsonic.status = null
        open().use { library ->
            withTimeout(20.seconds) { library.servers.files.first { it.downloaded.size == 2 && it.loading.isEmpty() } }
            library.servers.remove(1)
            eventually("nothing of the server is left") {
                temp.resolve("data/songs").toFile().listFiles()!!.none { it.isFile } && library.servers.files.value.downloaded.isEmpty()
            }
        }
    }

    private companion object {
        const val MAX_START_STEPS = 40
    }
}
