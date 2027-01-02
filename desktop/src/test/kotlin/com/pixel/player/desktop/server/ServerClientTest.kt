package com.pixel.player.desktop.server

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.desktop.model.AudioFormat
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Both protocols against servers on this machine, through the real network code. */
class ServerClientTest {
    private val subsonic = FakeSubsonicServer()
    private val jellyfin = FakeJellyfinServer()
    private val both = listOf(ServerKind.Subsonic to subsonic, ServerKind.Jellyfin to jellyfin)

    @AfterEach
    fun close() {
        subsonic.close()
        jellyfin.close()
    }

    private suspend fun clientOf(kind: ServerKind, server: FakeMusicServer): ServerClient {
        val signedIn = signIn(SystemHttp, login(kind, server.url))
        return signedIn.server.copy(id = 3).client(SystemHttp, signedIn.secret) {}
    }

    private fun login(kind: ServerKind, address: String, password: String = FakeMusicServer.PASSWORD) =
        ServerLogin(kind, address, FakeMusicServer.USER, password)

    private fun problemOf(login: ServerLogin): ServerProblem =
        assertThrows<ServerException> { runBlocking { signIn(SystemHttp, login) } }.problem

    private class Read(val songs: List<ServerSong>, val pass: SongPass)

    private suspend fun ServerClient.read(mark: String? = null): Read {
        val songs = ArrayList<ServerSong>()
        val pass = readSongs(mark) { page, _ -> songs += page }
        return Read(songs, pass)
    }

    @Test
    fun `signing in tells what is wrong`() {
        for ((kind, server) in both) {
            val other = both.first { it.first != kind }.second
            assertWithMessage("$kind").that(problemOf(login(kind, server.url, "wrong"))).isEqualTo(ServerProblem.WrongLogin)
            assertWithMessage("$kind").that(problemOf(login(kind, other.url))).isEqualTo(ServerProblem.NotA(kind))
            server.status = 503
            assertWithMessage("$kind").that(problemOf(login(kind, server.url))).isEqualTo(ServerProblem.Failed(503))
            server.status = null
            assertWithMessage("$kind").that(problemOf(login(kind, "not an address"))).isEqualTo(ServerProblem.InvalidAddress)
            assertWithMessage("$kind").that(problemOf(login(kind, "https://ann:x@127.0.0.1"))).isEqualTo(ServerProblem.LoginInAddress)
        }
        val gone = FakeFileServer().apply { close() }
        assertThat(problemOf(login(ServerKind.Subsonic, gone.url))).isEqualTo(ServerProblem.NoAnswer)
    }

    @Test
    fun `an address may come as people type or copy it`() {
        assertThat(ServerAddress.parse(" https://Music.Example.com/ ")).containsExactly("https://music.example.com")
        assertThat(ServerAddress.parse("music.example.com/navidrome/")).containsExactly("https://music.example.com/navidrome")
        assertThat(ServerAddress.parse("192.168.1.5:4533")).containsExactly("http://192.168.1.5:4533", "https://192.168.1.5:4533").inOrder()
        assertThat(ServerAddress.parse("nas:8096")).containsExactly("http://nas:8096", "https://nas:8096").inOrder()
        assertThat(ServerAddress.parse("http://192.168.1.5:4533/app/#/album/all")).containsExactly("http://192.168.1.5:4533")
        assertThat(ServerAddress.parse("https://tv.example.com/jf/web/index.html#!/home")).containsExactly("https://tv.example.com/jf")
        assertThat(ServerAddress.parse("[fe80::1]:4533").first()).isEqualTo("http://[fe80::1]:4533")
        assertThat(ServerAddress.parse("172.40.1.1")).containsExactly("https://172.40.1.1")
    }

    @Test
    fun `reads every song once, page by page`() = runBlocking<Unit> {
        for ((kind, server) in both) {
            server.fill(2_300)
            val read = clientOf(kind, server).read()
            assertWithMessage("$kind").that(read.songs.map { it.id }.toSet()).isEqualTo(server.songs.map { it.id }.toSet())
            assertWithMessage("$kind").that(read.songs).hasSize(2_300)
            assertWithMessage("$kind").that((read.pass as SongPass.Everything).isComplete).isTrue()
            val song = read.songs.first { it.id == "s12" }
            assertThat(song.tags.title).isEqualTo("Song s12")
            assertThat(song.tags.album).isEqualTo("Album 1")
            assertThat(song.tags.trackNumber).isEqualTo(3)
            assertThat(song.tags.gainTrackDb).isEqualTo(-6.5f)
            assertThat(song.format).isEqualTo(AudioFormat("FLAC", 96_000, 24, 900, 2))
            assertThat(song.durationMs).isEqualTo(180_000)
            assertThat(song.addedMs).isEqualTo(Instant.parse("2025-05-05T05:05:05Z").toEpochMilli())
            // One picture for the album, not one for each song.
            assertThat(read.songs.filter { it.tags.album == "Album 1" }.map { it.cover }.distinct()).hasSize(1)
            assertThat(read.songs.map { it.tags.albumId }.distinct()).hasSize(230)
        }
    }

    @Test
    fun `a gain that no song can have is none`() = runBlocking<Unit> {
        for ((kind, server) in both) {
            for (gain in listOf(-200.0, -60.0, 12.5, 60.5, 5_000.0)) server.songs += FakeSong("$gain", gainDb = gain)
            val gains = clientOf(kind, server).read().songs.associate { it.id to it.tags.gainTrackDb }
            assertWithMessage("$kind").that(gains).containsExactly("-200.0", null, "-60.0", -60f, "12.5", 12.5f, "60.5", null, "5000.0", null)
        }
    }

    @Test
    fun `a page that fails fails the pass`() = runBlocking<Unit> {
        for ((kind, server) in both) {
            server.fill(1_200)
            val client = clientOf(kind, server)
            server.failsAfter = 500
            val failure = assertThrows<ServerException> { runBlocking { client.read() } }
            assertThat(failure.problem).isEqualTo(ServerProblem.Failed(500))
        }
    }

    @Test
    fun `Subsonic reads nothing again until the server has scanned`() = runBlocking<Unit> {
        subsonic.fill(30)
        val client = clientOf(ServerKind.Subsonic, subsonic)
        val mark = client.read().pass.mark
        assertThat(client.read(mark).pass).isInstanceOf(SongPass.Unchanged::class.java)

        subsonic.lastScan = "2026-02-02T10:00:00Z"
        assertThat(client.read(mark).songs).hasSize(30)

        // Songs can be missing for a moment while it scans.
        subsonic.isScanning = true
        val pass = client.read(mark).pass as SongPass.Everything
        assertThat(pass.isComplete).isFalse()
        assertThat(pass.mark).isNull()
    }

    @Test
    fun `Subsonic copes with small pages and with servers that only list albums`() = runBlocking<Unit> {
        subsonic.fill(70)
        subsonic.pageLimit = 20
        assertThat(clientOf(ServerKind.Subsonic, subsonic).read().songs).hasSize(70)

        subsonic.isOpen = false
        val read = clientOf(ServerKind.Subsonic, subsonic).read()
        assertThat(read.songs.map { it.id }.toSet()).hasSize(70)
        assertThat(read.pass.mark).isNull()
    }

    @Test
    fun `Subsonic stops when the pages of albums bring nothing new`() = runBlocking<Unit> {
        repeat(600) { subsonic.songs += FakeSong("s$it", albumId = "al$it") }
        subsonic.ignoresAlbumOffset = true
        val client = clientOf(ServerKind.Subsonic, subsonic)
        withTimeout(5.seconds) { assertThat(client.read().songs).hasSize(600) }
    }

    @Test
    fun `Subsonic only calls its songs complete when their number is right`() = runBlocking<Unit> {
        subsonic.fill(1_200)
        val client = clientOf(ServerKind.Subsonic, subsonic)
        for (counts in listOf(true, false)) {
            // Without a count, the albums tell how many there have to be.
            subsonic.counts = counts
            subsonic.listsUpTo = Int.MAX_VALUE
            assertThat((client.read().pass as SongPass.Everything).isComplete).isTrue()
            subsonic.listsUpTo = 500
            val cut = client.read()
            assertThat(cut.songs).hasSize(500)
            assertThat((cut.pass as SongPass.Everything).isComplete).isFalse()
            assertThat(cut.pass.mark).isNull()
        }
    }

    @Test
    fun `Subsonic falls back to the password once and remembers it`() = runBlocking<Unit> {
        subsonic.refusesTokens = true
        val signedIn = signIn(SystemHttp, login(ServerKind.Subsonic, subsonic.url))
        assertThat(signedIn.server.details.auth).isEqualTo("PASSWORD")
        subsonic.requests.clear()
        signedIn.server.client(SystemHttp, signedIn.secret) {}.favorites()
        assertThat(subsonic.requests).hasSize(1)
    }

    @Test
    fun `Subsonic sends the login in the body where the server allows it`() = runBlocking<Unit> {
        subsonic.extensions = listOf("formPost")
        subsonic.fill(3)
        val client = clientOf(ServerKind.Subsonic, subsonic)
        subsonic.requests.clear()
        assertThat(client.read().songs).hasSize(3)
        assertThat(subsonic.requests.none { "u=ann" in it }).isTrue()
    }

    @Test
    fun `Jellyfin only calls its songs complete when their number is right`() = runBlocking<Unit> {
        jellyfin.fill(1_200)
        val client = clientOf(ServerKind.Jellyfin, jellyfin)
        // Without a total, it still has to be asked for more.
        jellyfin.tellsTotals = false
        val whole = client.read()
        assertThat(whole.songs).hasSize(1_200)
        assertThat((whole.pass as SongPass.Everything).isComplete).isFalse()
        assertThat(whole.pass.mark).isNull()
        val changes = client.read("2026-01-01T00:00:00Z").pass as SongPass.Changes
        assertThat(changes.total as Int?).isNull()

        jellyfin.tellsTotals = true
        jellyfin.listsUpTo = 500
        val cut = client.read()
        assertThat(cut.songs).hasSize(500)
        assertThat((cut.pass as SongPass.Everything).isComplete).isFalse()
        assertThat(cut.pass.mark).isNull()
    }

    @Test
    fun `Jellyfin only reads what was saved since the last time`() = runBlocking<Unit> {
        jellyfin.fill(40)
        val client = clientOf(ServerKind.Jellyfin, jellyfin)
        val mark = client.read().pass.mark
        jellyfin.songs += FakeSong("new", savedAt = Instant.now().epochSecond)
        jellyfin.songs.removeIf { it.id == "s1" }
        val read = client.read(mark)
        assertThat(read.songs.map { it.id }).containsExactly("new")
        assertThat((read.pass as SongPass.Changes).total).isEqualTo(40)
    }

    @Test
    fun `favorites, playlists and lyrics`() = runBlocking<Unit> {
        for ((kind, server) in both) {
            server.fill(5)
            server.favorites += "s1"
            server.playlists["Road"] = listOf("s3", "s0", "s3")
            val client = clientOf(kind, server)
            client.setFavorite("s2", true)
            client.setFavorite("s1", false)
            assertWithMessage("$kind").that(client.favorites().items).containsExactly("s2")
            assertThat(client.playlists().items.map { it.name }).containsExactly("Road")
            assertThat(client.playlistSongs("Road").items).containsExactly("s3", "s0", "s3").inOrder()
            val lyrics = client.lyrics("s1", "Artist", "Song s1")!!
            assertThat(lyrics.synced!!.map { it.time to it.line }).containsExactly(1_000 to "First", 2_000 to "Second").inOrder()
        }
        subsonic.extensions = emptyList()
        assertThat(clientOf(ServerKind.Subsonic, subsonic).lyrics("s1", "a", "b")!!.plain).containsExactly("Only words")
    }

    @Test
    fun `a play is counted once`() = runBlocking<Unit> {
        for ((kind, server) in both) {
            server.fill(1)
            val client = clientOf(kind, server)
            client.reportPlayback("s0", PlaybackState.Started, 0)
            client.reportPlayback("s0", PlaybackState.Paused, 1_000)
            if (!client.countsReports) client.countPlay("s0", 1_700_000_000_000)
        }
        assertThat(subsonic.reports).containsExactly("starting s0", "paused s0", "scrobble s0 true 1700000000000").inOrder()
        assertThat(jellyfin.reports).containsExactly("Playing s0 false", "Progress s0 true").inOrder()

        clientOf(ServerKind.Jellyfin, jellyfin).countPlay("s0", 1_700_000_000_000)
        assertThat(jellyfin.reports.last()).isEqualTo("played s0 2023-11-14T22:13:20Z")
    }

    @Test
    fun `covers come as they are, and a missing one is no error`() = runBlocking<Unit> {
        for ((kind, server) in both) {
            server.fill(1)
            val client = clientOf(kind, server)
            val cover = client.read().songs.single().cover!!
            assertWithMessage("$kind").that(client.load(client.cover(cover, 512))).isNull()
            server.files["cover"] = byteArrayOf(1, 2, 3)
            assertWithMessage("$kind").that(client.load(client.cover(cover, 512))).isEqualTo(byteArrayOf(1, 2, 3))
        }
    }

    @Test
    fun `a token that is no longer good is told from everything else`() = runBlocking<Unit> {
        val client = clientOf(ServerKind.Jellyfin, jellyfin)
        jellyfin.tokens.clear()
        assertThat(assertThrows<ServerException> { runBlocking { client.favorites() } }.problem).isEqualTo(ServerProblem.WrongLogin)
        val other = clientOf(ServerKind.Subsonic, subsonic)
        subsonic.password = "changed"
        assertThat(assertThrows<ServerException> { runBlocking { other.favorites() } }.problem).isEqualTo(ServerProblem.WrongLogin)
    }
}
