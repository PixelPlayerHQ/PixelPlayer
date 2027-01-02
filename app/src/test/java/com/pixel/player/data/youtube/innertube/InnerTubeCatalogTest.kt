package com.pixel.player.data.youtube.innertube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.account.StoredYouTubeAccount
import com.pixel.player.data.youtube.account.YouTubeAccountClient
import com.pixel.player.data.youtube.account.YouTubeAccountStore
import com.pixel.player.data.youtube.account.YouTubeSessions
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.di.DefaultDispatcherProvider
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class InnerTubeCatalogTest {

    @TempDir
    lateinit var directory: File

    private val requests = mutableListOf<Request>()
    private var visitors = 0
    private var now = 0L
    private var isEnabled = true
    private var answer: (Request) -> Pair<Int, String> = { 200 to resource("search_songs") }

    private val client by lazy { client() }
    private val catalog by lazy {
        val dispatchers = DefaultDispatcherProvider()
        InnerTubeCatalog(client, YouTubeAccountClient(client, YouTubeSessions(NoAccount), dispatchers), dispatchers)
    }

    private object NoAccount : YouTubeAccountStore {
        override fun read(): StoredYouTubeAccount? = null
        override fun write(account: StoredYouTubeAccount) = Unit
        override fun requireSafe() = Unit
        override fun clear() = Unit
    }

    @Test
    fun `a bot check is answered once with a new visitor`() = runBlocking<Unit> {
        answer = { request ->
            if (request.header(VISITOR_HEADER) == "visitor1") 429 to "" else 200 to resource("search_songs")
        }

        val page = catalog.search("kendrick lamar", YouTubeSearchFilter.SONGS)

        assertThat(page.items).hasSize(4)
        assertThat(searches().map { it.header(VISITOR_HEADER) }).containsExactly("visitor1", "visitor2").inOrder()
    }

    @Test
    fun `a second bot check in a row is reported`() {
        answer = { 403 to "" }

        assertThat(searchProblem()).isEqualTo(YouTubeProblem.BLOCKED)
        assertThat(searches()).hasSize(2)
    }

    @Test
    fun `failures tell what is wrong`() {
        answer = { throw IOException("no route") }
        assertThat(searchProblem()).isEqualTo(YouTubeProblem.OFFLINE)
        answer = { 503 to "" }
        assertThat(searchProblem()).isEqualTo(YouTubeProblem.OFFLINE)
        answer = { 400 to "{}" }
        assertThat(searchProblem()).isEqualTo(YouTubeProblem.CHANGED)
        answer = { 200 to "<html></html>" }
        assertThat(searchProblem()).isEqualTo(YouTubeProblem.CHANGED)
    }

    @Test
    fun `the visitor outlives the process`() = runBlocking<Unit> {
        assertThat(client.visitorData()).isEqualTo("visitor1")

        assertThat(client().visitorData()).isEqualTo("visitor1")
        assertThat(visitors).isEqualTo(1)
    }

    @Test
    fun `the visitor is replaced four times in ten minutes at most`() = runBlocking<Unit> {
        repeat(6) { client.refreshVisitorData() }
        assertThat(client.visitorData()).isEqualTo("visitor4")

        now += InnerTubeClient.REPLACEMENT_WINDOW_MS
        assertThat(client.refreshVisitorData()).isEqualTo("visitor5")
    }

    @Test
    fun `nothing is sent while the beta is off, whatever was started before`() = runBlocking<Unit> {
        client.visitorData()
        requests.clear()
        isEnabled = false

        assertThat(searchProblem()).isEqualTo(YouTubeProblem.UNAVAILABLE)
        assertThrows<YouTubeException> { runBlocking { client.refreshVisitorData() } }
        assertThat(requests).isEmpty()
    }

    @Test
    fun `home is asked for once`() = runBlocking<Unit> {
        answer = { 200 to resource("home") }

        val first = catalog.home()

        assertThat(catalog.home()).isSameInstanceAs(first)
        assertThat(requests.count { it.url.encodedPath.endsWith("/browse") }).isEqualTo(1)
    }

    @Test
    fun `an album stays usable when its recordings can't be loaded`() = runBlocking<Unit> {
        var pages = 0
        answer = { if (pages++ == 0) 200 to resource("album") else 503 to "" }

        val album = catalog.collection("MPREb_7ltM34kr0mH")

        assertThat(pages).isEqualTo(2)
        assertThat(album.tracks.map { it.videoId }).contains("FGBhQbmPwH8")
    }

    @Test
    fun `only languages YouTube knows are asked for`() {
        fun language(tag: String) = innerTubeLanguage(Locale.forLanguageTag(tag))

        assertThat(language("de-AT")).isEqualTo("de")
        assertThat(language("pt-BR")).isEqualTo("pt-BR")
        assertThat(language("zh-Hans-CN")).isEqualTo("zh-CN")
        assertThat(language("zh-Hant-TW")).isEqualTo("zh-TW")
        assertThat(language("nn-NO")).isEqualTo("no")
        assertThat(language("eo")).isEqualTo("en")
    }

    private fun searches() = requests.filter { it.url.encodedPath.endsWith("/search") }

    private fun searchProblem(): YouTubeProblem = assertThrows<YouTubeException> {
        runBlocking { catalog.search("kendrick lamar", YouTubeSearchFilter.SONGS) }
    }.problem

    private fun client(): InnerTubeClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val (code, body) = if (request.url.encodedPath.endsWith("/visitor_id")) {
                200 to """{"responseContext":{"visitorData":"visitor${++visitors}"}}"""
            } else {
                answer(request)
            }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_2)
                .code(code)
                .message("")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        return InnerTubeClient({ http }, { File(directory, "visitor") }, { now }, { isEnabled })
    }

    private fun resource(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/youtube/$name.json")).use { it.reader().readText() }

    private companion object {
        const val VISITOR_HEADER = "X-Goog-Visitor-Id"
    }
}
