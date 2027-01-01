package com.pixel.player.data.youtube.account

import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.innertube.InnerTubeAccountEndpoint
import com.pixel.player.data.youtube.innertube.InnerTubeClient
import com.pixel.player.data.youtube.innertube.InnerTubeParser
import com.pixel.player.di.DispatcherProvider
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Reads pages with the account. It can only open pages and ask who is signed in, so nothing in the
 * account can change.
 */
@Singleton
class YouTubeAccountClient internal constructor(
    private val client: InnerTubeClient,
    private val sessions: YouTubeSessions,
    private val dispatchers: DispatcherProvider,
    private val nowMs: () -> Long,
) {
    @Inject
    constructor(client: InnerTubeClient, sessions: YouTubeSessions, dispatchers: DispatcherProvider) :
        this(client, sessions, dispatchers, System::currentTimeMillis)

    /** The id of the account that can be used, or null while nobody is signed in or the sign-in expired. */
    suspend fun owner(): String? = sessions.current()?.takeIf { it.login != null }?.id

    suspend fun isExpired(): Boolean = sessions.current()?.let { it.login == null } == true

    /**
     * Opens a page for the account [owner].
     *
     * @throws YouTubeException [YouTubeProblem.SIGNED_OUT] if that is not the account any more, or
     * YouTube no longer accepts it. Only an answer that says so makes the account expire.
     */
    internal suspend fun <T> browse(
        owner: String,
        browseId: String,
        params: String? = null,
        parse: (JsonObject) -> T,
    ): T = ask(owner, parse) {
        put("browseId", browseId)
        params?.let { put("params", it) }
    }

    internal suspend fun <T> more(owner: String, continuation: String, parse: (JsonObject) -> T): T =
        ask(owner, parse) { put("continuation", continuation) }

    private suspend fun <T> ask(
        owner: String,
        parse: (JsonObject) -> T,
        fields: JsonObjectBuilder.() -> Unit,
    ): T {
        val body = buildJsonObject(fields)
        // The user has to sign in again only if the same cookies are refused twice, and no other
        // answer has brought new ones meanwhile.
        var refused: YouTubeLogin? = null
        repeat(MAX_ATTEMPTS) {
            val login = sessions.current()?.takeIf { it.id == owner }?.login ?: throw signedOut()
            val answer = send(login, InnerTubeAccountEndpoint.BROWSE, body)
            if (answer != null) {
                if (!sessions.keepCookies(owner, login, answer.setCookies, nowMs())) throw signedOut()
                return withContext(dispatchers.default) { parse(answer.page) }
            }
            if (login === refused && sessions.expire(login)) throw signedOut()
            refused = login
        }
        throw YouTubeException(YouTubeProblem.OFFLINE, "Refused, while other requests are accepted")
    }

    /** For a session that is not stored yet. Gives the answer, and [login] with the cookies it brought. */
    internal suspend fun tryOut(
        login: YouTubeLogin,
        endpoint: InnerTubeAccountEndpoint,
        body: JsonObject = JsonObject(emptyMap()),
    ): Pair<JsonObject, YouTubeLogin> {
        val answer = send(login, endpoint, body) ?: throw signedOut()
        return answer.page to login.withCookies(login.cookies.merge(answer.setCookies, nowMs()))
    }

    private class Accepted(val page: JsonObject, val setCookies: List<String>)

    /** Null if YouTube does not accept [login]. */
    private suspend fun send(
        login: YouTubeLogin,
        endpoint: InnerTubeAccountEndpoint,
        body: JsonObject,
    ): Accepted? {
        val signed = login.sign(nowMs()) ?: return null
        val answer = client.postSigned(endpoint, body, signed)
        val page = answer.body?.takeUnless(InnerTubeParser::isSignedOut) ?: return null
        return Accepted(page, answer.setCookies)
    }

    private fun signedOut() = YouTubeException(YouTubeProblem.SIGNED_OUT, "Not signed in to YouTube")

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}
