package com.pixel.player.data.youtube.account

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeChannel
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeLibraryKind
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.YouTubeWebSession
import com.pixel.player.data.youtube.innertube.InnerTubeCatalog
import com.pixel.player.data.youtube.innertube.InnerTubeClient
import com.pixel.player.data.youtube.model.YouTubeArtist
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.di.DefaultDispatcherProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

/** All people, channels and ids in the account answers are made up. */
class InnerTubeAccountsTest {

    @TempDir
    lateinit var directory: File

    private class Answer(val code: Int, val body: String, val setCookies: List<String> = emptyList())

    private class FakeStore : YouTubeAccountStore {
        var stored: StoredYouTubeAccount? = null
        var writes = 0
        var isSafe = true
        var onWrite: () -> Unit = {}

        override fun read() = stored
        override fun write(account: StoredYouTubeAccount) {
            requireSafe()
            onWrite()
            stored = account
            writes++
        }
        override fun requireSafe() {
            if (!isSafe) throw YouTubeException(YouTubeProblem.UNAVAILABLE, "not encrypted")
        }
        override fun clear() {
            stored = null
        }
    }

    private val requests = CopyOnWriteArrayList<Request>()
    private val store = FakeStore()
    private var answer: (Request) -> Answer = { Answer(200, resource("account_menu")) }

    private val http by lazy {
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val reply = if (request.url.encodedPath.endsWith("/visitor_id")) {
                Answer(200, """{"responseContext":{"visitorData":"anonymous-visitor"}}""")
            } else {
                answer(request)
            }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_2)
                .code(reply.code)
                .message("")
                .apply { reply.setCookies.forEach { addHeader("Set-Cookie", it) } }
                .body(reply.body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
    }
    private val client by lazy { InnerTubeClient({ http }, { File(directory, "visitor") }, { 0L }, { true }) }
    private val sessions = YouTubeSessions(store)
    private val accountClient by lazy { YouTubeAccountClient(client, sessions, DefaultDispatcherProvider()) { NOW } }
    private val accounts by lazy { InnerTubeAccounts(accountClient, sessions) }
    private val catalog by lazy { InnerTubeCatalog(client, accountClient, DefaultDispatcherProvider()) }

    // region Library

    @Test
    fun `the playlists are those that can be opened and played`() = runBlocking<Unit> {
        signIn()
        answer = { Answer(200, resource("account_playlists")) }

        val page = accounts.library(YouTubeLibraryKind.PLAYLISTS)

        val playlist = page.items.single() as YouTubePlaylist
        assertThat(playlist.browseId).isEqualTo("VLPLexampleDrives")
        assertThat(playlist.title).isEqualTo("Long drives")
        assertThat(playlist.subtitle).isEqualTo("Ada Example • 42 tracks")
        assertThat(body(requests.last())).contains("\"browseId\":\"FEmusic_liked_playlists\"")

        answer = { Answer(200, resource("account_playlists_more")) }
        val more = accounts.libraryMore(checkNotNull(page.continuation))

        assertThat(more.items.map { it.title }).containsExactly("Rainy days")
        assertThat(body(requests.last())).contains("\"continuation\":\"playlists-2\"")
        assertThat(requests.last().header("Cookie")).isNotNull()
        accounts.libraryMore(checkNotNull(more.continuation))
        assertThat(body(requests.last())).contains("\"continuation\":\"playlists-3\"")
    }

    @Test
    fun `artists of the library open their own page`() = runBlocking<Unit> {
        signIn()
        answer = { Answer(200, resource("account_artists")) }

        val artists = accounts.library(YouTubeLibraryKind.ARTISTS).items

        assertThat(artists).containsExactly(
            YouTubeArtist("UCRr1xG_2WIDs18a6cIiCxeA", "Daft Punk", "12 songs"),
            YouTubeArtist("UCcJLC91v0A0iD-CMUWdZkig", "Justice", "1.2M subscribers"),
        ).inOrder()
    }

    @Test
    fun `without saved songs the followed artists are shown`() = runBlocking<Unit> {
        signIn()
        answer = { request ->
            val isFollowed = "FEmusic_library_corpus_artists" in body(request)
            Answer(200, resource(if (isFollowed) "account_artists" else "account_library_empty"))
        }

        assertThat(accounts.library(YouTubeLibraryKind.ARTISTS).items).hasSize(2)
    }

    @Test
    fun `an empty library is empty`() = runBlocking<Unit> {
        signIn()
        answer = { Answer(200, resource("account_library_empty")) }

        val page = accounts.library(YouTubeLibraryKind.ALBUMS)

        assertThat(page.items).isEmpty()
        assertThat(page.continuation).isNull()
        assertThat(accounts.account.first()?.isExpired).isFalse()
    }

    // endregion
    // region Sign-in

    @Test
    fun `the channels are those of the account on the page`() = runBlocking<Unit> {
        answer = { Answer(200, resource("account_channels")) }

        val channels = accounts.channelsOf(session(dataSyncId = "112233||445566"))

        assertThat(channels.map { it.name }).containsExactly("Ada Example", "Ada's Band").inOrder()
        assertThat(channels.map { it.pageId }).containsExactly(null, "112233").inOrder()
        assertThat(channels.map { it.isSelected }).containsExactly(false, true).inOrder()
        assertThat(channels.first().handle).isEqualTo("@ada-example")
        assertThat(store.stored).isNull()
    }

    @Test
    fun `an unreadable list leaves the channel of the page`() = runBlocking<Unit> {
        answer = { request ->
            if (request.url.encodedPath.endsWith("accounts_list")) Answer(200, "{}") else Answer(200, resource("account_menu"))
        }

        val channel = accounts.channelsOf(session(dataSyncId = "112233||445566")).single()

        assertThat(channel.name).isEqualTo("Ada Example")
        assertThat(channel.pageId).isEqualTo("112233")
        assertThat(requests.last().header("X-Goog-PageId")).isEqualTo("112233")
    }

    @Test
    fun `a session YouTube does not accept is not kept`() = runBlocking<Unit> {
        for (refusal in listOf(Answer(401, ""), Answer(200, resource("account_signed_out")))) {
            answer = { refusal }

            assertThat(problem { accounts.signIn(session(), CHANNEL) }).isEqualTo(YouTubeProblem.SIGNED_OUT)
        }
        assertThat(store.stored).isNull()
        assertThat(accounts.account.first()).isNull()
    }

    @Test
    fun `nothing is sent or kept when it can't be encrypted`() = runBlocking<Unit> {
        store.isSafe = false

        assertThat(problem { accounts.signIn(session(), CHANNEL) }).isEqualTo(YouTubeProblem.UNAVAILABLE)
        assertThat(requests).isEmpty()
        assertThat(store.stored).isNull()
    }

    @Test
    fun `the account tells of sign-in, expiry and sign-out but not of cookies`() = runBlocking<Unit> {
        val seen = CopyOnWriteArrayList<YouTubeAccount?>()
        val collector = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { accounts.account.collect { seen += it } }

        // Each step waits for its emission: a state that changes again at once is only seen once.
        awaitSize(seen, 1)
        signIn()
        awaitSize(seen, 2)
        answer = { Answer(200, resource("account_library_empty"), listOf(NEW_COOKIE)) }
        accounts.library(YouTubeLibraryKind.ALBUMS)
        answer = { Answer(401, "") }
        problem { accounts.library(YouTubeLibraryKind.ALBUMS) }
        awaitSize(seen, 3)
        accounts.signOut()
        awaitSize(seen, 4)
        collector.cancel()

        val account = YouTubeAccount("Ada Example", "ada@example.com", "https://yt3.ggpht.com/ada=s544-c-k")
        assertThat(seen).containsExactly(null, account, account.copy(isExpired = true), null).inOrder()
    }

    // endregion
    // region Session

    @Test
    fun `the account expires when YouTube keeps saying it is signed out`() = runBlocking<Unit> {
        for (refusal in listOf(Answer(401, ""), Answer(200, resource("account_signed_out")))) {
            signIn()
            requests.clear()
            answer = { refusal }

            assertThat(libraryProblem()).isEqualTo(YouTubeProblem.SIGNED_OUT)
            assertThat(accounts.account.first()?.isExpired).isTrue()
            assertThat(store.stored?.login).isNull()
            assertThat(requests).hasSize(2)

            assertThat(libraryProblem()).isEqualTo(YouTubeProblem.SIGNED_OUT)
            assertThat(requests).hasSize(2)
        }
    }

    @Test
    fun `one refusal is not enough`() = runBlocking<Unit> {
        signIn()
        var answers = 0
        answer = { if (answers++ == 0) Answer(401, "") else Answer(200, resource("account_playlists")) }

        assertThat(accounts.library(YouTubeLibraryKind.PLAYLISTS).items).hasSize(1)
        assertThat(accounts.account.first()?.isExpired).isFalse()
    }

    @Test
    fun `no other failure makes the account expire`() = runBlocking<Unit> {
        signIn()
        val failures = mapOf(
            403 to YouTubeProblem.BLOCKED,
            429 to YouTubeProblem.BLOCKED,
            302 to YouTubeProblem.BLOCKED,
            503 to YouTubeProblem.OFFLINE,
            400 to YouTubeProblem.CHANGED,
        )
        for ((code, problem) in failures) {
            answer = { Answer(code, "") }
            assertThat(libraryProblem()).isEqualTo(problem)
        }
        answer = { throw IOException("no route") }
        assertThat(libraryProblem()).isEqualTo(YouTubeProblem.OFFLINE)

        assertThat(accounts.account.first()?.isExpired).isFalse()
    }

    @Test
    fun `new cookies are kept once and sent from then on`() = runBlocking<Unit> {
        signIn()
        val writes = store.writes
        answer = { Answer(200, resource("account_playlists"), listOf(NEW_COOKIE)) }

        repeat(3) { accounts.library(YouTubeLibraryKind.PLAYLISTS) }

        assertThat(requests.last().header("Cookie")).isEqualTo("SAPISID=sap; SIDCC=new")
        assertThat(store.writes).isEqualTo(writes + 1)
        assertThat(YouTubeSessions(store).current()?.login?.cookies?.header(NOW)).isEqualTo("SAPISID=sap; SIDCC=new")
    }

    @Test
    fun `a late answer does not undo newer cookies`() = runBlocking<Unit> {
        signIn()
        var answers = 0
        answer = {
            if (answers++ == 0) {
                runBlocking { accounts.library(YouTubeLibraryKind.PLAYLISTS) }
                Answer(200, resource("account_playlists"), listOf("SIDCC=late; Path=/"))
            } else {
                Answer(200, resource("account_playlists"), listOf(NEW_COOKIE))
            }
        }

        accounts.library(YouTubeLibraryKind.PLAYLISTS)

        assertThat(sessions.current()?.login?.cookies?.header(NOW)).isEqualTo("SAPISID=sap; SIDCC=new")
    }

    @Test
    fun `refused cookies that were replaced meanwhile do not expire the account`() = runBlocking<Unit> {
        signIn()
        var answers = 0
        answer = {
            when (++answers) {
                1 -> Answer(401, "")
                2 -> {
                    // Another request gets new cookies before the second refusal arrives.
                    runBlocking { accounts.library(YouTubeLibraryKind.ALBUMS) }
                    Answer(401, "")
                }
                3 -> Answer(200, resource("account_library_empty"), listOf(NEW_COOKIE))
                else -> Answer(200, resource("account_playlists"))
            }
        }

        assertThat(accounts.library(YouTubeLibraryKind.PLAYLISTS).items).hasSize(1)
        assertThat(requests.last().header("Cookie")).isEqualTo("SAPISID=sap; SIDCC=new")
        assertThat(accounts.account.first()?.isExpired).isFalse()
    }

    @Test
    fun `a sign-out happens even if its screen is left while it waits`() = runBlocking<Unit> {
        signIn()
        val isWriting = CountDownLatch(1)
        val mayWrite = CountDownLatch(1)
        store.onWrite = {
            isWriting.countDown()
            mayWrite.await(5, TimeUnit.SECONDS)
        }
        answer = { Answer(200, resource("account_playlists"), listOf(NEW_COOKIE)) }
        val request = launch(Dispatchers.IO) { accounts.library(YouTubeLibraryKind.PLAYLISTS) }
        assertThat(withContext(Dispatchers.IO) { isWriting.await(5, TimeUnit.SECONDS) }).isTrue()

        val signOut = launch(start = CoroutineStart.UNDISPATCHED) { accounts.signOut() }
        signOut.cancel()
        mayWrite.countDown()
        request.join()
        signOut.join()

        assertThat(store.stored).isNull()
        assertThat(accounts.account.first()).isNull()
    }

    @Test
    fun `an answer after the sign-out does not bring the account back`() = runBlocking<Unit> {
        signIn()
        answer = {
            runBlocking { accounts.signOut() }
            Answer(200, resource("account_playlists"), listOf(NEW_COOKIE))
        }

        assertThat(libraryProblem()).isEqualTo(YouTubeProblem.SIGNED_OUT)
        assertThat(store.stored).isNull()
        assertThat(accounts.account.first()).isNull()
    }

    @Test
    fun `a sign-out while signing in wins`() = runBlocking<Unit> {
        answer = {
            runBlocking { accounts.signOut() }
            Answer(200, resource("account_menu"))
        }

        assertThat(problem { accounts.signIn(session(), CHANNEL) }).isEqualTo(YouTubeProblem.SIGNED_OUT)
        assertThat(store.stored).isNull()
    }

    @Test
    fun `an answer for the previous account neither shows nor spoils the next one`() = runBlocking<Unit> {
        signIn()
        for (late in listOf(Answer(200, resource("account_playlists"), listOf(NEW_COOKIE)), Answer(401, ""))) {
            answer = {
                answer = { Answer(200, resource("account_menu")) }
                runBlocking { accounts.signIn(session(cookies = "SAPISID=other"), CHANNEL) }
                late
            }

            assertThat(libraryProblem()).isEqualTo(YouTubeProblem.SIGNED_OUT)
            assertThat(accounts.account.first()?.isExpired).isFalse()
            assertThat(sessions.current()?.login?.cookies?.header(NOW)).isEqualTo("SAPISID=other")
        }
    }

    // endregion
    // region Catalog

    @Test
    fun `home and its next page belong to the account`() = runBlocking<Unit> {
        signIn()
        answer = { Answer(200, resource(if ("continuation" in body(it)) "home_more" else "home")) }

        val home = catalog.home()
        catalog.homeMore(checkNotNull(home.continuation))

        val (first, second) = requests.takeLast(2)
        assertThat(first.header("Cookie")).isEqualTo("SAPISID=sap")
        assertThat(first.header("X-Goog-Visitor-Id")).isEqualTo("session-visitor")
        assertThat(second.header("Cookie")).isEqualTo("SAPISID=sap")
        assertThat(body(second)).doesNotContain("account~")
    }

    @Test
    fun `home follows the account`() = runBlocking<Unit> {
        answer = { Answer(200, resource("home")) }
        val anonymous = catalog.home()
        answer = { Answer(200, resource("account_menu")) }
        signIn()
        answer = { Answer(200, resource("home")) }

        assertThat(catalog.home()).isNotSameInstanceAs(anonymous)
        assertThat(requests.last().header("Cookie")).isNotNull()

        accounts.signOut()
        catalog.home()
        assertThat(requests.last().header("Cookie")).isNull()
    }

    @Test
    fun `an expired account leaves the home of everybody`() = runBlocking<Unit> {
        signIn()
        answer = { Answer(200, resource("home")) }
        val continuation = checkNotNull(catalog.home().continuation)
        answer = { if (it.header("Cookie") != null) Answer(401, "") else Answer(200, resource("home")) }

        assertThat(catalog.homeMore(continuation).continuation).isNull()
        assertThat(accounts.account.first()?.isExpired).isTrue()
        assertThat(catalog.home().shelves).isNotEmpty()
        assertThat(requests.last().header("Cookie")).isNull()
        assertThat(requests.last().header("X-Goog-Visitor-Id")).isEqualTo("anonymous-visitor")
    }

    @Test
    fun `a playlist and its next page are asked for with the account`() = runBlocking<Unit> {
        signIn()
        answer = { Answer(200, resource(if ("continuation" in body(it)) "playlist_more" else "playlist")) }

        val page = catalog.collection("VLPLexampleDrives")
        catalog.collectionMore(checkNotNull(page.continuation))

        assertThat(requests.takeLast(2).map { it.header("Cookie") }).containsExactly("SAPISID=sap", "SAPISID=sap")
    }

    @Test
    fun `a page behind a shelf of an earlier sign-in opens for the new one`() = runBlocking<Unit> {
        signIn()
        answer = { Answer(200, resource(if ("continuation" in body(it)) "home_more" else "home")) }
        val more = catalog.homeMore(checkNotNull(catalog.home().continuation))
        val target = more.shelves.firstNotNullOf { it.more }
        assertThat(target.isPersonal).isTrue()
        answer = { Answer(200, resource("discography")) }

        catalog.browse(target)
        assertThat(body(requests.last())).contains("\"params\":")

        signIn()
        answer = { Answer(200, resource("discography")) }
        assertThat(catalog.browse(target).shelves).isNotEmpty()
        assertThat(body(requests.last())).contains("\"browseId\":\"FEmusic_new_releases_albums\"")
        assertThat(body(requests.last())).doesNotContain("\"params\":")

        answer = { Answer(400, "") }
        assertThat(problem { catalog.browse(target) }).isEqualTo(YouTubeProblem.UNAVAILABLE)

        accounts.signOut()
        requests.clear()
        assertThat(problem { catalog.browse(target) }).isEqualTo(YouTubeProblem.SIGNED_OUT)
        assertThat(requests).isEmpty()
    }

    @Test
    fun `the liked songs need an account`() = runBlocking<Unit> {
        assertThat(problem { catalog.collection("VLLM") }).isEqualTo(YouTubeProblem.SIGNED_OUT)
        assertThat(requests).isEmpty()
    }

    @Test
    fun `searches, stations, albums and artists never mention the account`() = runBlocking<Unit> {
        signIn()
        requests.clear()

        answer = { Answer(200, resource("search_songs")) }
        catalog.search("daft punk", YouTubeSearchFilter.SONGS)
        answer = { Answer(200, resource("radio")) }
        catalog.radio("khnokW3Mw24")
        answer = { Answer(200, resource(if ("VLOLAK5uy_" in body(it)) "album_recordings" else "album")) }
        catalog.collection("MPREb_7ltM34kr0mH")
        answer = { Answer(200, resource("artist")) }
        catalog.artist("UCRr1xG_2WIDs18a6cIiCxeA")
        answer = { Answer(200, resource("playlist")) }
        catalog.collection("VLOLAK5uy_lNVBcjNtiCwq-n95uoxJ-Gd4vsfMkyZNs")

        assertThat(requests.size).isAtLeast(6)
        for (request in requests) {
            assertThat(request.headers.names())
                .containsNoneOf("Cookie", "Authorization", "X-Goog-AuthUser", "X-Goog-PageId")
            assertThat(request.headers.toMultimap().toString() + body(request)).doesNotContain("session-visitor")
        }
    }

    // endregion

    private suspend fun signIn() {
        answer = { Answer(200, resource("account_menu")) }
        accounts.signIn(session(), CHANNEL)
    }

    private fun session(cookies: String = "SAPISID=sap", dataSyncId: String = "445566||") =
        YouTubeWebSession(cookies, "session-visitor", dataSyncId, "0")

    private fun libraryProblem() = problem { accounts.library(YouTubeLibraryKind.PLAYLISTS) }

    private fun problem(block: suspend () -> Unit): YouTubeProblem =
        assertThrows<YouTubeException> { runBlocking { block() } }.problem

    private suspend fun awaitSize(list: List<*>, size: Int) {
        withTimeout(5_000) {
            while (list.size < size) delay(5)
        }
    }

    private fun body(request: Request): String =
        Buffer().also { checkNotNull(request.body).writeTo(it) }.readUtf8()

    private fun resource(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/youtube/$name.json")).use { it.reader().readText() }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val NEW_COOKIE =
            "SIDCC=new; expires=Fri, 01-Jan-2100 00:00:00 GMT; path=/; domain=.youtube.com; Secure"
        val CHANNEL = YouTubeChannel(pageId = null, name = "Ada")
    }
}
