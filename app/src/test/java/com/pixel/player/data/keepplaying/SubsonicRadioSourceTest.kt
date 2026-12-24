package com.pixel.player.data.keepplaying

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.network.navidrome.FakeSubsonicServer
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.failed
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.http
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.ok
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.OpenSubsonicExtension
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.network.navidrome.endpoint
import com.pixel.player.data.network.navidrome.param
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test

class SubsonicRadioSourceTest {

    private val server = FakeSubsonicServer()

    private fun source(vararg extensions: String): BoundSource {
        val api = NavidromeApiService(server.client).apply {
            setCredentials(
                NavidromeCredentials("https://music.example", "alice", "sesame"),
                NavidromeAuthMethod.TOKEN,
                ServerCapabilities(
                    openSubsonic = true,
                    type = "navidrome",
                    serverVersion = "0.55.0",
                    extensions = extensions.associateWith { listOf(1) }
                )
            )
        }
        return BoundSource(api)
    }

    private fun songs(container: String, vararg ids: String) = ok {
        put(container, JSONObject().put("song", JSONArray(ids.map { JSONObject().put("id", it).put("title", "Song $it") })))
    }

    private val seed = SubsonicRadioSeed(songId = "seed", artistId = "ar1", artistName = "Artist", genre = "Rock")

    @Test
    fun `falls back step by step until there are enough songs`() = runTest {
        server.on("getSimilarSongs2", songs("similarSongs2"))
        server.on("getSimilarSongs", songs("similarSongs", "a", "seed"))
        server.on("getTopSongs", songs("topSongs", "a", "b", "c"))
        server.on("getRandomSongs", songs("randomSongs", "d"))

        val result = source().similarTo(seed, accept = { true }, isEnough = { it.size >= 3 })

        assertThat(result.map { it.song.id }).containsExactly("a", "b", "c").inOrder()
        // "a" is also a top song, but the similar list had it first.
        assertThat(result.filter { it.isSimilar }.map { it.song.id }).containsExactly("a")
        assertThat(server.requests.map { it.endpoint })
            .containsExactly("getSimilarSongs2", "getSimilarSongs", "getTopSongs").inOrder()
        assertThat(server.requestsTo("getSimilarSongs2").single().param("id")).isEqualTo("ar1")
        assertThat(server.requestsTo("getSimilarSongs").single().param("id")).isEqualTo("seed")
    }

    @Test
    fun `random songs of the genre come last and rejected songs are left out`() = runTest {
        server.on("getSimilarSongs2", songs("similarSongs2", "notInLibrary"))
        server.on("getSimilarSongs", failed(70, "not found"))
        server.on("getTopSongs", songs("topSongs"))
        server.on("getRandomSongs", songs("randomSongs", "r1", "r2"))

        val result = source().similarTo(
            seed,
            accept = { it.id != "notInLibrary" },
            isEnough = { it.size >= 5 },
        )

        assertThat(result.map { it.song.id }).containsExactly("r1", "r2").inOrder()
        assertThat(result.any { it.isSimilar }).isFalse()
        assertThat(server.requestsTo("getRandomSongs").single().param("genre")).isEqualTo("Rock")
    }

    @Test
    fun `top songs go by artist id when the server supports it, by name otherwise`() = runTest {
        server.on("getSimilarSongs2", songs("similarSongs2"))
        server.on("getSimilarSongs", songs("similarSongs"))
        server.on("getTopSongs", songs("topSongs", "t"))
        server.on("getRandomSongs", songs("randomSongs"))

        source(OpenSubsonicExtension.TOP_SONGS_BY_ARTIST_ID).similarTo(seed, { true }, { it.isNotEmpty() })
        source().similarTo(seed, { true }, { it.isNotEmpty() })

        val (byId, byName) = server.requestsTo("getTopSongs")
        assertThat(byId.param("id")).isEqualTo("ar1")
        assertThat(byId.param("artist")).isNull()
        assertThat(byName.param("artist")).isEqualTo("Artist")
    }

    @Test
    fun `without an artist id or genre those steps are skipped`() = runTest {
        server.on("getSimilarSongs", songs("similarSongs"))
        server.on("getTopSongs", songs("topSongs", "t"))

        val result = source().similarTo(
            SubsonicRadioSeed(songId = "seed", artistId = null, artistName = "Artist", genre = null),
            accept = { true },
            isEnough = { it.size >= 10 },
        )

        assertThat(result.map { it.song.id }).containsExactly("t")
        assertThat(server.requestsTo("getSimilarSongs2")).isEmpty()
        assertThat(server.requestsTo("getRandomSongs")).isEmpty()
    }

    @Test
    fun `an endpoint the server lacks is not asked again`() = runTest {
        server.on("getSimilarSongs2", http(404))
        server.on("getSimilarSongs", http(501))
        server.on("getTopSongs", songs("topSongs"))
        server.on("getRandomSongs", songs("randomSongs", "r"))
        val source = source()

        source.similarTo(seed, { true }, { it.size >= 5 })
        source.similarTo(seed, { true }, { it.size >= 5 })

        assertThat(server.requestsTo("getSimilarSongs2")).hasSize(1)
        assertThat(server.requestsTo("getSimilarSongs")).hasSize(1)
        assertThat(server.requestsTo("getRandomSongs")).hasSize(2)
    }

    @Test
    fun `a rejected login stops the chain`() = runTest {
        server.on("getSimilarSongs2", failed(40, "Wrong username or password"))

        val result = source().similarTo(seed, { true }, { false })

        assertThat(result).isEmpty()
        assertThat(server.requests).hasSize(1)
    }

    /** The source with the API client of the seed's account, as the engine passes it. */
    private class BoundSource(private val api: NavidromeApiService) {
        private val source = SubsonicRadioSource()

        suspend fun similarTo(
            seed: SubsonicRadioSeed,
            accept: (com.pixel.player.data.navidrome.model.NavidromeSong) -> Boolean,
            isEnough: (List<SubsonicRadioPick>) -> Boolean,
        ) = source.similarTo(api, seed, accept, isEnough)
    }
}
