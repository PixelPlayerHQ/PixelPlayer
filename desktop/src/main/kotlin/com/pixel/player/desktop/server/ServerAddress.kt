package com.pixel.player.desktop.server

import java.net.URI
import java.net.URISyntaxException

internal object ServerAddress {
    /** What people copy from the address bar of the web player. */
    private val WEB_PATHS = Regex("/(app|web|rest)(/(index\\.html)?)?$")
    private val LOCAL_ENDINGS = listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".ts.net")

    /**
     * The addresses that [text] can mean, the likelier one first. Without a scheme that is https,
     * and http only for a server at home, so that a password never goes through the internet unprotected
     * unless somebody asks for it.
     */
    fun parse(text: String): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) throw ServerException(ServerProblem.InvalidAddress)
        if ("://" in trimmed) return listOf(normalize(trimmed))
        val secure = normalize("https://$trimmed")
        if (!isLocal(URI(secure).host)) return listOf(secure)
        val plain = normalize("http://$trimmed")
        return if (URI(secure).port == 443) listOf(secure) else listOf(plain, secure)
    }

    private fun normalize(address: String): String {
        val uri = try {
            URI(address)
        } catch (_: URISyntaxException) {
            throw ServerException(ServerProblem.InvalidAddress)
        }
        val scheme = uri.scheme.lowercase()
        if (uri.rawUserInfo != null) throw ServerException(ServerProblem.LoginInAddress)
        if (scheme != "http" && scheme != "https" || uri.host.isNullOrEmpty()) throw ServerException(ServerProblem.InvalidAddress)
        val port = if (uri.port < 0) "" else ":${uri.port}"
        return "$scheme://${uri.host.lowercase()}$port${uri.rawPath.orEmpty().trimEnd('/').replace(WEB_PATHS, "")}"
    }

    fun hostOf(url: String): String = URI(url).host.removeSurrounding("[", "]")

    private fun isLocal(host: String): Boolean {
        if (host.startsWith("[")) return host == "[::1]" || Regex("\\[f([cd]..|e[89ab].):.*").matches(host)
        val numbers = host.split('.').map { it.toIntOrNull() }
        if (numbers.size == 4 && null !in numbers) {
            val (a, b) = numbers.filterNotNull()
            return a == 10 || a == 127 || a == 192 && b == 168 || a == 172 && b in 16..31 || a == 169 && b == 254 || a == 100 && b in 64..127
        }
        return '.' !in host || LOCAL_ENDINGS.any(host::endsWith)
    }
}
