package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.network.navidrome.OpenSubsonicExtension
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLibrarySyncStrategy
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLyricsSource
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicNowPlayingSource
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicServerType

/** Auth methods offered when the server couldn't be probed: every Subsonic server has these. */
private val DEFAULT_AUTH_METHODS = listOf(NavidromeAuthMethod.TOKEN, NavidromeAuthMethod.PASSWORD)

/** Auth methods the login screen offers for a server; API key only when the server lists it. */
fun loginAuthMethods(capabilities: ServerCapabilities?): List<NavidromeAuthMethod> =
    capabilities?.authMethods ?: DEFAULT_AUTH_METHODS

/**
 * The auth method preselected for a server:
 * - LMS: API key (it expects each user to generate one), when listed.
 * - Nextcloud Music: password; it stores no recoverable password, so tokens always fail (error 41).
 * - Everything else: salted token, which never sends the password.
 */
fun recommendedAuthMethod(capabilities: ServerCapabilities?): NavidromeAuthMethod {
    val available = loginAuthMethods(capabilities)
    val preferred = when (capabilities?.serverType) {
        SubsonicServerType.LMS -> NavidromeAuthMethod.API_KEY
        SubsonicServerType.NEXTCLOUD_MUSIC -> NavidromeAuthMethod.PASSWORD
        else -> NavidromeAuthMethod.TOKEN
    }
    return preferred.takeIf { it in available } ?: NavidromeAuthMethod.TOKEN
}

/**
 * The auth method to show after the server's capabilities changed: the user's own choice while
 * the server still offers it, otherwise the recommendation for the server.
 */
fun authMethodAfterProbe(
    capabilities: ServerCapabilities?,
    current: NavidromeAuthMethod,
    chosenByUser: Boolean
): NavidromeAuthMethod =
    if (chosenByUser && current in loginAuthMethods(capabilities)) current else recommendedAuthMethod(capabilities)

/** User-visible features the app enables for a server, in display order. */
enum class SubsonicServerFeature {
    LYRICS,
    FAST_SYNC,
    PLAY_QUEUE,
    PLAYBACK_REPORT,
    TRANSCODE_SEEK,
    SONIC_SIMILARITY
}

/** Features enabled by [capabilities]; empty for a plain Subsonic server. */
fun enabledServerFeatures(capabilities: ServerCapabilities): List<SubsonicServerFeature> = buildList {
    if (capabilities.lyricsSource != SubsonicLyricsSource.LEGACY) add(SubsonicServerFeature.LYRICS)
    if (capabilities.librarySync is SubsonicLibrarySyncStrategy.SearchAll) add(SubsonicServerFeature.FAST_SYNC)
    // savePlayQueue exists since Subsonic API 1.12; OpenSubsonic servers all have it.
    if (capabilities.openSubsonic || apiVersionAtLeast(capabilities.apiVersion, 1, 12)) {
        add(SubsonicServerFeature.PLAY_QUEUE)
    }
    if (capabilities.nowPlayingSource == SubsonicNowPlayingSource.PLAYBACK_REPORT) {
        add(SubsonicServerFeature.PLAYBACK_REPORT)
    }
    if (capabilities.streamTimeOffset) add(SubsonicServerFeature.TRANSCODE_SEEK)
    if (capabilities.supports(OpenSubsonicExtension.SONIC_SIMILARITY)) add(SubsonicServerFeature.SONIC_SIMILARITY)
}

private fun apiVersionAtLeast(version: String?, major: Int, minor: Int): Boolean {
    val parts = version?.split('.')?.map { it.toIntOrNull() ?: return false } ?: return false
    val actualMajor = parts.getOrElse(0) { 0 }
    val actualMinor = parts.getOrElse(1) { 0 }
    return actualMajor > major || (actualMajor == major && actualMinor >= minor)
}
