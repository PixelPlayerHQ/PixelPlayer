package com.pixel.player.data.service.player

import com.pixel.player.data.youtube.YouTubeIds
import java.util.Locale

private val CANONICAL_CLOUD_SCHEMES = setOf("navidrome", "jellyfin", YouTubeIds.SCHEME)

/**
 * Keeps queue and persisted snapshot URIs independent from process-local proxy ports and from
 * app-private downloads which can be removed while an item is still queued.
 */
internal fun selectCanonicalCloudPlaybackUri(
    playerUri: String?,
    originalContentUri: String?,
): String? = originalContentUri
    ?.takeIf(::isCanonicalCloudPlaybackUri)
    ?: playerUri

internal fun isCanonicalCloudPlaybackUri(uri: String?): Boolean {
    if (uri.isNullOrBlank()) return false
    val separator = uri.indexOf(':')
    if (separator <= 0) return false
    return uri.substring(0, separator).lowercase(Locale.ROOT) in CANONICAL_CLOUD_SCHEMES
}
