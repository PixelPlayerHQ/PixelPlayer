package com.lostf1sh.pixelplayeross.data.navidrome

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A song of a Navidrome / Subsonic account.
 *
 * @property accountId The account's [NavidromeAccountKey.accountId]; null for a legacy
 *   `navidrome://<songId>` URI from the single-server version, which belongs to the migrated account.
 */
data class NavidromeSongRef(val accountId: String?, val songId: String) {
    /** The account this song belongs to, given which account legacy URIs belong to. */
    fun resolveAccountId(legacyAccountId: String?): String? = accountId ?: legacyAccountId
}

/**
 * Canonical `navidrome://<accountId>/<songId>` song URIs. Legacy `navidrome://<songId>` URIs (one
 * server only) are still read, with no account.
 *
 * Subsonic ids are opaque strings; servers like Aurral use ids such as `song:a%20b`, so the id is
 * percent-encoded in the URI and decoded when read back. Plain `[A-Za-z0-9_-]` ids are unchanged,
 * and URIs stored before encoding (raw ids) are still read as raw ids.
 */
object NavidromeSongUri {
    const val PREFIX = "navidrome://"
    private const val UTF_8 = "UTF-8"

    fun build(accountId: String, songId: String): String = "$PREFIX$accountId/${encodeId(songId)}"

    /** `navidrome://<accountId>/`, the start of every song URI of [accountId]. */
    fun accountPrefix(accountId: String): String = "$PREFIX$accountId/"

    /** The song of a `navidrome://` URI, or null for any other URI. */
    fun parse(uri: String?): NavidromeSongRef? {
        if (uri == null || !uri.startsWith(PREFIX)) return null
        val tail = uri.substring(PREFIX.length).takeIf { it.isNotEmpty() } ?: return null
        val slash = tail.indexOf('/')
        if (slash > 0 && NavidromeAccountKey.isAccountId(tail.substring(0, slash))) {
            val encoded = tail.substring(slash + 1).takeIf { it.isNotEmpty() } ?: return null
            return NavidromeSongRef(tail.substring(0, slash), decodeOrRaw(encoded))
        }
        return NavidromeSongRef(null, decodeOrRaw(tail))
    }

    /** The song id of a `navidrome://` URI, or null for any other URI. */
    fun parseId(uri: String?): String? = parse(uri)?.songId

    /** Percent-encodes [id] for a URI host or path segment (spaces as %20, never '+'). */
    fun encodeId(id: String): String = URLEncoder.encode(id, UTF_8).replace("+", "%20")

    /** Only the form [encodeId] writes is decoded; anything else is a raw id stored before encoding. */
    internal fun decodeOrRaw(encoded: String): String =
        decodeId(encoded)?.takeIf { encodeId(it) == encoded } ?: encoded

    private fun decodeId(encoded: String): String? =
        runCatching { URLDecoder.decode(encoded.replace("+", "%2B"), UTF_8) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
}

/** A cover of a Navidrome / Subsonic account; [accountId] is null for a legacy single-server URI. */
data class NavidromeCoverRef(val accountId: String?, val coverArtId: String)

/**
 * Cover URIs `navidrome_cover://<accountId>/<coverArtId>`, optionally with `?size=`. Legacy
 * `navidrome_cover://<coverArtId>` URIs are still read, with no account.
 */
object NavidromeCoverUri {
    const val SCHEME = "navidrome_cover"
    private const val PREFIX = "$SCHEME://"

    fun build(accountId: String, coverArtId: String): String =
        "$PREFIX$accountId/${NavidromeSongUri.encodeId(coverArtId)}"

    fun parse(uri: String?): NavidromeCoverRef? {
        if (uri == null || !uri.startsWith(PREFIX)) return null
        val tail = uri.substring(PREFIX.length).substringBefore('?').substringBefore('#')
        val slash = tail.indexOf('/')
        if (slash > 0 && NavidromeAccountKey.isAccountId(tail.substring(0, slash))) {
            val encoded = tail.substring(slash + 1).takeIf { it.isNotEmpty() } ?: return null
            return NavidromeCoverRef(tail.substring(0, slash), NavidromeSongUri.decodeOrRaw(encoded))
        }
        // Legacy covers were the URI host: anything after a '/' was never part of the id.
        val coverId = tail.substringBefore('/').takeIf { it.isNotBlank() } ?: return null
        return NavidromeCoverRef(null, coverId)
    }
}
