package com.pixel.player.data.youtube.account

import com.pixel.player.data.youtube.YouTubeWebSession
import com.pixel.player.data.youtube.innertube.InnerTubeLogin
import java.security.MessageDigest
import kotlinx.serialization.Serializable

internal const val YOUTUBE_MUSIC_ORIGIN = "https://music.youtube.com"

/** A signed-in browser session, and the channel of it that is used. */
@Serializable
internal class YouTubeLogin(
    val cookies: YouTubeCookies,
    private val visitorData: String?,
    /** Which of the Google accounts in the session it is. */
    private val authUser: String,
    /** The channel, or null for the account's own. */
    private val pageId: String?,
) {
    fun withCookies(cookies: YouTubeCookies) = YouTubeLogin(cookies, visitorData, authUser, pageId)

    /** What signs a request made [nowMs], or null without the cookies for it. */
    fun sign(nowMs: Long): InnerTubeLogin? {
        val authorization = authorization(nowMs) ?: return null
        return InnerTubeLogin(
            headers = buildMap {
                put("Cookie", cookies.header(nowMs))
                put("Authorization", authorization)
                put("X-Origin", YOUTUBE_MUSIC_ORIGIN)
                put("X-Goog-AuthUser", authUser)
                pageId?.let { put("X-Goog-PageId", it) }
            },
            visitorData = visitorData,
            onBehalfOfUser = pageId,
        )
    }

    /** The website proves each of these cookies that it has with a hash of its own. */
    private fun authorization(nowMs: Long): String? {
        val seconds = nowMs / 1000
        val thirdParty = cookies.value("__Secure-3PAPISID", nowMs)
        return listOf(
            "SAPISIDHASH" to (cookies.value("SAPISID", nowMs) ?: thirdParty),
            "SAPISID1PHASH" to cookies.value("__Secure-1PAPISID", nowMs),
            "SAPISID3PHASH" to thirdParty,
        ).mapNotNull { (scheme, id) ->
            id?.let { "$scheme ${seconds}_${sha1("$seconds $it $YOUTUBE_MUSIC_ORIGIN")}" }
        }.joinToString(" ").ifEmpty { null }
    }

    override fun toString(): String = "YouTubeLogin"

    companion object {
        fun of(session: YouTubeWebSession, pageId: String?) = YouTubeLogin(
            cookies = YouTubeCookies.parse(session.cookies),
            visitorData = session.visitorData.takeIf { it.isNotBlank() && it.isHeaderValue() },
            authUser = session.sessionIndex?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: "0",
            pageId = pageId?.takeIf { it.isNotBlank() && it.isHeaderValue() },
        )

        /** Whether a `Cookie` header has what proves an account. Before signing in there is none. */
        fun canSign(cookies: String): Boolean =
            YouTubeLogin(YouTubeCookies.parse(cookies), null, "0", null).authorization(nowMs = 0) != null

        private fun String.isHeaderValue(): Boolean = all { it in '!'..'~' }

        private fun sha1(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/**
 * The `DATASYNC_ID` of a page: "page||user" on the page of a further channel, "user||" on that of
 * the account's own.
 */
internal class DataSyncId(val pageId: String?, val userId: String?) {
    companion object {
        fun parse(text: String?): DataSyncId {
            val first = text?.substringBefore("||")?.trim().orEmpty()
            val second = text?.substringAfter("||", "")?.trim().orEmpty()
            return if (first.isNotEmpty() && second.isNotEmpty()) {
                DataSyncId(first, second)
            } else {
                DataSyncId(null, first.ifEmpty { second }.ifEmpty { null })
            }
        }
    }
}
