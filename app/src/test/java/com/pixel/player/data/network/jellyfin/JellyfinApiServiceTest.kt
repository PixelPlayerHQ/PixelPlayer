package com.pixel.player.data.network.jellyfin

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.jellyfin.model.JellyfinCredentials
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.http
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.items
import com.pixel.player.data.network.jellyfin.FakeJellyfinServer.Companion.webPage
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.json.JSONException
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class JellyfinApiServiceTest {

    @TempDir
    lateinit var directory: File

    private val server = FakeJellyfinServer { items(emptyList()) }

    private fun signedInApi() = server.api().apply {
        setCredentials(
            JellyfinCredentials("https://jf.example", "alice", "", accessToken = "token", userId = "user")
        )
    }

    @Test
    fun `a web page or an empty body with status 200 is a failure, not a crash`() = runTest {
        val api = signedInApi()

        server.answer = { webPage() }
        assertThat(api.getUserViews().exceptionOrNull()).isInstanceOf(JSONException::class.java)

        server.answer = { FakeJellyfinServer.Reply(200, "") }
        assertThat(api.getUserViews().exceptionOrNull()).isInstanceOf(JSONException::class.java)
    }

    @Test
    fun `an answer without an item list doesn't read as an empty one`() = runTest {
        val api = signedInApi()
        server.answer = { FakeJellyfinServer.Reply(200, """{"status":"ok"}""") }

        assertThat(api.getPlaylists().isFailure).isTrue()
        assertThat(api.getMusicItems().isFailure).isTrue()
        assertThat(api.getFavoriteAudioIds().isFailure).isTrue()

        // Counted, but not listed.
        server.answer = { items(emptyList(), total = 3) }
        assertThat(api.getPlaylists().isFailure).isTrue()
    }

    @Test
    fun `only reads tell whether the server still takes the token`() = runTest {
        val api = signedInApi()
        val reports = mutableListOf<Boolean>()
        api.onSessionChecked = { accepted -> reports += accepted }

        server.answer = { http(401) }
        api.markFavorite("song")
        assertThat(reports).isEmpty()

        api.getUserViews()
        server.answer = { http(503) }
        api.getUserViews()
        server.answer = { items(emptyList()) }
        api.getUserViews()

        assertThat(reports).containsExactly(false, true).inOrder()
    }

    @Test
    fun `a deletion refused with 401 is a missing right while the token still works`() = runTest {
        val api = signedInApi()
        server.answer = { request -> if (request.method == "DELETE") http(401) else items(emptyList()) }

        val refused = api.deleteItem("playlist").exceptionOrNull() as JellyfinHttpException
        assertThat(refused.statusCode).isEqualTo(403)

        server.answer = { http(401) }
        val expired = api.deleteItem("playlist").exceptionOrNull() as JellyfinHttpException
        assertThat(expired.statusCode).isEqualTo(401)
    }

    @Test
    fun `a playlist's list is only replaced when the server keeps every entry`() = runTest {
        val api = signedInApi()
        var version = "12.4.0"
        server.answer = { request ->
            when {
                request.url.encodedPath == "/System/Info/Public" -> FakeJellyfinServer.Reply(200, """{"Version":"$version"}""")
                request.method == "GET" -> FakeJellyfinServer.Reply(200, """{"ItemIds":["a","x","b","x"]}""")
                else -> FakeJellyfinServer.Reply(204, "")
            }
        }
        val current = listOf("a", "x", "b", "x")
        val reordered = listOf("x", "a", "x", "b")

        assertThat(api.replacePlaylistItems("p1", current, reordered).isSuccess).isTrue()
        val sent = server.requests.single { it.method == "POST" }
        val body = JSONObject(Buffer().also { sent.body!!.writeTo(it) }.readUtf8())
        assertThat(body.getJSONArray("Ids").toString()).isEqualTo("""["x","a","x","b"]""")
        server.requests.clear()

        // An entry this user can't see would be lost.
        val hidden = api.replacePlaylistItems("p1", listOf("a", "x", "x"), listOf("a", "x"))
        assertThat(hidden.exceptionOrNull()).isInstanceOf(JellyfinPlaylistNotReplaceableException::class.java)

        // Before Jellyfin 12 a list is taken without its repeated songs.
        version = "10.11.5"
        val repeated = api.replacePlaylistItems("p1", current, reordered)
        assertThat(repeated.exceptionOrNull()).isInstanceOf(JellyfinPlaylistNotReplaceableException::class.java)
        assertThat(server.requests.none { it.method == "POST" }).isTrue()

        assertThat(api.replacePlaylistItems("p1", current, listOf("a", "x", "b")).isSuccess).isTrue()
    }

    @Test
    fun `an install keeps its device id and two installs differ`() {
        val phone = File(directory, "phone")
        val tablet = File(directory, "tablet")

        val phoneId = JellyfinDeviceId.readOrCreate(phone)

        assertThat(phoneId).isNotEmpty()
        assertThat(JellyfinDeviceId.readOrCreate(phone)).isEqualTo(phoneId)
        assertThat(JellyfinDeviceId.readOrCreate(tablet)).isNotEqualTo(phoneId)
    }
}
