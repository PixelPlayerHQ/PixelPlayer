package com.pixel.player.data.radio

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.Locale

/**
 * Validates URLs and identifiers from the crowdsourced Radio Browser directory so untrusted
 * station entries cannot target loopback, link-local, metadata, or private LAN endpoints.
 */
object RadioUrlValidator {
    private val STATION_UUID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")

    private val FORBIDDEN_HOSTS = setOf(
        "localhost",
        "localhost.localdomain",
        "0.0.0.0",
        "::",
        "::1",
        "169.254.169.254",
        "fd00:ec2::254",
    )

    private val LOCAL_HOST_SUFFIXES = listOf(
        ".localhost",
        ".local",
        ".localdomain",
        ".lan",
        ".home",
        ".internal",
        ".home.arpa",
        ".ts.net",
    )

    /** Strict allowlist for Radio Browser station UUIDs so path interpolation can never traverse. */
    fun isValidStationUuid(uuid: String): Boolean = STATION_UUID_REGEX.matches(uuid)

    /**
     * True only for syntactically valid `http://` or `https://` URLs with no embedded credentials
     * and a host that is not loopback, link-local, cloud-metadata, private LAN, or local-only DNS.
     */
    fun isSafePublicHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isISOControl() }) return false
        val url = trimmed.toHttpUrlOrNull() ?: return false
        return isSafePublicHttpUrl(url)
    }

    fun isSafePublicHttpUrl(url: HttpUrl): Boolean {
        if (url.scheme != "http" && url.scheme != "https") return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val host = url.host.trim('[', ']').trimEnd('.').lowercase(Locale.ROOT)
        if (host.isEmpty()) return false
        if (host in FORBIDDEN_HOSTS) return false
        if (LOCAL_HOST_SUFFIXES.any { host.endsWith(it) }) return false
        // Reject single-label hostnames (e.g. "router", "nas") that only resolve on local networks.
        if ('.' !in host && ':' !in host) return false
        if (isNonPublicIpLiteral(host)) return false
        return true
    }

    /** True only when [address] is a globally routable unicast address (never loopback/LAN/metadata). */
    fun isPublicAddress(address: InetAddress): Boolean {
        if (
            address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return false
        }
        return when (address) {
            is Inet4Address -> isPublicIpv4Bytes(address.address)
            is Inet6Address -> isPublicIpv6Bytes(address.address)
            else -> false
        }
    }

    /**
     * Whether a station's host name may resolve to [address]. Besides public addresses these are
     * the ones of 198.18.0.0/15: VPN and proxy apps in fake-IP mode answer every DNS query from
     * that range and route the connection themselves. Home networks do not use it, and a URL that
     * names such an address directly stays blocked.
     */
    fun isAllowedDnsAnswer(address: InetAddress): Boolean =
        isPublicAddress(address) || (address is Inet4Address && isFakeIpRange(address.address))

    private fun isNonPublicIpLiteral(host: String): Boolean {
        parseIpv4Literal(host)?.let { return !isPublicIpv4Bytes(it) }
        if (':' in host) {
            // OkHttp canonicalizes IPv6 literals; InetAddress.getByName on a bracketed/colon literal
            // performs numeric parsing without DNS.
            val parsed = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
            return !isPublicAddress(parsed)
        }
        return false
    }

    private fun parseIpv4Literal(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all(Char::isDigit)) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            bytes[i] = value.toByte()
        }
        return bytes
    }

    /** 198.18.0.0/15, reserved for benchmarking networks. */
    private fun isFakeIpRange(ipv4: ByteArray): Boolean =
        (ipv4[0].toInt() and 0xFF) == 198 && (ipv4[1].toInt() and 0xFF) in 18..19

    private fun isPublicIpv4Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        return when {
            b0 == 0 -> false // 0.0.0.0/8 ("this network")
            b0 == 10 -> false // 10.0.0.0/8 RFC1918
            b0 == 100 && b1 in 64..127 -> false // 100.64.0.0/10 CGNAT
            b0 == 127 -> false // 127.0.0.0/8 loopback
            b0 == 169 && b1 == 254 -> false // 169.254.0.0/16 link-local & cloud metadata
            b0 == 172 && b1 in 16..31 -> false // 172.16.0.0/12 RFC1918
            b0 == 192 && b1 == 0 && b2 == 0 -> false // 192.0.0.0/24 IETF protocol assignments
            b0 == 192 && b1 == 0 && b2 == 2 -> false // 192.0.2.0/24 TEST-NET-1
            b0 == 192 && b1 == 168 -> false // 192.168.0.0/16 RFC1918
            isFakeIpRange(bytes) -> false
            b0 == 198 && b1 == 51 && b2 == 100 -> false // 198.51.100.0/24 TEST-NET-2
            b0 == 203 && b1 == 0 && b2 == 113 -> false // 203.0.113.0/24 TEST-NET-3
            b0 >= 224 -> false // multicast & reserved
            else -> true
        }
    }

    private fun isPublicIpv6Bytes(bytes: ByteArray): Boolean {
        if (bytes.size != 16) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        // Unique Local Addresses fc00::/7 (fc00:: - fdff::)
        if ((b0 and 0xFE) == 0xFC) return false
        // Link-local fe80::/10
        if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return false
        // Multicast ff00::/8
        if (b0 == 0xFF) return false
        // IPv4-mapped ::ffff:0:0/96
        val isIpv4Mapped = (0 until 10).all { bytes[it] == 0.toByte() } &&
            bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
        if (isIpv4Mapped) {
            return isPublicIpv4Bytes(bytes.copyOfRange(12, 16))
        }
        // Unspecified :: and loopback ::1 (already caught by InetAddress flags, kept as defense-in-depth)
        val allPrefixZero = (0 until 15).all { bytes[it] == 0.toByte() }
        if (allPrefixZero && (bytes[15] == 0.toByte() || bytes[15] == 1.toByte())) return false
        return true
    }
}
