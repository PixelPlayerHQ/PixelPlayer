package com.pixel.player.data.navidrome

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.network.navidrome.FakeSubsonicServer
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.failed
import com.pixel.player.data.network.navidrome.HttpStatusException
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.OpenSubsonicExtension
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.network.navidrome.SubsonicException
import com.pixel.player.data.stream.ServerUrlError
import com.pixel.player.data.stream.ServerUrlException
import kotlinx.coroutines.test.runTest
import org.json.JSONException
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class NavidromeLoginTest {

    private fun capabilities(
        type: String?,
        openSubsonic: Boolean = true,
        apiVersion: String? = "1.16.1",
        extensions: List<String> = emptyList()
    ) = ServerCapabilities(
        openSubsonic = openSubsonic,
        type = type,
        apiVersion = apiVersion,
        extensions = extensions.associateWith { listOf(1) }
    )

    @Nested
    inner class AuthMethodSelection {

        @Test
        fun `unknown server offers token and password with token preselected`() {
            assertThat(loginAuthMethods(null))
                .containsExactly(NavidromeAuthMethod.TOKEN, NavidromeAuthMethod.PASSWORD).inOrder()
            assertThat(recommendedAuthMethod(null)).isEqualTo(NavidromeAuthMethod.TOKEN)
        }

        @Test
        fun `api key is offered only when the server lists apiKeyAuthentication`() {
            val navidrome = capabilities("navidrome", extensions = listOf(OpenSubsonicExtension.API_KEY_AUTHENTICATION))
            val gonicWithoutKeys = capabilities("gonic")

            assertThat(loginAuthMethods(navidrome)).contains(NavidromeAuthMethod.API_KEY)
            assertThat(recommendedAuthMethod(navidrome)).isEqualTo(NavidromeAuthMethod.TOKEN)
            assertThat(loginAuthMethods(gonicWithoutKeys)).doesNotContain(NavidromeAuthMethod.API_KEY)
        }

        @Test
        fun `lms preselects its api key`() {
            val lms = capabilities("lms", extensions = listOf(OpenSubsonicExtension.API_KEY_AUTHENTICATION))

            assertThat(recommendedAuthMethod(lms)).isEqualTo(NavidromeAuthMethod.API_KEY)
        }

        @Test
        fun `lms without the api key extension falls back to token`() {
            assertThat(recommendedAuthMethod(capabilities("lms"))).isEqualTo(NavidromeAuthMethod.TOKEN)
        }

        @Test
        fun `nextcloud music preselects password because it rejects tokens`() {
            assertThat(recommendedAuthMethod(capabilities("nextcloud music")))
                .isEqualTo(NavidromeAuthMethod.PASSWORD)
        }

        @Test
        fun `legacy subsonic preselects token`() {
            val legacy = capabilities(type = null, openSubsonic = false)

            assertThat(loginAuthMethods(legacy))
                .containsExactly(NavidromeAuthMethod.TOKEN, NavidromeAuthMethod.PASSWORD)
            assertThat(recommendedAuthMethod(legacy)).isEqualTo(NavidromeAuthMethod.TOKEN)
        }

        @Test
        fun `a method the user picked survives a new probe that still offers it`() {
            val navidrome = capabilities("navidrome")

            assertThat(authMethodAfterProbe(navidrome, NavidromeAuthMethod.PASSWORD, chosenByUser = true))
                .isEqualTo(NavidromeAuthMethod.PASSWORD)
        }

        @Test
        fun `a picked api key is replaced when the new server has no api keys`() {
            val gonic = capabilities("gonic")

            assertThat(authMethodAfterProbe(gonic, NavidromeAuthMethod.API_KEY, chosenByUser = true))
                .isEqualTo(NavidromeAuthMethod.TOKEN)
        }

        @Test
        fun `without a user choice the recommendation follows the server`() {
            val lms = capabilities("lms", extensions = listOf(OpenSubsonicExtension.API_KEY_AUTHENTICATION))

            assertThat(authMethodAfterProbe(lms, NavidromeAuthMethod.TOKEN, chosenByUser = false))
                .isEqualTo(NavidromeAuthMethod.API_KEY)
        }

        @Test
        fun `api key login needs no username but token login does`() {
            val apiKey = NavidromeLoginRequest("https://lms.example", "", "key", NavidromeAuthMethod.API_KEY)
            val token = NavidromeLoginRequest("https://music.example", " ", "pw", NavidromeAuthMethod.TOKEN)

            assertThat(apiKey.isComplete).isTrue()
            assertThat(token.isComplete).isFalse()
        }
    }

    @Nested
    inner class CredentialRestore {

        @Test
        fun `token credentials restore with token auth`() {
            val stored = NavidromeStoredAccount.restore("https://music.example", "alice", "pw", "TOKEN", null)

            assertThat(stored?.authMethod).isEqualTo(NavidromeAuthMethod.TOKEN)
            assertThat(stored?.credentials).isEqualTo(NavidromeCredentials("https://music.example", "alice", "pw"))
        }

        @Test
        fun `password credentials restore with password auth`() {
            val stored = NavidromeStoredAccount.restore("https://nc.example/apps/music/subsonic", "bob", "pw", "PASSWORD", null)

            assertThat(stored?.authMethod).isEqualTo(NavidromeAuthMethod.PASSWORD)
        }

        @Test
        fun `api key credentials restore without a username`() {
            val stored = NavidromeStoredAccount.restore("https://lms.example", "", "key", "API_KEY", null)

            assertThat(stored?.authMethod).isEqualTo(NavidromeAuthMethod.API_KEY)
            val record = NavidromeAccountRecord(stored!!.credentials, stored.authMethod, stored.capabilities)
            assertThat(record.toSummary().displayName).isEqualTo("lms.example")
        }

        @Test
        fun `token credentials without a username are not restored`() {
            assertThat(NavidromeStoredAccount.restore("https://music.example", "", "pw", "TOKEN", null)).isNull()
        }

        @Test
        fun `a missing secret is not restored for any method`() {
            NavidromeAuthMethod.entries.forEach { method ->
                assertThat(NavidromeStoredAccount.restore("https://music.example", "alice", "", method.name, null)).isNull()
            }
        }

        @Test
        fun `credentials saved before auth methods were stored restore as token`() {
            val stored = NavidromeStoredAccount.restore("https://music.example", "alice", "pw", null, null)

            assertThat(stored?.authMethod).isEqualTo(NavidromeAuthMethod.TOKEN)
        }

        @Test
        fun `plain http to a remote host is restored`() {
            val stored = NavidromeStoredAccount.restore("http://music.example.com", "alice", "pw", "TOKEN", null)

            assertThat(stored?.credentials?.normalizedServerUrl).isEqualTo("http://music.example.com")
        }

        @Test
        fun `saved capabilities come back with the account`() {
            val capabilities = capabilities("navidrome", extensions = listOf(OpenSubsonicExtension.SONG_LYRICS))

            val stored = NavidromeStoredAccount.restore("https://music.example", "alice", "pw", "TOKEN", capabilities.toJson())

            assertThat(stored?.capabilities).isEqualTo(capabilities)
        }

        @Test
        fun `account key ignores url spelling but not the user`() {
            val typed = NavidromeAccountKey.of("music.example/", "alice")
            val normalized = NavidromeAccountKey.of("https://music.example", "alice")
            val otherUser = NavidromeAccountKey.of("https://music.example", "bob")

            assertThat(typed).isEqualTo(normalized)
            assertThat(otherUser).isNotEqualTo(normalized)
        }
    }

    @Nested
    inner class ErrorMapping {

        @Test
        fun `wrong credentials and invalid api keys are credential rejections`() {
            val wrong = NavidromeLoginError.from(SubsonicException(40, "Wrong username or password"))
            val badKey = NavidromeLoginError.from(SubsonicException(44, "Invalid API key"))

            assertThat(wrong).isEqualTo(NavidromeLoginError.WrongCredentials)
            assertThat(badKey).isEqualTo(NavidromeLoginError.InvalidApiKey)
            assertThat(wrong.isCredentialRejection).isTrue()
            assertThat(badKey.isCredentialRejection).isTrue()
        }

        @Test
        fun `auth mechanism errors map to their own messages`() {
            assertThat(NavidromeLoginError.from(SubsonicException(41, "")))
                .isEqualTo(NavidromeLoginError.TokenAuthUnsupported)
            assertThat(NavidromeLoginError.from(SubsonicException(42, "")))
                .isEqualTo(NavidromeLoginError.AuthMethodUnsupported)
            assertThat(NavidromeLoginError.from(SubsonicException(43, "")))
                .isEqualTo(NavidromeLoginError.AuthMethodUnsupported)
            assertThat(NavidromeLoginError.from(SubsonicException(50, "")))
                .isEqualTo(NavidromeLoginError.NotAuthorized)
            assertThat(NavidromeLoginError.from(SubsonicException(41, "")).isCredentialRejection).isFalse()
        }

        @Test
        fun `other subsonic errors keep the server message`() {
            assertThat(NavidromeLoginError.from(SubsonicException(70, "Not found")))
                .isEqualTo(NavidromeLoginError.ServerMessage(70, "Not found"))
        }

        @Test
        fun `http statuses map to server problems`() {
            assertThat(NavidromeLoginError.from(HttpStatusException(404)))
                .isEqualTo(NavidromeLoginError.NotSubsonicServer)
            assertThat(NavidromeLoginError.from(HttpStatusException(401)))
                .isEqualTo(NavidromeLoginError.NotAuthorized)
            assertThat(NavidromeLoginError.from(HttpStatusException(429, retryAfterSeconds = 20)))
                .isEqualTo(NavidromeLoginError.RateLimited(20))
            assertThat(NavidromeLoginError.from(HttpStatusException(502)))
                .isEqualTo(NavidromeLoginError.ServerError(502))
        }

        @Test
        fun `transport failures map to reachability and tls`() {
            assertThat(NavidromeLoginError.from(UnknownHostException("music.example")))
                .isEqualTo(NavidromeLoginError.Unreachable)
            assertThat(NavidromeLoginError.from(SocketTimeoutException()))
                .isEqualTo(NavidromeLoginError.Unreachable)
            assertThat(NavidromeLoginError.from(SSLHandshakeException("bad cert")))
                .isEqualTo(NavidromeLoginError.SecureConnectionFailed)
            assertThat(NavidromeLoginError.from(JSONException("not json")))
                .isEqualTo(NavidromeLoginError.NotSubsonicServer)
            assertThat(NavidromeLoginError.from(ServerUrlException(ServerUrlError.CONTAINS_CREDENTIALS)))
                .isEqualTo(NavidromeLoginError.InvalidServerUrl(ServerUrlError.CONTAINS_CREDENTIALS))
        }

        @Test
        fun `a rejected password is reported after one request and never retried`() = runTest {
            val server = FakeSubsonicServer()
            server.on("ping", failed(40, "Wrong username or password"))
            val api = NavidromeApiService(server.client).apply {
                setCredentials(NavidromeCredentials("https://music.example", "alice", "wrong"))
            }

            val error = api.ping().exceptionOrNull()

            assertThat(NavidromeLoginError.from(error!!)).isEqualTo(NavidromeLoginError.WrongCredentials)
            assertThat(server.requestsTo("ping")).hasSize(1)
        }

        @Test
        fun `a web page at the address is reported as not a subsonic server`() = runTest {
            val server = FakeSubsonicServer()
            server.on("ping", FakeSubsonicServer.Reply(200, "<html><body>Login</body></html>"))

            val error = NavidromeApiService(server.client).probeServer("https://music.example").exceptionOrNull()

            assertThat(NavidromeLoginError.from(error!!)).isEqualTo(NavidromeLoginError.NotSubsonicServer)
        }

        @Test
        fun `json without a subsonic envelope is reported as not a subsonic server`() = runTest {
            val server = FakeSubsonicServer()
            server.on("ping", FakeSubsonicServer.Reply(200, """{"status":"ok"}"""))

            val error = NavidromeApiService(server.client).probeServer("https://music.example").exceptionOrNull()

            assertThat(NavidromeLoginError.from(error!!)).isEqualTo(NavidromeLoginError.NotSubsonicServer)
        }
    }

    @Nested
    inner class ServerFeatures {

        @Test
        fun `navidrome lists lyrics, fast sync, play queue and now playing`() {
            val navidrome = capabilities(
                "navidrome",
                extensions = listOf(
                    OpenSubsonicExtension.SONG_LYRICS,
                    OpenSubsonicExtension.PLAYBACK_REPORT,
                    OpenSubsonicExtension.TRANSCODE_OFFSET
                )
            )

            assertThat(enabledServerFeatures(navidrome)).containsExactly(
                SubsonicServerFeature.LYRICS,
                SubsonicServerFeature.FAST_SYNC,
                SubsonicServerFeature.PLAY_QUEUE,
                SubsonicServerFeature.PLAYBACK_REPORT,
                SubsonicServerFeature.TRANSCODE_SEEK
            ).inOrder()
        }

        @Test
        fun `legacy subsonic keeps the play queue from api 1_12 on`() {
            assertThat(enabledServerFeatures(capabilities(null, openSubsonic = false, apiVersion = "1.16.1")))
                .containsExactly(SubsonicServerFeature.PLAY_QUEUE)
            assertThat(enabledServerFeatures(capabilities(null, openSubsonic = false, apiVersion = "1.8.0")))
                .isEmpty()
        }
    }
}
