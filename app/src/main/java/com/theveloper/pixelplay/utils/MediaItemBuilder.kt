package com.theveloper.pixelplay.utils

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MediaMetadata.PICTURE_TYPE_FRONT_COVER
import androidx.media3.common.util.UnstableApi
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.provider.SharedArtworkContentProvider
import com.theveloper.pixelplay.data.model.Song
import java.io.File

object MediaItemBuilder {
    private const val EXTERNAL_MEDIA_ID_PREFIX = "external:"
    private const val EXTERNAL_EXTRA_PREFIX = "com.theveloper.pixelplay.external."
    private val DIRECT_FILE_URI_MIME_TYPES = setOf(
        "audio/mp4",
        "audio/m4a",
        "audio/x-m4a",
        "audio/mp4a-latm",
        "audio/aac",
        "audio/x-aac",
        "audio/3gp",
        "audio/3gpp",
        "audio/3gpp2",
        "audio/amr",
        "audio/amr-wb",
        "audio/evrc",
        "audio/qcelp",
        "audio/x-ima-adpcm",
        "audio/x-ms-wma",
        "audio/x-aiff",
        "audio/ac3",
        "audio/vnd.dts",
    )
    private val DIRECT_FILE_URI_EXTENSIONS = setOf(
        "m4a",
        "m4b",
        "m4p",
        "mp4",
        "aac",
        "3ga",
        "3gp",
        "3gpp",
        "alac",
        "amr",
        "awb",
        "evrc",
        "qcp",
        "ima",
        "wma",
        "aif",
        "aiff",
        "ac3",
        "dts",
    )
    private val EXTRACTOR_FIRST_MIME_TYPES = setOf(
        "audio/mp4",
        "audio/m4a",
        "audio/x-m4a",
        "audio/mp4a-latm",
        "audio/alac",
        "audio/x-alac",
        "audio/x-aiff",
    )
    private val SUPPORTED_INTERNAL_ARTWORK_SCHEMES = setOf(
        LocalArtworkUri.SCHEME,
        "content",
        "file",
        "android.resource",
        "http",
        "https",
    )
    private val SUPPORTED_EXTERNAL_ARTWORK_SCHEMES = setOf(
        "content",
        "file",
        "android.resource",
        "http",
        "https",
    )
    const val EXTERNAL_EXTRA_FLAG = EXTERNAL_EXTRA_PREFIX + "FLAG"
    const val EXTERNAL_EXTRA_ALBUM = EXTERNAL_EXTRA_PREFIX + "ALBUM"
    const val EXTERNAL_EXTRA_DURATION = EXTERNAL_EXTRA_PREFIX + "DURATION"
    const val EXTERNAL_EXTRA_CONTENT_URI = EXTERNAL_EXTRA_PREFIX + "CONTENT_URI"
    const val EXTERNAL_EXTRA_ALBUM_ART = EXTERNAL_EXTRA_PREFIX + "ALBUM_ART"
    const val EXTERNAL_EXTRA_GENRE = EXTERNAL_EXTRA_PREFIX + "GENRE"
    const val EXTERNAL_EXTRA_TRACK = EXTERNAL_EXTRA_PREFIX + "TRACK"
    const val EXTERNAL_EXTRA_YEAR = EXTERNAL_EXTRA_PREFIX + "YEAR"
    const val EXTERNAL_EXTRA_DATE_ADDED = EXTERNAL_EXTRA_PREFIX + "DATE_ADDED"
    const val EXTERNAL_EXTRA_MIME_TYPE = EXTERNAL_EXTRA_PREFIX + "MIME_TYPE"
    const val EXTERNAL_EXTRA_BITRATE = EXTERNAL_EXTRA_PREFIX + "BITRATE"
    const val EXTERNAL_EXTRA_SAMPLE_RATE = EXTERNAL_EXTRA_PREFIX + "SAMPLE_RATE"
    const val EXTERNAL_EXTRA_FILE_PATH = EXTERNAL_EXTRA_PREFIX + "FILE_PATH"
    const val EXTERNAL_EXTRA_NAVIDROME_ID = EXTERNAL_EXTRA_PREFIX + "NAVIDROME_ID"

    // Android Auto Now Playing media extensions (stored as String so Media3 LegacyConversions
    // preserves them when bridging MediaMetadata -> MediaMetadataCompat).
    const val AUTO_EXTRA_SUBTITLE_LINK_MEDIA_ID =
        "androidx.car.app.mediaextensions.KEY_SUBTITLE_LINK_MEDIA_ID"
    const val AUTO_EXTRA_DESCRIPTION_LINK_MEDIA_ID =
        "androidx.car.app.mediaextensions.KEY_DESCRIPTION_LINK_MEDIA_ID"
    const val AUTO_EXTRA_CONTENT_FORMAT_LARGE_ICON_URI =
        "androidx.car.app.mediaextensions.KEY_CONTENT_FORMAT_TINTABLE_LARGE_ICON_URI"
    const val AUTO_EXTRA_CONTENT_FORMAT_SMALL_ICON_URI =
        "androidx.car.app.mediaextensions.KEY_CONTENT_FORMAT_TINTABLE_SMALL_ICON_URI"

    const val AUTO_EXTRA_LEGACY_SUBTITLE_LINK_MEDIA_ID =
        "androidx.car.app.mediaextensions.extra.KEY_SUBTITLE_LINK_MEDIA_ID"
    const val AUTO_EXTRA_LEGACY_DESCRIPTION_LINK_MEDIA_ID =
        "androidx.car.app.mediaextensions.extra.KEY_DESCRIPTION_LINK_MEDIA_ID"
    const val AUTO_EXTRA_LEGACY_CONTENT_FORMAT_LARGE_ICON_URI =
        "androidx.car.app.mediaextensions.extra.KEY_CONTENT_FORMAT_TINTABLE_LARGE_ICON_URI"
    const val AUTO_EXTRA_LEGACY_CONTENT_FORMAT_SMALL_ICON_URI =
        "androidx.car.app.mediaextensions.extra.KEY_CONTENT_FORMAT_TINTABLE_SMALL_ICON_URI"

    private const val HI_RES_MIN_SAMPLE_RATE_HZ = 48_001
    private val LOSSLESS_MIME_TYPES = setOf(
        "audio/flac",
        "audio/x-flac",
        "audio/alac",
        "audio/x-alac",
        "audio/wav",
        "audio/x-wav",
        "audio/vnd.wave",
        "audio/aiff",
        "audio/x-aiff",
        "audio/dsf",
        "audio/dff",
        "audio/x-wavpack",
    )
    private val LOSSLESS_EXTENSIONS = setOf(
        "flac",
        "alac",
        "wav",
        "aif",
        "aiff",
        "dsf",
        "dff",
        "wv",
    )

    fun build(song: Song): MediaItem {
        return MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(playbackUri(song))
            .setMimeType(playbackMimeType(song))
            .setMediaMetadata(buildMediaMetadataForSong(song))
            .build()
    }

    fun buildForExternalController(context: Context, song: Song): MediaItem {
        // This is the MediaSession item path for Android Auto / other external controllers;
        // time it so the performance report can attribute browse/queue lag here.
        return com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics.time(
            com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics.Timings.MEDIASESSION_ITEM_BUILD
        ) {
            MediaItem.Builder()
                .setMediaId(song.id)
                .setUri(playbackUri(song))
                .setMimeType(playbackMimeType(song))
                .setMediaMetadata(buildMediaMetadataForExternalController(context, song))
                .build()
        }
    }

    fun buildMediaMetadataForExternalController(context: Context, song: Song): MediaMetadata {
        val resolvedPackageName = runCatching { context.packageName }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_APP_PACKAGE
        return buildMediaMetadataForSong(
            song = song,
            exposedArtworkUri = externalControllerArtworkUri(context, song.albumArtUriString),
            packageName = resolvedPackageName
        )
    }

    fun playbackUri(song: Song): Uri = playbackUri(
        contentUriString = song.contentUriString,
        filePath = song.path,
        mimeType = song.mimeType
    )

    internal fun playbackMimeType(song: Song): String? = playbackMimeType(
        contentUriString = song.contentUriString,
        filePath = song.path,
        mimeType = song.mimeType
    )

    fun playbackUri(
        contentUriString: String,
        filePath: String? = null,
        mimeType: String? = null
    ): Uri {
        directLocalFileUri(contentUriString, filePath, mimeType)?.let { return it }
        val uri = runCatching { Uri.parse(contentUriString) }.getOrNull()
            ?: return Uri.fromFile(File(contentUriString))
        // Telegram downloaded files can be stored as absolute paths (without file://).
        // Normalize them so ExoPlayer always gets a canonical local-file URI.
        return if (uri.scheme.isNullOrBlank() && contentUriString.startsWith("/")) {
            Uri.fromFile(File(contentUriString))
        } else {
            uri
        }
    }

    internal fun playbackMimeType(
        contentUriString: String,
        filePath: String?,
        mimeType: String?
    ): String? {
        val normalizedMimeType = mimeType?.trim()?.lowercase()
        if (normalizedMimeType.isNullOrBlank()) {
            return null
        }

        val isLikelyLocalMedia = LocalArtworkUri.isLikelyLocalMedia(contentUriString) ||
            filePath?.startsWith("/") == true
        if (!isLikelyLocalMedia) {
            return mimeType
        }

        val extension = filePath
            ?.substringAfterLast('.', "")
            ?.lowercase()
            .orEmpty()

        return if (
            normalizedMimeType in EXTRACTOR_FIRST_MIME_TYPES ||
            extension in DIRECT_FILE_URI_EXTENSIONS
        ) {
            null
        } else {
            mimeType
        }
    }

    private fun directLocalFileUri(
        contentUriString: String,
        filePath: String?,
        mimeType: String?
    ): Uri? {
        val normalizedPath = filePath?.takeIf { it.startsWith("/") } ?: return null
        if (!shouldPreferDirectLocalFileUri(contentUriString, normalizedPath, mimeType)) {
            return null
        }

        return Uri.fromFile(File(normalizedPath))
    }

    internal fun shouldPreferDirectLocalFileUri(
        contentUriString: String,
        filePath: String?,
        mimeType: String?
    ): Boolean {
        val normalizedPath = filePath?.takeIf { it.startsWith("/") } ?: return false
        if (!LocalArtworkUri.isLikelyLocalMedia(contentUriString)) {
            return false
        }

        if (!contentUriString.startsWith("content://")) {
            return false
        }

        return shouldPreferDirectFileUri(normalizedPath, mimeType)
    }

    private fun shouldPreferDirectFileUri(
        filePath: String,
        mimeType: String?
    ): Boolean {
        val normalizedMimeType = mimeType?.lowercase()
        if (normalizedMimeType != null && normalizedMimeType in DIRECT_FILE_URI_MIME_TYPES) {
            return true
        }

        val extension = filePath.substringAfterLast('.', "").lowercase()
        return extension in DIRECT_FILE_URI_EXTENSIONS
    }

    /**
     * Artwork URIs are surfaced to external controllers (Android Auto, widgets, etc.).
     * Keep only schemes that these surfaces can usually resolve, and normalize raw paths.
     */
    fun artworkUri(rawArtworkUri: String?): Uri? {
        return normalizeArtworkUri(rawArtworkUri, SUPPORTED_INTERNAL_ARTWORK_SCHEMES)
    }

    fun externalControllerArtworkUri(context: Context? = null, rawArtworkUri: String?): Uri? {
        val resolvedPackage = runCatching { context?.packageName }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_APP_PACKAGE

        if (LocalArtworkUri.isLocalArtworkUri(rawArtworkUri)) {
            val songId = rawArtworkUri?.let(LocalArtworkUri::parseSongId) ?: return null
            return SharedArtworkContentProvider.buildSongUri(
                packageName = resolvedPackage,
                songId = songId,
                cacheBustToken = LocalArtworkUri.extractCacheBustToken(rawArtworkUri)
            )
        }

        LocalArtworkUri.parseSongIdFromVolatileArtworkUri(rawArtworkUri)?.let { songId ->
            return SharedArtworkContentProvider.buildSongUri(
                packageName = resolvedPackage,
                songId = songId,
                cacheBustToken = LocalArtworkUri.extractCacheBustToken(rawArtworkUri)
            )
        }

        val normalizedUri = normalizeArtworkUri(rawArtworkUri, SUPPORTED_EXTERNAL_ARTWORK_SCHEMES)
            ?: return null
        return when (normalizedUri.scheme?.lowercase()) {
            "file" -> normalizedUri.path
                ?.takeIf { it.isNotBlank() }
                ?.let(::File)
                ?.let { file ->
                    if (context != null) providerBackedArtworkUri(context, file) ?: normalizedUri
                    else normalizedUri
                }
                ?: normalizedUri
            null -> null
            else -> normalizedUri
        }
    }

    private const val DEFAULT_APP_PACKAGE = "com.theveloper.pixelplay"

    internal fun resolveAutoAudioFormatBadgeResId(song: Song): Int? {
        if ((song.sampleRate ?: 0) >= HI_RES_MIN_SAMPLE_RATE_HZ) {
            return R.drawable.ic_auto_badge_hires
        }
        val normalizedMime = song.mimeType?.trim()?.lowercase().orEmpty()
        val extension = song.path.substringAfterLast('.', "").lowercase()
        if (normalizedMime in LOSSLESS_MIME_TYPES || extension in LOSSLESS_EXTENSIONS) {
            return R.drawable.ic_auto_badge_lossless
        }
        return null
    }

    @OptIn(UnstableApi::class)
    private fun buildMediaMetadataForSong(
        song: Song,
        exposedArtworkUri: Uri? = externalControllerArtworkUri(null, song.albumArtUriString),
        packageName: String = DEFAULT_APP_PACKAGE
    ): MediaMetadata {
        val displayArtist = song.displayArtist
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(displayArtist)
            .setAlbumTitle(song.album)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)

        displayArtist.takeIf { it.isNotBlank() }?.let { metadataBuilder.setSubtitle(it) }
        song.album.takeIf { it.isNotBlank() }?.let { metadataBuilder.setDescription(it) }

        exposedArtworkUri?.let { artworkUri ->
            metadataBuilder.setArtworkUri(artworkUri)
        }

        val extras = Bundle().apply {
            putBoolean(EXTERNAL_EXTRA_FLAG, song.id.startsWith(EXTERNAL_MEDIA_ID_PREFIX))
            putString(EXTERNAL_EXTRA_ALBUM, song.album)
            putLong(EXTERNAL_EXTRA_DURATION, song.duration)
            putString(EXTERNAL_EXTRA_CONTENT_URI, song.contentUriString)
            (exposedArtworkUri?.toString() ?: song.albumArtUriString)?.let {
                putString(EXTERNAL_EXTRA_ALBUM_ART, it)
            }
            song.genre?.let { putString(EXTERNAL_EXTRA_GENRE, it) }
            putInt(EXTERNAL_EXTRA_TRACK, song.trackNumber)
            putInt(EXTERNAL_EXTRA_YEAR, song.year)
            putLong(EXTERNAL_EXTRA_DATE_ADDED, song.dateAdded)
            putString(EXTERNAL_EXTRA_MIME_TYPE, song.mimeType)
            putInt(EXTERNAL_EXTRA_BITRATE, song.bitrate ?: 0)
            putInt(EXTERNAL_EXTRA_SAMPLE_RATE, song.sampleRate ?: 0)
            putString(EXTERNAL_EXTRA_FILE_PATH, song.path)
            song.navidromeId?.let { putString(EXTERNAL_EXTRA_NAVIDROME_ID, it) }

            // Android Auto Now Playing links & audio format badge
            if (song.artistId > 0L) {
                val artistLink = "ARTIST_${song.artistId}"
                putString(AUTO_EXTRA_SUBTITLE_LINK_MEDIA_ID, artistLink)
                putString(AUTO_EXTRA_LEGACY_SUBTITLE_LINK_MEDIA_ID, artistLink)
            }
            if (song.albumId > 0L) {
                val albumLink = "ALBUM_${song.albumId}"
                putString(AUTO_EXTRA_DESCRIPTION_LINK_MEDIA_ID, albumLink)
                putString(AUTO_EXTRA_LEGACY_DESCRIPTION_LINK_MEDIA_ID, albumLink)
            }
            resolveAutoAudioFormatBadgeResId(song)?.let { badgeResId ->
                val badgeUri = "android.resource://$packageName/$badgeResId"
                putString(AUTO_EXTRA_CONTENT_FORMAT_LARGE_ICON_URI, badgeUri)
                putString(AUTO_EXTRA_CONTENT_FORMAT_SMALL_ICON_URI, badgeUri)
                putString(AUTO_EXTRA_LEGACY_CONTENT_FORMAT_LARGE_ICON_URI, badgeUri)
                putString(AUTO_EXTRA_LEGACY_CONTENT_FORMAT_SMALL_ICON_URI, badgeUri)
            }
        }

        metadataBuilder.setExtras(extras)
        return metadataBuilder.build()
    }

    private fun normalizeArtworkUri(
        rawArtworkUri: String?,
        supportedSchemes: Set<String>
    ): Uri? {
        if (rawArtworkUri.isNullOrBlank()) {
            return null
        }

        if (LocalArtworkUri.isLocalArtworkUri(rawArtworkUri)) {
            return if (LocalArtworkUri.SCHEME in supportedSchemes) {
                Uri.parse(rawArtworkUri)
            } else {
                null
            }
        }

        if (rawArtworkUri.startsWith("/")) {
            return Uri.fromFile(File(rawArtworkUri))
        }

        val uri = rawArtworkUri.toUri()
        val scheme = uri.scheme?.lowercase()
        return if (scheme != null && scheme in supportedSchemes) {
            uri
        } else {
            null
        }
    }

    private fun providerBackedArtworkUri(context: Context, file: File): Uri? {
        val canonicalFile = runCatching { file.canonicalFile }.getOrElse { file.absoluteFile }
        if (!isInsideAppStorage(context, canonicalFile)) {
            return null
        }

        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", canonicalFile)
        }.getOrNull()
    }

    private fun isInsideAppStorage(context: Context, file: File): Boolean {
        val storageRoots = listOf(context.cacheDir, context.filesDir)
            .mapNotNull { root -> runCatching { root.canonicalFile }.getOrNull() }

        return storageRoots.any { root ->
            file.path == root.path || file.path.startsWith(root.path + File.separator)
        }
    }
}
