package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.data.network.navidrome.HttpStatusException
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicErrorCode
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicException
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicInvalidResponseException
import org.json.JSONException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** The server URL was rejected before any request was made. */
class NavidromeServerUrlException(message: String) : IllegalArgumentException(message)

/** Why a sign-in or server probe failed, in terms the login screen can explain. */
sealed interface NavidromeLoginError {
    /** Subsonic error 40. Never retried: Navidrome locks the user out after repeated failures. */
    data object WrongCredentials : NavidromeLoginError

    /** Subsonic error 44. Never retried, for the same reason as [WrongCredentials]. */
    data object InvalidApiKey : NavidromeLoginError

    /** Subsonic error 41: token auth is unsupported and the password fallback failed too. */
    data object TokenAuthUnsupported : NavidromeLoginError

    /** Subsonic error 42 or 43: the server doesn't accept the chosen sign-in method. */
    data object AuthMethodUnsupported : NavidromeLoginError

    /** Subsonic error 50 or HTTP 401/403 (often a reverse proxy with its own sign-in). */
    data object NotAuthorized : NavidromeLoginError

    /** Subsonic error 30: the server speaks an older API version than the app. */
    data object ServerTooOld : NavidromeLoginError

    /** Subsonic error 20: the server needs a newer client. */
    data object ClientTooOld : NavidromeLoginError

    /** The address answered, but not with a Subsonic API (HTTP 404, HTML page, other JSON). */
    data object NotSubsonicServer : NavidromeLoginError

    /** HTTP 429. */
    data class RateLimited(val retryAfterSeconds: Long?) : NavidromeLoginError

    /** Another HTTP status, usually 5xx. */
    data class ServerError(val status: Int) : NavidromeLoginError

    /** DNS failure, refused connection or timeout. */
    data object Unreachable : NavidromeLoginError

    /** TLS handshake or certificate failure. */
    data object SecureConnectionFailed : NavidromeLoginError

    /** The URL itself is invalid or not allowed (e.g. plain HTTP to a remote host). */
    data class InvalidServerUrl(val message: String) : NavidromeLoginError

    /** Any other Subsonic error, with the server's message. */
    data class ServerMessage(val code: Int, val message: String) : NavidromeLoginError

    data class Unknown(val message: String?) : NavidromeLoginError

    /** Wrong credentials: the user should check them before trying again (lockout risk). */
    val isCredentialRejection: Boolean
        get() = this == WrongCredentials || this == InvalidApiKey

    companion object {
        fun from(error: Throwable): NavidromeLoginError = when (error) {
            is NavidromeServerUrlException -> InvalidServerUrl(error.message.orEmpty())
            is SubsonicException -> fromSubsonicCode(error)
            is HttpStatusException -> when (error.status) {
                401, 403, 407 -> NotAuthorized
                404, 405, 410, 501 -> NotSubsonicServer
                429 -> RateLimited(error.retryAfterSeconds)
                else -> ServerError(error.status)
            }
            is SubsonicInvalidResponseException, is JSONException -> NotSubsonicServer
            is SSLException -> SecureConnectionFailed
            is UnknownHostException, is ConnectException, is NoRouteToHostException,
            is InterruptedIOException -> Unreachable
            // okhttp3.HttpUrl rejects malformed URLs with IllegalArgumentException.
            is IllegalArgumentException -> InvalidServerUrl(error.message.orEmpty())
            else -> Unknown(error.message)
        }

        private fun fromSubsonicCode(error: SubsonicException): NavidromeLoginError = when (error.code) {
            SubsonicErrorCode.WRONG_CREDENTIALS -> WrongCredentials
            SubsonicErrorCode.INVALID_API_KEY -> InvalidApiKey
            SubsonicErrorCode.TOKEN_AUTH_UNSUPPORTED -> TokenAuthUnsupported
            SubsonicErrorCode.AUTH_MECHANISM_UNSUPPORTED,
            SubsonicErrorCode.CONFLICTING_AUTH -> AuthMethodUnsupported
            SubsonicErrorCode.NOT_AUTHORIZED -> NotAuthorized
            SubsonicErrorCode.SERVER_TOO_OLD -> ServerTooOld
            SubsonicErrorCode.CLIENT_TOO_OLD -> ClientTooOld
            else -> ServerMessage(error.code, error.serverMessage)
        }
    }
}
