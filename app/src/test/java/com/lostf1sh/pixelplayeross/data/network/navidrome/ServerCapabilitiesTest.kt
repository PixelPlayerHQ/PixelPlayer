package com.lostf1sh.pixelplayeross.data.network.navidrome

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer.Companion.failed
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer.Companion.http
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer.Companion.ok
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test
import java.time.Instant

class ServerCapabilitiesTest {

    private val server = FakeSubsonicServer()

    private fun service() = NavidromeApiService(server.client).apply {
        setCredentials(NavidromeCredentials("https://music.example", "alice", "sesame"))
    }

    private fun extension(name: String, vararg versions: Int) =
        JSONObject().put("name", name).put("versions", JSONArray(versions.toList()))

    private fun navidromePing(serverVersion: String): FakeSubsonicServer.Reply = ok {
        put("type", "navidrome")
        put("serverVersion", serverVersion)
        put("openSubsonic", true)
    }

    private val navidromeExtensions = ok {
        put(
            "openSubsonicExtensions",
            JSONArray()
                .put(extension("formPost", 1))
                .put(extension("songLyrics", 1, 2))
                .put(extension("playbackReport", 1))
        )
    }

    @Test
    fun `supports checks extension name and minimum version`() {
        val capabilities = ServerCapabilities(
            openSubsonic = true,
            extensions = mapOf("songLyrics" to listOf(1, 2), "formPost" to listOf(1))
        )

        assertThat(capabilities.supports("songLyrics")).isTrue()
        assertThat(capabilities.supports("songLyrics", minVersion = 2)).isTrue()
        assertThat(capabilities.supports("formPost", minVersion = 2)).isFalse()
        assertThat(capabilities.supports("transcodeOffset")).isFalse()
    }

    @Test
    fun `capabilities survive a persistence round trip`() {
        val capabilities = ServerCapabilities(
            openSubsonic = true,
            type = "gonic",
            serverVersion = "0.16.4",
            apiVersion = "1.16.1",
            extensions = mapOf("formPost" to listOf(1), "songLyrics" to listOf(1, 2))
        )

        assertThat(ServerCapabilities.fromJson(capabilities.toJson())).isEqualTo(capabilities)
        assertThat(ServerCapabilities.fromJson("not json")).isNull()
        assertThat(ServerCapabilities.fromJson(null)).isNull()
    }

    @Test
    fun `capabilities are fetched once, cached, persisted and refreshed on a new server version`() = runTest {
        server.on("ping", navidromePing("0.53.0"), navidromePing("0.54.0"))
        server.on("getOpenSubsonicExtensions", navidromeExtensions)
        server.on("getScanStatus", ok {
            put("serverVersion", "0.54.0")
            put("scanStatus", JSONObject().put("scanning", false))
        })
        val api = service()
        val persisted = mutableListOf<ServerCapabilities>()
        api.onCapabilitiesChanged = { persisted += it }

        val first = api.serverCapabilities().getOrThrow()
        api.serverCapabilities()

        assertThat(first.serverType).isEqualTo(SubsonicServerType.NAVIDROME)
        assertThat(first.serverVersion).isEqualTo("0.53.0")
        assertThat(first.lyricsSource).isEqualTo(SubsonicLyricsSource.STRUCTURED_ENHANCED)
        assertThat(api.supports(OpenSubsonicExtension.FORM_POST)).isTrue()
        assertThat(server.requestsTo("ping")).hasSize(1)
        assertThat(persisted).containsExactly(first)

        api.getScanStatus()
        val refreshed = api.serverCapabilities().getOrThrow()

        assertThat(refreshed.serverVersion).isEqualTo("0.54.0")
        assertThat(server.requestsTo("getOpenSubsonicExtensions")).hasSize(2)
        assertThat(persisted).hasSize(2)
    }

    @Test
    fun `legacy server without openSubsonic gets no extensions and every fallback`() = runTest {
        server.on("ping", ok())
        server.on("getLyrics", ok {
            put("lyrics", JSONObject().put("artist", "A").put("title", "T").put("value", "first\nsecond"))
        })
        server.on("scrobble", ok())
        server.on("savePlayQueue", ok())
        val api = service()

        val capabilities = api.serverCapabilities().getOrThrow()
        val lyrics = api.getSongLyrics("s1", artist = "A", title = "T").getOrThrow()
        api.reportNowPlaying("s1", positionMs = 0, state = "playing")
        api.reportNowPlaying("s1", positionMs = 10, state = "paused")
        api.savePlayQueueState(listOf("s1", "s2"), currentIndex = 1, positionMs = 500)

        assertThat(capabilities.openSubsonic).isFalse()
        assertThat(capabilities.extensions).isEmpty()
        assertThat(capabilities.serverType).isEqualTo(SubsonicServerType.LEGACY)
        assertThat(capabilities.librarySync).isEqualTo(SubsonicLibrarySyncStrategy.AlbumWalk)
        assertThat(capabilities.authMethods).doesNotContain(NavidromeAuthMethod.API_KEY)
        assertThat(server.requestsTo("getOpenSubsonicExtensions")).isEmpty()
        assertThat(server.requestsTo("getLyricsBySongId")).isEmpty()
        assertThat(lyrics.single().synced).isFalse()
        assertThat(lyrics.single().lines.map { it.value }).containsExactly("first", "second").inOrder()
        assertThat(server.requestsTo("reportPlayback")).isEmpty()
        assertThat(server.requestsTo("scrobble").single().param("submission")).isEqualTo("false")
        assertThat(server.requestsTo("savePlayQueue").single().param("current")).isEqualTo("s2")
        assertThat(server.requestsTo("savePlayQueueByIndex")).isEmpty()
    }

    @Test
    fun `missing structured lyrics endpoint falls back to legacy lyrics and is remembered`() = runTest {
        server.on("ping", navidromePing("0.53.0"))
        server.on("getOpenSubsonicExtensions", navidromeExtensions)
        server.on("getLyricsBySongId", http(404))
        server.on("getLyrics", ok { put("lyrics", JSONObject().put("value", "words")) })
        val api = service()

        api.getSongLyrics("s1", "A", "T")
        val second = api.getSongLyrics("s1", "A", "T").getOrThrow()

        assertThat(second.single().text).isEqualTo("words")
        assertThat(server.requestsTo("getLyricsBySongId")).hasSize(1)
        assertThat(server.requestsTo("getLyricsBySongId").single().param("enhanced")).isEqualTo("true")
    }

    @Test
    fun `missing reportPlayback falls back to a now-playing scrobble`() = runTest {
        server.on("ping", navidromePing("0.53.0"))
        server.on("getOpenSubsonicExtensions", navidromeExtensions)
        server.on("reportPlayback", http(501))
        server.on("scrobble", ok())
        val api = service()

        assertThat(api.reportNowPlaying("s1", positionMs = 0, state = "starting").isSuccess).isTrue()
        api.reportNowPlaying("s1", positionMs = 0, state = "playing")

        assertThat(server.requestsTo("reportPlayback")).hasSize(1)
        assertThat(server.requestsTo("scrobble")).hasSize(2)
    }

    @Test
    fun `openSubsonic server without the extensions endpoint reports no extensions`() = runTest {
        server.on("ping", ok { put("openSubsonic", true).put("type", "lms") })
        server.on("getOpenSubsonicExtensions", failed(0, "Unknown method"))

        val capabilities = service().serverCapabilities().getOrThrow()

        assertThat(capabilities.openSubsonic).isTrue()
        assertThat(capabilities.extensions).isEmpty()
        assertThat(capabilities.serverType).isEqualTo(SubsonicServerType.LMS)
    }

    @Test
    fun `probe reads capabilities without credentials`() = runTest {
        server.on("ping", FakeSubsonicServer.Reply(200, JSONObject().put(
            "subsonic-response",
            JSONObject().put("status", "failed").put("openSubsonic", true).put("type", "lms")
                .put("error", JSONObject().put("code", 10).put("message", "Required parameter is missing"))
        ).toString()))
        server.on("getOpenSubsonicExtensions", ok {
            put("openSubsonicExtensions", JSONArray().put(extension("apiKeyAuthentication", 1)))
        })

        val capabilities = NavidromeApiService(server.client).probeServer("https://lms.example").getOrThrow()

        assertThat(capabilities.authMethods).contains(NavidromeAuthMethod.API_KEY)
        assertThat(server.requests.all { it.param("u") == null && it.param("t") == null }).isTrue()
    }

    @Test
    fun `server type selects the library listing strategy`() {
        fun syncFor(type: String?, openSubsonic: Boolean = true) =
            ServerCapabilities(openSubsonic = openSubsonic, type = type).librarySync

        assertThat(syncFor("gonic")).isEqualTo(
            SubsonicLibrarySyncStrategy.SearchAll(SubsonicSearchAllQuery.QUOTED, fallbackQuery = null, stableOrder = false)
        )
        assertThat(syncFor("nextcloud music")).isEqualTo(
            SubsonicLibrarySyncStrategy.SearchAll(SubsonicSearchAllQuery.EMPTY, SubsonicSearchAllQuery.QUOTED)
        )
        assertThat(syncFor("navidrome")).isEqualTo(
            SubsonicLibrarySyncStrategy.SearchAll(SubsonicSearchAllQuery.QUOTED, SubsonicSearchAllQuery.EMPTY)
        )
        assertThat(syncFor(null, openSubsonic = false)).isEqualTo(SubsonicLibrarySyncStrategy.AlbumWalk)
    }

    @Test
    fun `retry-after accepts seconds and http dates`() {
        val now = Instant.parse("2026-01-01T00:00:00Z")

        assertThat(parseRetryAfterSeconds("5", now)).isEqualTo(5L)
        assertThat(parseRetryAfterSeconds("Thu, 01 Jan 2026 00:00:10 GMT", now)).isEqualTo(10L)
        assertThat(parseRetryAfterSeconds("soon", now)).isNull()
        assertThat(parseRetryAfterSeconds(null, now)).isNull()
    }
}
