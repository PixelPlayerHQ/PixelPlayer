package com.pixel.player.utils

import android.net.Uri
import java.io.File

/**
 * Covers of songs on the device: `pixelplayer_local_art://song/<id>[?t=<token>]`.
 *
 * The token stands for the state of the audio file the cover was read from. Everything derived from
 * a cover (decoded images, palettes) is keyed by the whole URI, so a file that changed or moved gets
 * new entries and a rescan of an unchanged one keeps the old ones. Rows written by older versions
 * have no token or another form of it.
 */
object LocalArtworkUri {
    const val SCHEME = "pixelplayer_local_art"
    private val LEGACY_SCHEME = charArrayOf(
        'p', 'i', 'x', 'e', 'l', 'p', 'l', 'a', 'y', '_',
        'l', 'o', 'c', 'a', 'l', '_', 'a', 'r', 't'
    ).concatToString()
    private const val HOST_SONG = "song"
    private const val CACHE_BUST_QUERY = "t"

    fun buildSongUri(songId: Long): String = "$SCHEME://$HOST_SONG/$songId"

    /**
     * The URI of the cover [filePath] has now, the same for a library scan and for a song just
     * edited in the app. The size tells apart two edits within the resolution of the modification
     * time. The folder counts because it may hold the cover, and moving a file changes neither.
     */
    fun buildSongUriForFile(songId: Long, filePath: String): String {
        val file = File(filePath)
        val token = listOf(file.lastModified(), file.length(), file.parent.hashCode().toLong())
            .joinToString("-") { it.toString(radix = 36) }
        return "${buildSongUri(songId)}?$CACHE_BUST_QUERY=$token"
    }

    fun isLocalArtworkUri(uriString: String?): Boolean {
        return uriString?.let { it.startsWith("$SCHEME://") || it.startsWith("$LEGACY_SCHEME://") } == true
    }

    fun isLocalArtworkUri(uri: Uri?): Boolean {
        return uri?.toString()?.let(::isLocalArtworkUri) == true
    }

    fun parseSongId(uriString: String): Long? {
        if (!isLocalArtworkUri(uriString)) return null
        val scheme = if (uriString.startsWith("$SCHEME://")) SCHEME else LEGACY_SCHEME
        val prefix = "$scheme://$HOST_SONG/"
        return uriString.removePrefix(prefix)
            .substringBefore('?')
            .toLongOrNull()
    }

    fun looksLikeVolatileArtworkUri(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        val normalized = uriString.lowercase()
        val isLegacyCachedFileUri = normalized.contains("song_art_") &&
            (
                normalized.startsWith("content://") ||
                    normalized.startsWith("file://") ||
                    normalized.startsWith("/") ||
                    normalized.contains(".provider/")
                )
        val isSharedArtworkUri = normalized.startsWith("content://") &&
            normalized.contains(".artwork/song/")
        return isLegacyCachedFileUri || isSharedArtworkUri
    }

    fun parseSongIdFromVolatileArtworkUri(uriString: String?): Long? {
        if (uriString.isNullOrBlank()) return null
        if (!looksLikeVolatileArtworkUri(uriString)) return null

        val normalized = uriString.lowercase()
        if (normalized.startsWith("content://") && normalized.contains(".artwork/song/")) {
            return normalized
                .substringAfter(".artwork/song/")
                .substringBefore('?')
                .substringBefore('/')
                .toLongOrNull()
        }

        val fileName = uriString.substringAfterLast('/').substringBefore('?')
        if (!fileName.startsWith("song_art_")) {
            return null
        }

        return fileName
            .removePrefix("song_art_")
            .substringBefore('_')
            .substringBefore('.')
            .toLongOrNull()
    }

    fun extractCacheBustToken(uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        val query = uriString.substringAfter('?', "")
        if (query.isBlank()) return null
        return query
            .split('&')
            .asSequence()
            .mapNotNull { entry ->
                val separatorIndex = entry.indexOf('=')
                if (separatorIndex <= 0) return@mapNotNull null
                val key = entry.substring(0, separatorIndex)
                if (key != CACHE_BUST_QUERY) return@mapNotNull null
                entry.substring(separatorIndex + 1).takeIf { it.isNotBlank() }
            }
            .firstOrNull()
    }

    fun isLikelyLocalMedia(contentUriString: String): Boolean {
        val normalized = contentUriString.lowercase()
        return !normalized.startsWith("navidrome://") &&
            !normalized.startsWith("jellyfin://") &&
            !normalized.startsWith("youtube://")
    }

    fun resolveSongArtworkUri(
        storedUri: String?,
        songId: Long,
        contentUriString: String
    ): String? {
        val normalizedStoredUri = storedUri?.takeIf { it.isNotBlank() } ?: return null
        if (!isLikelyLocalMedia(contentUriString)) {
            return normalizedStoredUri
        }

        return when {
            isLocalArtworkUri(normalizedStoredUri) -> {
                if (normalizedStoredUri.contains("?t=")) {
                    normalizedStoredUri
                } else {
                    buildSongUri(songId)
                }
            }
            looksLikeVolatileArtworkUri(normalizedStoredUri) -> buildSongUri(songId)
            else -> normalizedStoredUri
        }
    }
}
