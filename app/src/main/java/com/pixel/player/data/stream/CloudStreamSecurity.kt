package com.pixel.player.data.stream

import com.pixel.player.data.network.executeCancellable
import io.ktor.http.HttpStatusCode
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

/** An upstream address or redirect that streams and downloads must not follow; trying again won't help. */
class UnsafeStreamException(message: String) : IOException(message)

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
        "fd00:ec2::254",
        "metadata.google.internal"
    )
    private val NUMERIC_LABEL_REGEX = Regex("^(?:0x[0-9a-f]+|[0-9]+)$")
    // AWS IPv6 IMDS endpoint: fd00:ec2::254
    private val AWS_IPV6_METADATA_BYTES = byteArrayOf(
        0xfd.toByte(), 0x00, 0x0e, 0xc2.toByte(),
        0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x02, 0x54
    )
    // fd7a:115c:a1e0::/48
    private val TAILSCALE_IPV6_PREFIX = byteArrayOf(
        0xfd.toByte(), 0x7a, 0x11, 0x5c, 0xa1.toByte(), 0xe0.toByte()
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
        val host = normalizeHost(httpUrl.host)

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
     * [block] gets the final response, which is closed afterwards. Cancelling the coroutine ends
     * the request right away, even while [block] reads the body.
     *
     * [client] must have redirect following disabled; otherwise OkHttp would follow hops unchecked.
     *
     * @throws UnsafeStreamException when a redirect is rejected or the hop limit is exceeded.
     */
    suspend fun <T> executeSafeStreamCall(
        client: OkHttpClient,
        initialRequest: Request,
        allowedHostSuffixes: Set<String>,
        allowHttpForAllowedHosts: Boolean = false,
        block: suspend (Response) -> T
    ): T {
        require(!client.followRedirects) { "executeSafeStreamCall needs a client that does not follow redirects" }
        require(!client.followSslRedirects) { "executeSafeStreamCall needs a client that does not follow SSL redirects" }

        if (!isSafeRemoteStreamUrl(
                url = initialRequest.url.toString(),
                allowedHostSuffixes = allowedHostSuffixes,
                allowHttpForAllowedHosts = allowHttpForAllowedHosts
            )
        ) {
            throw UnsafeStreamException("Rejected unsafe upstream stream URL")
        }
        return executeHop(client, initialRequest, MAX_REDIRECT_HOPS, allowedHostSuffixes, allowHttpForAllowedHosts, block)
    }

    private suspend fun <T> executeHop(
        client: OkHttpClient,
        request: Request,
        redirectsLeft: Int,
        allowedHostSuffixes: Set<String>,
        allowHttpForAllowedHosts: Boolean,
        block: suspend (Response) -> T
    ): T = client.newCall(request).executeCancellable { response ->
        if (response.code !in REDIRECT_STATUS_CODES) return@executeCancellable block(response)

        val location = response.header("Location")
        response.close()
        if (redirectsLeft == 0) throw UnsafeStreamException("Too many upstream stream redirects")
        val redirect = resolveSafeRedirectRequest(
            originalRequest = request,
            locationHeader = location,
            allowedHostSuffixes = allowedHostSuffixes,
            allowHttpForAllowedHosts = allowHttpForAllowedHosts
        ) ?: throw UnsafeStreamException("Rejected unsafe upstream stream redirect")
        executeHop(client, redirect, redirectsLeft - 1, allowedHostSuffixes, allowHttpForAllowedHosts, block)
    }

    /**
     * OkHttp [Dns] wrapper that blocks DNS rebinding and alternate-encoding SSRF by rejecting
     * forbidden hostnames and any resolved [InetAddress] pointing to loopback, unspecified,
     * link-local/cloud-metadata, or multicast ranges (and optionally RFC1918/CGNAT/ULA ranges
     * when [allowPrivateNetwork] is false) right before OkHttp opens a socket.
     *
     * Link-local addresses next to a usable one are left out instead: computers announce theirs
     * together with the real address, and OkHttp only connects to what is returned here.
     */
    fun createSafeStreamDns(
        delegate: Dns = Dns.SYSTEM,
        allowPrivateNetwork: Boolean = true
    ): Dns = Dns { hostname ->
        val normalized = normalizeHost(hostname)
        if (isForbiddenUpstreamHost(normalized)) {
            throw UnknownHostException("Blocked unsafe upstream host: $hostname")
        }
        val resolved = delegate.lookup(hostname).filterNot { it.isLinkLocalAddress }
        if (resolved.isEmpty() || resolved.any { isForbiddenResolvedAddress(it, allowPrivateNetwork) }) {
            throw UnknownHostException("Blocked unsafe resolved address for host: $hostname")
        }
        resolved
    }

    internal fun isForbiddenResolvedAddress(
        address: InetAddress,
        allowPrivateNetwork: Boolean = true
    ): Boolean {
        val bytes = address.address
        if (bytes.size == 4) {
            return isForbiddenIpv4Bytes(bytes, allowPrivateNetwork)
        }
        if (bytes.size == 16) {
            return isForbiddenIpv6Bytes(bytes, address, allowPrivateNetwork)
        }
        return true
    }

    private fun isForbiddenIpv4Bytes(bytes: ByteArray, allowPrivateNetwork: Boolean): Boolean {
        val first = bytes[0].toInt() and 0xFF
        val second = bytes[1].toInt() and 0xFF
        // Always forbidden: 0.0.0.0/8 (unspecified), 127.0.0.0/8 (loopback),
        // 169.254.0.0/16 (link-local & cloud metadata), 224.0.0.0/4 (multicast), 240.0.0.0/4 (reserved).
        if (first == 0 || first == 127 || (first == 169 && second == 254) || first >= 224) {
            return true
        }
        if (!allowPrivateNetwork) {
            if (first == 10 ||
                (first == 100 && second in 64..127) ||
                (first == 172 && second in 16..31) ||
                (first == 192 && second == 168)
            ) {
                return true
            }
        }
        return false
    }

    private fun isForbiddenIpv6Bytes(
        bytes: ByteArray,
        address: InetAddress,
        allowPrivateNetwork: Boolean
    ): Boolean {
        if (address.isLoopbackAddress ||
            address.isAnyLocalAddress ||
            address.isLinkLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        if (bytes.contentEquals(AWS_IPV6_METADATA_BYTES)) return true

        // Check embedded IPv4 prefixes:
        // - IPv4-compatible (::/96)
        // - IPv4-mapped (::ffff:0:0/96)
        // - IPv4-translated (::ffff:0:0:0/96)
        // - NAT64 well-known prefix (64:ff9b::/96)
        val embeddedV4 = extractEmbeddedIpv4Bytes(bytes)
        if (embeddedV4 != null && isForbiddenIpv4Bytes(embeddedV4, allowPrivateNetwork)) {
            return true
        }

        if (!allowPrivateNetwork) {
            val firstByte = bytes[0].toInt() and 0xFF
            // Unique-local fc00::/7 or deprecated site-local fec0::/10
            if ((firstByte and 0xFE) == 0xFC || address.isSiteLocalAddress) {
                return true
            }
        }
        return false
    }

    private fun extractEmbeddedIpv4Bytes(bytes: ByteArray): ByteArray? {
        val tail = bytes.copyOfRange(12, 16)
        val isZeroPrefix8 = (0 until 8).all { bytes[it] == 0.toByte() }
        val isZeroPrefix10 = isZeroPrefix8 && bytes[8] == 0.toByte() && bytes[9] == 0.toByte()
        // ::w.x.y.z (non-zero tail; :: and ::1 already handled above)
        if (isZeroPrefix10 && bytes[10] == 0.toByte() && bytes[11] == 0.toByte()) return tail
        // ::ffff:w.x.y.z
        if (isZeroPrefix10 && bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()) return tail
        // ::ffff:0:w.x.y.z
        if (isZeroPrefix8 &&
            bytes[8] == 0xFF.toByte() && bytes[9] == 0xFF.toByte() &&
            bytes[10] == 0.toByte() && bytes[11] == 0.toByte()
        ) return tail
        // 64:ff9b::w.x.y.z (RFC 6052)
        if (bytes[0] == 0x00.toByte() && bytes[1] == 0x64.toByte() &&
            bytes[2] == 0xFF.toByte() && bytes[3] == 0x9B.toByte() &&
            (4 until 12).all { bytes[it] == 0.toByte() }
        ) return tail
        return null
    }

    /**
     * What the player is told about an upstream answer that is no audio. An answer about the song
     * keeps its status, so that the player moves on; 502 makes it wait for the server. OkHttp
     * fails on a 407 that doesn't come from a proxy, so that one becomes 403.
     */
    fun mapUpstreamStatusToProxyStatus(code: Int): HttpStatusCode = when (code) {
        407 -> HttpStatusCode.Forbidden
        in 400..499, 500, 501, 503, 504 -> HttpStatusCode.fromValue(code)
        else -> HttpStatusCode.BadGateway
    }

    private fun normalizeHost(host: String): String =
        host.lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')

    private fun hostMatchesAllowedSuffix(host: String, allowedHostSuffixes: Set<String>): Boolean {
        if (allowedHostSuffixes.isEmpty()) return false
        return allowedHostSuffixes.any { suffix ->
            val normalized = normalizeHost(suffix)
            if (normalized.isEmpty()) {
                false
            } else if (isIpLiteral(normalized)) {
                host == normalized
            } else {
                host == normalized || host.endsWith(".$normalized")
            }
        }
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        val parts = host.split('.')
        return parts.size == 4 && parts.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }
    }

    /**
     * [host] is lowercase, bracket-free and trailing-dot-free. Covers [FORBIDDEN_HOSTS],
     * `*.localhost`, `0.0.0.0/8`, `127.0.0.0/8`, `169.254.0.0/16`, non-canonical numeric IPv4
     * encodings (decimal/octal/hex), and forbidden IPv6 literals including embedded IPv4 prefixes.
     */
    private fun isForbiddenUpstreamHost(host: String): Boolean {
        val normalized = normalizeHost(host)
        if (normalized.isEmpty()) return true
        if (normalized in FORBIDDEN_HOSTS || normalized.endsWith(".localhost")) return true

        if (normalized.contains(':')) {
            val address = runCatching { InetAddress.getByName(normalized) }.getOrNull() ?: return true
            return isForbiddenResolvedAddress(address, allowPrivateNetwork = true)
        }

        val parts = normalized.split('.')
        if (parts.all { NUMERIC_LABEL_REGEX.matches(it) }) {
            // Reject shorthand (e.g. 127.1), single-integer (2130706433), hex (0x7f000001),
            // or octal-prefixed (0177.0.0.1) IPv4 literals.
            if (parts.size != 4) return true
            if (parts.any { it.startsWith("0x") || (it.length > 1 && it.startsWith('0')) }) return true
            val octets = parts.map { it.toIntOrNull() ?: return true }
            if (octets.any { it !in 0..255 }) return true
            val first = octets[0]
            val second = octets[1]
            return first == 0 || first == 127 || (first == 169 && second == 254) || first >= 224
        }

        return false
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

    /**
     * Whether [host] by itself says that it is on the local network, which Android 17 lets apps
     * reach only with a permission. Unlike [isLocalServerHost] this leaves out the device itself
     * and VPN addresses, which don't need it.
     */
    internal fun isLocalNetworkHost(host: String): Boolean {
        val normalized = normalizeHost(host)
        if (isIpLiteral(normalized)) {
            return runCatching { InetAddress.getByName(normalized) }.getOrNull()?.let(::isLocalNetworkAddress) == true
        }
        return isLocalServerHost(normalized) && normalized != "localhost" && !normalized.endsWith(".ts.net")
    }

    /** Private, link-local and unique-local addresses, without the ranges VPNs use: CGNAT and Tailscale's own. */
    internal fun isLocalNetworkAddress(address: InetAddress): Boolean {
        if (address.isSiteLocalAddress || address.isLinkLocalAddress) return true
        val bytes = address.address
        return bytes.size == 16 && bytes[0].toInt() and 0xFE == 0xFC &&
            !bytes.copyOf(TAILSCALE_IPV6_PREFIX.size).contentEquals(TAILSCALE_IPV6_PREFIX)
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
