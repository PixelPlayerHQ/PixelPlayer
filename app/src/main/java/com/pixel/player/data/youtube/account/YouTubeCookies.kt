package com.pixel.player.data.youtube.account

import kotlinx.serialization.Serializable
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl

/** [expiresAtMs] is null while nothing is known about it: a WebView hands out names and values only. */
@Serializable
internal class YouTubeCookie(val name: String, val value: String, val expiresAtMs: Long? = null) {
    override fun toString(): String = "YouTubeCookie"
}

/** The cookies of a session on music.youtube.com. YouTube replaces some of them again and again. */
@Serializable
internal class YouTubeCookies(private val cookies: List<YouTubeCookie>) {

    /** The `Cookie` header. */
    fun header(nowMs: Long): String =
        cookies.filter { it.isValid(nowMs) }.joinToString("; ") { "${it.name}=${it.value}" }

    fun value(name: String, nowMs: Long): String? = cookies.firstOrNull { it.name == name && it.isValid(nowMs) }?.value

    /**
     * With the `Set-Cookie` headers of an answer applied, or this very object if they change nothing.
     * A cookie that is no longer the one that was [sent] stays: another answer, to a later request or
     * the same one, has replaced it already.
     */
    fun merge(setCookies: List<String>, nowMs: Long, sent: YouTubeCookies = this): YouTubeCookies {
        val current = cookies.associateBy { it.name }
        val sentByName = sent.cookies.associateBy { it.name }
        val merged = LinkedHashMap(current)
        var isChanged = false
        for (line in setCookies) {
            val cookie = parseSetCookie(line) ?: continue
            if (cookie.path != "/" || !isSendable(cookie.name, cookie.value)) continue
            if (current[cookie.name]?.value != sentByName[cookie.name]?.value) continue
            val old = merged[cookie.name]
            if (cookie.expiresAt <= nowMs) {
                if (old != null) {
                    merged.remove(cookie.name)
                    isChanged = true
                }
                continue
            }
            val expiresAt = cookie.expiresAt.takeIf { cookie.persistent }
            // Every answer moves the expiry on by a moment. That alone is not worth saving.
            if (old == null || old.value != cookie.value || isMuchLater(old.expiresAtMs, expiresAt)) {
                merged[cookie.name] = YouTubeCookie(cookie.name, cookie.value, expiresAt)
                isChanged = true
            }
        }
        return if (isChanged) YouTubeCookies(merged.values.toList()) else this
    }

    override fun toString(): String = "YouTubeCookies"

    private fun YouTubeCookie.isValid(nowMs: Long): Boolean = expiresAtMs == null || expiresAtMs > nowMs

    private fun isMuchLater(old: Long?, new: Long?): Boolean =
        old != null && (new == null || new - old > WORTH_SAVING_MS)

    companion object {
        private const val WORTH_SAVING_MS = 24 * 60 * 60_000L
        private val MUSIC_URL = "$YOUTUBE_MUSIC_ORIGIN/".toHttpUrl()

        /** An empty one counts as none, which means the site that answered. */
        private val DOMAINS = setOf("", "youtube.com", "music.youtube.com")

        /** Reads a `Cookie` header, as a WebView returns it. */
        fun parse(header: String): YouTubeCookies = YouTubeCookies(
            header.split(';').mapNotNull { pair ->
                val name = pair.substringBefore('=').trim()
                val value = pair.substringAfter('=', "").trim()
                if (name.isNotEmpty() && isSendable(name, value)) YouTubeCookie(name, value) else null
            }.distinctBy { it.name },
        )

        /**
         * Null for a broken line and for a cookie of another site. The domain is checked here and
         * then left out: to check it, OkHttp would need its list of public suffixes, which it can't
         * load everywhere and then throws.
         */
        private fun parseSetCookie(line: String): Cookie? {
            val parts = line.split(';')
            val (domains, others) = parts.drop(1).partition {
                it.substringBefore('=').trim().equals("domain", ignoreCase = true)
            }
            val isOurs = domains.all { it.substringAfter('=', "").trim().removePrefix(".").lowercase() in DOMAINS }
            if (!isOurs) return null
            return Cookie.parse(MUSIC_URL, (parts.take(1) + others).joinToString(";"))
        }

        /** Whether a header can hold it. */
        private fun isSendable(name: String, value: String): Boolean =
            name.all { it in '!'..'~' } && value.all { it in ' '..'~' && it != ';' }
    }
}
