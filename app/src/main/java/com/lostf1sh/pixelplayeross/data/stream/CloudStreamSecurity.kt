package com.lostf1sh.pixelplayeross.data.stream

import io.ktor.http.HttpStatusCode
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * Lightweight validation utilities shared by cloud streaming proxies.
 *
 * The checks are intentionally cheap (string/number validation only) so they
 * can run on every request without adding measurable overhead.
 */
object CloudStreamSecurity {
    const val MAX_STREAM_CONTENT_LENGTH_BYTES: Long = 2L * 1024L * 1024L * 1024L
    const val MAX_REDIRECT_HOPS: Int = 5

    private const val MAX_RANGE_HEADER_LENGTH = 64
    private const val MAX_RANGE_VALUE_BYTES = 8L * 1024L * 1024L * 1024L

    private const val MAX_NAVIDROME_SONG_ID_LENGTH = 1024
    private val JELLYFIN_ITEM_ID_REGEX = Regex("^[A-Za-z0-9]{1,100}$")
    /**
     * Upstream hosts that are never valid stream sources, even when they match the allowlist:
     * loopback (the proxy itself listens there), unspecified addresses, and the cloud
     * instance-metadata endpoints (AWS/GCP/Azure IPv4 and AWS IPv6). Bracket-free, lowercase.
     */
    private val FORBIDDEN_HOSTS = setOf(
        "localhost",
        "0.0.0.0",
        "::",
        "::1",
        "169.254.169.254",
        "fd00:ec2::254"
    )
    private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
    private val SENSITIVE_REDIRECT_HEADERS = listOf(
        "Authorization",
        "Proxy-Authorization",
        "Cookie",
        "X-Emby-Token",
        "X-Emby-Authorization",
        "X-MediaBrowser-Token"
    )
    private val LOCAL_SERVER_DNS_SUFFIXES =
        listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".ts.net")
    private val EXTRA_ALLOWED_AUDIO_TYPES = setOf(
        "application/octet-stream",
        "binary/octet-stream",
        "application/mp4",
        "video/mp4",
        // Containers that media servers commonly report under non-audio/* types even when the
        // stream is audio-only (.ogg/.oga as application/ogg, .webm/.weba/.mka as video/webm or
        // video/x-matroska, .3gp as video/3gpp).
        "application/ogg",
        "video/ogg",
        "video/webm",
        "video/x-matroska",
        "video/3gpp",
        "application/x-flac"
    )

    data class RangeHeaderValidation(
        val isValid: Boolean,
        val normalizedHeader: String? = null,
        val startInclusive: Long? = null,
        val endInclusive: Long? = null,
        val isSuffixRange: Boolean = false
    )

    // Subsonic ids are opaque (Aurral uses e.g. `song:a%20b`); they are always URL-encoded
    // before use, so only reject blank, oversized or control-character ids.
    fun validateNavidromeSongId(songId: String): Boolean =
        songId.length <= MAX_NAVIDROME_SONG_ID_LENGTH &&
            songId.isNotBlank() &&
            songId.none { it.isISOControl() }

    fun validateJellyfinItemId(itemId: String): Boolean = JELLYFIN_ITEM_ID_REGEX.matches(itemId)

    fun validateRangeHeader(rawHeader: String?): RangeHeaderValidation {
        if (rawHeader.isNullOrBlank()) {
            return RangeHeaderValidation(isValid = true)
        }

        val header = rawHeader.trim()
        if (header.length > MAX_RANGE_HEADER_LENGTH) {
            return RangeHeaderValidation(isValid = false)
        }
        if (!header.startsWith("bytes=") || header.contains(",")) {
            return RangeHeaderValidation(isValid = false)
        }

        val payload = header.removePrefix("bytes=")
        val dashIndex = payload.indexOf('-')
        if (dashIndex <= -1 || payload.indexOf('-', dashIndex + 1) != -1) {
            return RangeHeaderValidation(isValid = false)
        }

        val startPart = payload.substring(0, dashIndex).trim()
        val endPart = payload.substring(dashIndex + 1).trim()

        if (startPart.isEmpty() && endPart.isEmpty()) {
            return RangeHeaderValidation(isValid = false)
        }
        if (startPart.isNotEmpty() && !startPart.all(Char::isDigit)) {
            return RangeHeaderValidation(isValid = false)
        }
        if (endPart.isNotEmpty() && !endPart.all(Char::isDigit)) {
            return RangeHeaderValidation(isValid = false)
        }

        val start = startPart.toLongOrNull()
        val end = endPart.toLongOrNull()

        if (start != null && (start < 0 || start > MAX_RANGE_VALUE_BYTES)) {
            return RangeHeaderValidation(isValid = false)
        }
        if (end != null && (end < 0 || end > MAX_RANGE_VALUE_BYTES)) {
            return RangeHeaderValidation(isValid = false)
        }
        if (start != null && end != null && start > end) {
            return RangeHeaderValidation(isValid = false)
        }

        return RangeHeaderValidation(
            isValid = true,
            normalizedHeader = "bytes=$startPart-$endPart",
            startInclusive = start,
            endInclusive = end,
            isSuffixRange = start == null && end != null
        )
    }

    fun isSupportedAudioContentType(contentTypeHeader: String?): Boolean {
        if (contentTypeHeader.isNullOrBlank()) {
            return true
        }
        val normalized = contentTypeHeader.substringBefore(';').trim().lowercase()
        if (normalized.startsWith("audio/")) {
            return true
        }
        return normalized in EXTRA_ALLOWED_AUDIO_TYPES
    }

    fun isAcceptableContentLength(contentLengthHeader: String?): Boolean {
        if (contentLengthHeader.isNullOrBlank()) {
            return true
        }
        val parsed = contentLengthHeader.toLongOrNull() ?: return false
        return parsed in 0..MAX_STREAM_CONTENT_LENGTH_BYTES
    }

    /**
     * Whether [url] is an acceptable upstream for a cloud stream or download.
     *
     * The host must match [allowedHostSuffixes] and must not be loopback, unspecified or a cloud
     * metadata endpoint. Cleartext HTTP is accepted only when [allowHttpForAllowedHosts] is set
     * and the host is a local network or VPN address ([isLocalServerHost]); public hosts always
     * need HTTPS, matching the login-time server URL rules.
     */
    fun isSafeRemoteStreamUrl(
        url: String,
        allowedHostSuffixes: Set<String> = emptySet(),
        allowHttpForAllowedHosts: Boolean = false
    ): Boolean {
        val httpUrl = url.toHttpUrlOrNull() ?: return false
        val host = httpUrl.host.lowercase().removePrefix("[").removeSuffix("]")

        if (httpUrl.username.isNotEmpty() || httpUrl.password.isNotEmpty()) return false

        if (isForbiddenUpstreamHost(host)) return false

        if (allowedHostSuffixes.isEmpty()) return false
        if (!hostMatchesAllowedSuffix(host, allowedHostSuffixes)) return false

        return when (httpUrl.scheme.lowercase()) {
            "https" -> true
            "http" -> allowHttpForAllowedHosts && isLocalServerHost(host)
            else -> false
        }
    }

    /**
     * Builds the next request for a redirect from [originalRequest] to [locationHeader], or returns
     * null when the hop is unsafe: a missing/unparseable location, an HTTPS to HTTP downgrade, or a
     * target rejected by [isSafeRemoteStreamUrl]. Credential headers are dropped when the hop leaves
     * the original origin (scheme, host and port).
     */
    fun resolveSafeRedirectRequest(
        originalRequest: Request,
        locationHeader: String?,
        allowedHostSuffixes: Set<String>,
        allowHttpForAllowedHosts: Boolean = false
    ): Request? {
        if (locationHeader.isNullOrBlank()) return null
        val originalUrl = originalRequest.url
        val targetUrl = originalUrl.resolve(locationHeader.trim()) ?: return null
        if (originalUrl.isHttps && !targetUrl.isHttps) return null

        if (!isSafeRemoteStreamUrl(
                url = targetUrl.toString(),
                allowedHostSuffixes = allowedHostSuffixes,
                allowHttpForAllowedHosts = allowHttpForAllowedHosts
            )
        ) {
            return null
        }

        val sameOrigin = targetUrl.scheme == originalUrl.scheme &&
            targetUrl.host.equals(originalUrl.host, ignoreCase = true) &&
            targetUrl.port == originalUrl.port

        val builder = originalRequest.newBuilder().url(targetUrl)
        if (!sameOrigin) {
            SENSITIVE_REDIRECT_HEADERS.forEach(builder::removeHeader)
        }
        return builder.build()
    }

    /**
     * Executes [initialRequest], following at most [MAX_REDIRECT_HOPS] redirects and validating each
     * hop with [resolveSafeRedirectRequest], so an upstream (or open redirect) cannot steer the
     * proxy to loopback/metadata hosts, downgrade to HTTP, or receive credentials on another host.
     *
     * [client] must have redirect following disabled; otherwise OkHttp would follow hops unchecked.
     *
     * @throws IOException when a redirect is rejected or the hop limit is exceeded.
     */
    fun executeSafeStreamCall(
        client: OkHttpClient,
        initialRequest: Request,
        allowedHostSuffixes: Set<String>,
        allowHttpForAllowedHosts: Boolean = false
    ): Response {
        require(!client.followRedirects) { "executeSafeStreamCall needs a client that does not follow redirects" }

        var request = initialRequest
        var redirects = 0
        while (true) {
            val response = client.newCall(request).execute()
            if (response.code !in REDIRECT_STATUS_CODES) return response

            val location = response.header("Location")
            response.close()
            if (redirects == MAX_REDIRECT_HOPS) {
                throw IOException("Too many upstream stream redirects")
            }
            request = resolveSafeRedirectRequest(
                originalRequest = request,
                locationHeader = location,
                allowedHostSuffixes = allowedHostSuffixes,
                allowHttpForAllowedHosts = allowHttpForAllowedHosts
            ) ?: throw IOException("Rejected unsafe upstream stream redirect")
            redirects++
        }
    }

    fun mapUpstreamStatusToProxyStatus(code: Int): HttpStatusCode {
        return when (code) {
            401 -> HttpStatusCode.Unauthorized
            403 -> HttpStatusCode.Forbidden
            404 -> HttpStatusCode.NotFound
            408 -> HttpStatusCode.RequestTimeout
            416 -> HttpStatusCode(416, "Range Not Satisfiable")
            429 -> HttpStatusCode(429, "Too Many Requests")
            in 500..599 -> HttpStatusCode.BadGateway
            else -> HttpStatusCode.BadGateway
        }
    }

    private fun hostMatchesAllowedSuffix(host: String, allowedHostSuffixes: Set<String>): Boolean {
        if (allowedHostSuffixes.isEmpty()) return false
        return allowedHostSuffixes.any { suffix ->
            val normalized = suffix.lowercase().removePrefix("[").removeSuffix("]")
            normalized.isNotEmpty() && (host == normalized || host.endsWith(".$normalized"))
        }
    }

    /** [host] is lowercase and bracket-free. Covers [FORBIDDEN_HOSTS] and the whole 127.0.0.0/8 range. */
    private fun isForbiddenUpstreamHost(host: String): Boolean {
        if (host in FORBIDDEN_HOSTS) return true
        if (!host.startsWith("127.")) return false
        val octets = host.split('.')
        return octets.size == 4 && octets.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }
    }

    /**
     * Hosts that can reasonably identify a self-hosted server reached over the local network or a VPN:
     * localhost, local DNS suffixes, private/loopback/CGNAT IPv4 literals, loopback, link-local and
     * unique-local IPv6 literals, and single-label names. `.lan`, `.home` and `.internal` are
     * commonly assigned by home routers, `.home.arpa` is the reserved home-network suffix and
     * `.ts.net` is Tailscale MagicDNS. IPv6 literals may be passed with or without brackets.
     */
    internal fun isLocalServerHost(host: String): Boolean {
        val normalized = host.lowercase().removePrefix("[").removeSuffix("]")
        if (normalized.isEmpty()) return false
        if (normalized == "localhost") return true
        if (LOCAL_SERVER_DNS_SUFFIXES.any { normalized.endsWith(it) }) return true
        if (isPrivateIpv4Literal(normalized)) return true
        // IPv6 literals never contain dots, so they must be classified before the single-label rule.
        if (normalized.contains(':')) return isPrivateIpv6Literal(normalized)
        // Single-label hostnames have no public DNS meaning; they only resolve via the local
        // resolver (router DNS, hosts file, mDNS/NetBIOS).
        return !normalized.contains('.')
    }

    /** Used by login-time server-URL validation to decide whether cleartext HTTP is acceptable. */
    internal fun isPrivateIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false

        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false

        val first = octets[0]
        val second = octets[1]

        return first == 0 ||
            first == 10 ||
            first == 127 ||
            (first == 100 && second in 64..127) ||
            (first == 169 && second == 254) ||
            (first == 172 && second in 16..31) ||
            (first == 192 && second == 168)
    }

    /**
     * Matches loopback (::1), link-local (fe80::/10) and unique-local (fc00::/7) IPv6 literals.
     * Hosts come from [okhttp3.HttpUrl.host], which is lowercase and compressed, so the first group
     * must have all four hex digits to fall in either range ("fc::1" is 00fc::1, a public address).
     */
    private fun isPrivateIpv6Literal(host: String): Boolean {
        if (host == "::1" || host == "0:0:0:0:0:0:0:1") return true
        val firstGroup = host.substringBefore(':')
        if (firstGroup.length != 4 || !firstGroup.all { it in '0'..'9' || it in 'a'..'f' }) return false
        val group = firstGroup.toInt(16)
        return (group and 0xfe00) == 0xfc00 || (group and 0xffc0) == 0xfe80
    }
}
