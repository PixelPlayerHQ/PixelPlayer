package com.lostf1sh.pixelplayeross.data.network.navidrome

import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * A Subsonic API call that reached the server but came back with `status="failed"`.
 *
 * Error codes are defined by the Subsonic API; see [SubsonicErrorCode].
 */
class SubsonicException(
    val code: Int,
    val serverMessage: String
) : Exception("Subsonic error $code: $serverMessage") {
    /** Wrong credentials or a disabled/locked user. Never retried automatically (Navidrome locks out repeated failures). */
    val isAuthenticationFailure: Boolean
        get() = code == SubsonicErrorCode.WRONG_CREDENTIALS || code == SubsonicErrorCode.INVALID_API_KEY

    val isNotFound: Boolean
        get() = code == SubsonicErrorCode.NOT_FOUND
}

/**
 * The server answered with a non-2xx HTTP status, so there is no Subsonic body to read.
 *
 * @property retryAfterSeconds The `Retry-After` header in seconds, when the server sent one.
 */
class HttpStatusException(
    val status: Int,
    val retryAfterSeconds: Long? = null
) : Exception("HTTP $status")

/** The server answered with JSON that has no `subsonic-response`: not a Subsonic API. */
class SubsonicInvalidResponseException(message: String) : IOException(message)

/** Subsonic / OpenSubsonic error codes. */
object SubsonicErrorCode {
    const val GENERIC = 0
    const val MISSING_PARAMETER = 10
    const val CLIENT_TOO_OLD = 20
    const val SERVER_TOO_OLD = 30
    const val WRONG_CREDENTIALS = 40
    const val TOKEN_AUTH_UNSUPPORTED = 41
    const val AUTH_MECHANISM_UNSUPPORTED = 42
    const val CONFLICTING_AUTH = 43
    const val INVALID_API_KEY = 44
    const val NOT_AUTHORIZED = 50
    const val TRIAL_EXPIRED = 60
    const val NOT_FOUND = 70
}

/**
 * Parses a `Retry-After` header (delta seconds or an HTTP date) into seconds from [now].
 */
internal fun parseRetryAfterSeconds(header: String?, now: Instant = Instant.now()): Long? {
    val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    value.toLongOrNull()?.let { return it.coerceAtLeast(0L) }
    return try {
        val date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        Duration.between(now, date).seconds.coerceAtLeast(0L)
    } catch (_: Exception) {
        null
    }
}
