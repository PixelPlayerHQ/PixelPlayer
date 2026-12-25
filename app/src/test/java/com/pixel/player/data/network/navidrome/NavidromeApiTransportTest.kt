package com.pixel.player.data.network.navidrome

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.failed
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.http
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.ok
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test

class NavidromeApiTransportTest {

    private val server = FakeSubsonicServer()

    private fun service(
        method: NavidromeAuthMethod = NavidromeAuthMethod.TOKEN,
        capabilities: ServerCapabilities? = null
    ) = NavidromeApiService(server.client).apply {
        setCredentials(NavidromeCredentials("https://music.example", "alice", "sesame"), method, capabilities)
    }

    private fun capabilities(vararg extensions: Pair<String, List<Int>>) =
        ServerCapabilities(openSubsonic = true, type = "navidrome", serverVersion = "0.53.0", extensions = mapOf(*extensions))

    @Test
    fun `repeatable ids are sent as separate GET query parameters`() = runTest {
        server.on("star", ok())

        val result = service().star(ids = listOf("a", "b"), albumIds = listOf("c"))

        assertThat(result.isSuccess).isTrue()
        val request = server.requests.single()
        assertThat(request.method).isEqualTo("GET")
        assertThat(request.paramValues("id")).containsExactly("a", "b").inOrder()
        assertThat(request.paramValues("albumId")).containsExactly("c")
        assertThat(request.param("c")).isEqualTo(NavidromeApiService.CLIENT_NAME)
        assertThat(request.param("f")).isEqualTo("json")
    }

    @Test
    fun `formPost servers get every parameter in a form body`() = runTest {
        server.on("savePlayQueue", ok())
        val api = service(capabilities = capabilities(OpenSubsonicExtension.FORM_POST to listOf(1)))

        api.savePlayQueue(listOf("s1", "s2", "s1"), currentId = "s2", positionMs = 1500)

        val request = server.requests.single()
        assertThat(request.method).isEqualTo("POST")
        assertThat(request.url.querySize).isEqualTo(0)
        assertThat(request.paramValues("id")).containsExactly("s1", "s2", "s1").inOrder()
        assertThat(request.param("current")).isEqualTo("s2")
        assertThat(request.param("position")).isEqualTo("1500")
        assertThat(request.param("u")).isEqualTo("alice")
        val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
        assertThat(body).contains("id=s1&id=s2&id=s1")
    }

    private val longQueue = List(400) { "song-id-with-some-length-$it" }

    @Test
    fun `a request too long for a URL goes out as a form POST the server never announced`() = runTest {
        server.on("savePlayQueue", ok())
        val api = service()

        assertThat(api.savePlayQueue(longQueue, currentId = longQueue[0], positionMs = 0).isSuccess).isTrue()
        assertThat(api.savePlayQueue(longQueue.take(3), currentId = longQueue[0], positionMs = 0).isSuccess).isTrue()

        val (long, short) = server.requests
        assertThat(long.method).isEqualTo("POST")
        assertThat(long.url.querySize).isEqualTo(0)
        assertThat(long.paramValues("id")).isEqualTo(longQueue)
        assertThat(short.method).isEqualTo("GET")
    }

    @Test
    fun `an endpoint that refuses the form POST gets the long GET from then on`() = runTest {
        // It ignores the body, so it misses every parameter, also the one that asks for JSON.
        val refusal = """<?xml version="1.0"?><subsonic-response xmlns="http://subsonic.org/restapi" status="failed" """ +
            """version="1.16.1"><error code="10" message="Required parameter is missing"/></subsonic-response>"""
        server.on("savePlayQueue", FakeSubsonicServer.Reply(200, refusal), ok())
        val api = service()

        repeat(2) {
            assertThat(api.savePlayQueue(longQueue, currentId = longQueue[0], positionMs = 0).isSuccess).isTrue()
        }

        assertThat(server.requests.map { it.method }).containsExactly("POST", "GET", "GET").inOrder()
        assertThat(server.requests.last().paramValues("id")).isEqualTo(longQueue)
        assertThat(api.isEndpointMissing("savePlayQueue")).isFalse()
    }

    @Test
    fun `an unreadable answer to a long form POST is not sent again`() = runTest {
        // The server took the playlist, but the answer was cut off.
        server.on("createPlaylist", FakeSubsonicServer.Reply(200, """{"subsonic-response":{"status":"ok","""))

        assertThat(service().createPlaylist("Mix", longQueue).isFailure).isTrue()

        assertThat(server.requests).hasSize(1)
    }

    @Test
    fun `subsonic failure inside HTTP 200 becomes SubsonicException`() = runTest {
        server.on("getSong", failed(70, "Song not found"))

        val error = service().getSong("x").exceptionOrNull()

        assertThat(error).isInstanceOf(SubsonicException::class.java)
        assertThat((error as SubsonicException).code).isEqualTo(70)
        assertThat(error.serverMessage).isEqualTo("Song not found")
    }

    @Test
    fun `HTTP 429 with a short Retry-After is retried`() = runTest {
        server.on("getScanStatus", http(429, mapOf("Retry-After" to "2")), ok {
            put("scanStatus", JSONObject().put("scanning", false).put("count", 42))
        })

        val status = service().getScanStatus().getOrThrow()

        assertThat(status.count).isEqualTo(42L)
        assertThat(server.requests).hasSize(2)
    }

    @Test
    fun `HTTP 429 with a long Retry-After fails with the wait`() = runTest {
        server.on("getScanStatus", http(429, mapOf("Retry-After" to "120")))

        val error = service().getScanStatus().exceptionOrNull()

        assertThat(error).isInstanceOf(HttpStatusException::class.java)
        assertThat((error as HttpStatusException).status).isEqualTo(429)
        assertThat(error.retryAfterSeconds).isEqualTo(120L)
        assertThat(server.requests).hasSize(1)
    }

    @Test
    fun `HTTP 429 retries are bounded`() = runTest {
        server.on("ping", http(429))

        val error = service().ping().exceptionOrNull()

        assertThat((error as HttpStatusException).status).isEqualTo(429)
        assertThat(server.requests).hasSize(1 + NavidromeApiService.MAX_RATE_LIMIT_RETRIES)
    }

    @Test
    fun `server errors fail typed without retry or parsing`() = runTest {
        server.on("ping", http(503))

        val error = service().ping().exceptionOrNull()

        assertThat(error).isInstanceOf(HttpStatusException::class.java)
        assertThat((error as HttpStatusException).status).isEqualTo(503)
        assertThat(error.retryAfterSeconds).isNull()
        assertThat(server.requests).hasSize(1)
    }

    @Test
    fun `wrong credentials are not retried`() = runTest {
        server.on("ping", failed(40, "Wrong username or password"))

        val error = service().ping().exceptionOrNull() as SubsonicException

        assertThat(error.isAuthenticationFailure).isTrue()
        assertThat(server.requests).hasSize(1)
    }

    @Test
    fun `error 41 switches to password auth once and reports it`() = runTest {
        server.on("ping", failed(41, "Token authentication not supported for LDAP users."), ok())
        val api = service()
        var reported: NavidromeAuthMethod? = null
        api.onAuthMethodChanged = { reported = it }

        assertThat(api.ping().isSuccess).isTrue()

        assertThat(server.requests).hasSize(2)
        assertThat(server.requests[1].param("p")).isEqualTo("enc:736573616d65")
        assertThat(server.requests[1].param("t")).isNull()
        assertThat(api.activeAuthMethod).isEqualTo(NavidromeAuthMethod.PASSWORD)
        assertThat(reported).isEqualTo(NavidromeAuthMethod.PASSWORD)
    }

    @Test
    fun `api key auth sends only apiKey without username`() = runTest {
        server.on("ping", ok())

        service(method = NavidromeAuthMethod.API_KEY).ping()

        val request = server.requests.single()
        assertThat(request.param("apiKey")).isEqualTo("sesame")
        assertThat(request.param("u")).isNull()
        assertThat(request.param("t")).isNull()
        assertThat(request.param("p")).isNull()
    }

    @Test
    fun `search3 song paging suppresses artists and albums and pages songs`() = runTest {
        server.on("search3", ok {
            put(
                "searchResult3",
                JSONObject().put("song", JSONArray().put(JSONObject().put("id", "s1").put("title", "One")))
            )
        })
        val api = service()

        val songs = api.search3Songs(
            query = SubsonicSearchAllQuery.QUOTED.value,
            songCount = 500,
            songOffset = 1000,
            musicFolderId = "3"
        ).getOrThrow()
        api.search3Songs(SubsonicSearchAllQuery.EMPTY.value, songCount = 500)

        assertThat(songs.map { it.id }).containsExactly("s1")
        val first = server.requests[0]
        assertThat(first.param("query")).isEqualTo("\"\"")
        assertThat(first.param("artistCount")).isEqualTo("0")
        assertThat(first.param("albumCount")).isEqualTo("0")
        assertThat(first.param("songCount")).isEqualTo("500")
        assertThat(first.param("songOffset")).isEqualTo("1000")
        assertThat(first.param("musicFolderId")).isEqualTo("3")
        assertThat(first.url.encodedQuery).contains("query=%22%22")
        assertThat(server.requests[1].param("query")).isEqualTo("")
        assertThat(server.requests[1].param("songOffset")).isEqualTo("0")
    }

    @Test
    fun `stream url sends transcode options and timeOffset only when supported`() {
        val plain = service().getStreamUrl("s1", maxBitRate = 320, format = "opus", timeOffsetSeconds = 30)
        val withOffset = service(capabilities = capabilities(OpenSubsonicExtension.TRANSCODE_OFFSET to listOf(1)))
            .getStreamUrl("s1", timeOffsetSeconds = 30)

        assertThat(plain).contains("maxBitRate=320")
        assertThat(plain).contains("format=opus")
        assertThat(plain).doesNotContain("timeOffset")
        assertThat(withOffset).contains("timeOffset=30")
    }

    @Test
    fun `index-based play queue endpoints degrade to legacy id-based endpoints when unsupported`() = runTest {
        server.on("savePlayQueueByIndex", http(404))
        server.on("savePlayQueue", ok())
        server.on("getPlayQueueByIndex", http(501))
        server.on("getPlayQueue", ok {
            put(
                "playQueue",
                JSONObject()
                    .put("current", "s2")
                    .put("position", 1200)
                    .put("entry", JSONArray().put(JSONObject().put("id", "s1")).put(JSONObject().put("id", "s2")))
            )
        })
        val api = service(capabilities = capabilities(OpenSubsonicExtension.INDEX_BASED_QUEUE to listOf(1)))

        assertThat(api.savePlayQueueState(listOf("s1", "s2"), currentIndex = 1, positionMs = 1200).isSuccess).isTrue()
        assertThat(server.requestsTo("savePlayQueue").single().param("current")).isEqualTo("s2")

        val loaded = api.loadPlayQueueState().getOrThrow()
        assertThat(loaded?.currentIndex).isEqualTo(1)
        assertThat(loaded?.positionMs).isEqualTo(1200L)
        assertThat(api.isEndpointMissing("savePlayQueueByIndex")).isTrue()
        assertThat(api.isEndpointMissing("getPlayQueueByIndex")).isTrue()
    }
}
