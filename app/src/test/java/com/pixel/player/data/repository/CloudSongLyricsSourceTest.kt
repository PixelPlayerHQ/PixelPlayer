package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.jellyfin.model.JellyfinCredentials
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.network.jellyfin.JellyfinApiService
import com.pixel.player.data.network.jellyfin.JellyfinDeviceId
import com.pixel.player.data.network.navidrome.FakeSubsonicServer
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.http
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.ok
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.param
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test

class CloudSongLyricsSourceTest {

    private val subsonic = FakeSubsonicServer()
    private val jellyfinRequests = mutableListOf<Request>()
    private var jellyfinReply: Pair<Int, String> = 404 to ""

    private val jellyfinClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            jellyfinRequests += request
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(jellyfinReply.first)
                .message("fake")
                .body(jellyfinReply.second.toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()

    private fun source(): CloudSongLyricsSource {
        val navidromeApi = NavidromeApiService(subsonic.client).apply {
            setCredentials(NavidromeCredentials("https://music.example", "alice", "sesame"))
        }
        val jellyfinApi = JellyfinApiService({ jellyfinClient }, JellyfinDeviceId { "test-device" }).apply {
            setCredentials(
                JellyfinCredentials("https://jf.example", "alice", "", accessToken = "token", userId = "user")
            )
        }
        val navidromeRepository = mockk<NavidromeRepository> { every { api } returns navidromeApi }
        val navidromeAccounts = mockk<NavidromeAccounts> { every { forSong(any()) } returns navidromeRepository }
        val jellyfinRepository = mockk<JellyfinRepository> { every { isLoggedIn } returns true }
        return CloudSongLyricsSource(
            offlineRepository = mockk(relaxed = true),
            navidromeAccounts = { navidromeAccounts },
            jellyfinRepository = { jellyfinRepository },
            jellyfinApi = jellyfinApi
        )
    }

    private fun navidromeServer() {
        subsonic.on("ping", ok {
            put("type", "navidrome")
            put("serverVersion", "0.56.0")
            put("openSubsonic", true)
        })
        subsonic.on("getOpenSubsonicExtensions", ok {
            put(
                "openSubsonicExtensions",
                JSONArray().put(JSONObject().put("name", "songLyrics").put("versions", JSONArray().put(1)))
            )
        })
    }

    private fun lyricsList(vararg entries: JSONObject) = ok {
        put("lyricsList", JSONObject().put("structuredLyrics", JSONArray(entries.toList())))
    }

    private fun song(
        title: String = "Song (Live)",
        navidromeId: String? = null,
        jellyfinId: String? = null
    ) = Song(
        id = "-42",
        title = title,
        artist = "Artist",
        artistId = -1L,
        album = "Album",
        albumId = -1L,
        path = "Artist/Album/song.flac",
        contentUriString = navidromeId?.let { "navidrome://$it" } ?: "jellyfin://$jellyfinId",
        albumArtUriString = null,
        duration = 180_000L,
        mimeType = "audio/flac",
        bitrate = null,
        sampleRate = null,
        navidromeId = navidromeId,
        jellyfinId = jellyfinId
    )

    @Test
    fun `navidrome synced lyrics are picked over unsynced ones`() = runTest {
        navidromeServer()
        subsonic.on(
            "getLyricsBySongId",
            lyricsList(
                JSONObject().put("lang", "xxx").put("synced", false)
                    .put("line", JSONArray().put(JSONObject().put("value", "Plain"))),
                JSONObject().put("lang", "eng").put("synced", true).put("offset", 100)
                    .put("line", JSONArray().put(JSONObject().put("start", 1_000).put("value", "Synced")))
            )
        )

        val lyrics = source().serverLyrics(song(navidromeId = "s1"))!!

        assertThat(subsonic.requestsTo("getLyricsBySongId").single().param("id")).isEqualTo("s1")
        assertThat(lyrics.synced!!.single().line).isEqualTo("Synced")
        assertThat(lyrics.synced!!.single().time).isEqualTo(900)
    }

    @Test
    fun `navidrome without lyrics does not ask legacy getLyrics with its subtitled title`() = runTest {
        navidromeServer()
        subsonic.on("getLyricsBySongId", lyricsList())

        val lyrics = source().serverLyrics(song(navidromeId = "s1"))

        assertThat(lyrics).isNull()
        assertThat(subsonic.requestsTo("getLyrics")).isEmpty()
    }

    @Test
    fun `navidrome with its lyrics endpoint gone falls back to legacy getLyrics`() = runTest {
        navidromeServer()
        subsonic.on("getLyricsBySongId", http(404))
        subsonic.on("getLyrics", ok { put("lyrics", JSONObject().put("value", "Legacy words")) })
        val source = source()

        source.serverLyrics(song(title = "Song", navidromeId = "s1"))
        val lyrics = source.serverLyrics(song(title = "Song", navidromeId = "s1"))!!

        assertThat(lyrics.plain).containsExactly("Legacy words")
        val legacy = subsonic.requestsTo("getLyrics").last()
        assertThat(legacy.param("title")).isEqualTo("Song")
        assertThat(legacy.param("artist")).isEqualTo("Artist")
    }

    @Test
    fun `server without OpenSubsonic gets legacy getLyrics with the song title`() = runTest {
        subsonic.on("ping", ok())
        subsonic.on("getLyrics", ok { put("lyrics", JSONObject().put("value", "First\nSecond")) })

        val lyrics = source().serverLyrics(song(title = "Song", navidromeId = "s1"))!!

        assertThat(lyrics.plain).containsExactly("First", "Second").inOrder()
        assertThat(subsonic.requestsTo("getLyricsBySongId")).isEmpty()
        assertThat(subsonic.requestsTo("getLyrics").single().param("title")).isEqualTo("Song")
    }

    @Test
    fun `jellyfin lyrics come from the item lyrics endpoint`() = runTest {
        jellyfinReply = 200 to JSONObject()
            .put("Metadata", JSONObject().put("IsSynced", true))
            .put("Lyrics", JSONArray().put(JSONObject().put("Text", "Line").put("Start", 20_000_000L)))
            .toString()

        val lyrics = source().serverLyrics(song(jellyfinId = "item-1"))!!

        assertThat(jellyfinRequests.single().url.encodedPath).isEqualTo("/Audio/item-1/Lyrics")
        assertThat(lyrics.synced!!.single().time).isEqualTo(2_000)
    }

    @Test
    fun `jellyfin 404 means no lyrics`() = runTest {
        jellyfinReply = 404 to ""

        assertThat(source().serverLyrics(song(jellyfinId = "item-1"))).isNull()
        assertThat(jellyfinRequests).hasSize(1)
    }

    @Test
    fun `signed out server is not asked`() = runTest {
        val signedOut = mockk<NavidromeAccounts> { every { forSong(any()) } returns null }
        val source = CloudSongLyricsSource(
            offlineRepository = mockk(relaxed = true),
            navidromeAccounts = { signedOut },
            jellyfinRepository = { mockk() },
            jellyfinApi = JellyfinApiService({ jellyfinClient }, JellyfinDeviceId { "test-device" })
        )

        assertThat(source.serverLyrics(song(navidromeId = "s1"))).isNull()
        assertThat(subsonic.requests).isEmpty()
    }
}
