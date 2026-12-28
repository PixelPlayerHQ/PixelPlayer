package com.pixel.player.utils

import android.content.Context
import android.content.res.Resources
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.pixel.player.data.provider.SharedArtworkContentProvider
import com.pixel.player.data.model.Song
import com.pixel.player.data.radio.RadioStationMedia
import java.io.File

object MediaItemBuilder {
    private const val EXTERNAL_MEDIA_ID_PREFIX = "external:"
    private const val EXTERNAL_EXTRA_PREFIX = "com.pixel.player.external."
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
    private val CLOUD_ARTWORK_SCHEMES = setOf(
        "navidrome_cover",
        "jellyfin_cover",
    )
    private val SUPPORTED_INTERNAL_ARTWORK_SCHEMES = setOf(
        LocalArtworkUri.SCHEME,
        *CLOUD_ARTWORK_SCHEMES.toTypedArray(),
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
    /**
     * Playlist a queued item was started from. TransitionController reads it to find the
     * playlist's default and per-pair transition rules, so every place that rebuilds a queued
     * item (session resolution, queue reshuffle, snapshot restore) has to carry it over.
     */
    const val EXTRA_PLAYLIST_ID = "playlistId"

    fun playlistIdOf(item: MediaItem): String? =
        item.mediaMetadata.extras?.getString(EXTRA_PLAYLIST_ID)?.takeIf { it.isNotBlank() }

    /**
     * Index of a queued item in the order from before shuffle was turned on. It tells copies of a
     * song apart, which the media id and the playlist cannot.
     */
    const val EXTRA_ORIGINAL_POSITION = "originalPosition"

    fun originalPositionOf(item: MediaItem): Int? =
        item.mediaMetadata.extras?.takeIf { it.containsKey(EXTRA_ORIGINAL_POSITION) }?.getInt(EXTRA_ORIGINAL_POSITION)

    /** Returns [item] tagged with its [position] in the original order, keeping its other extras. */
    fun withOriginalPosition(item: MediaItem, position: Int): MediaItem {
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply {
            putInt(EXTRA_ORIGINAL_POSITION, position)
        }
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    /**
     * When the user queued an item with Play next or Add to queue, in epoch ms. These play before
     * the rest of the queue (see [QueuePlacement]); an item without it was not queued that way.
     */
    const val EXTRA_QUEUED_BY_HAND_AT = "queuedByHandAt"

    fun queuedByHandAtOf(item: MediaItem): Long? =
        item.mediaMetadata.extras?.takeIf { it.containsKey(EXTRA_QUEUED_BY_HAND_AT) }?.getLong(EXTRA_QUEUED_BY_HAND_AT)

    fun isQueuedByHand(item: MediaItem): Boolean = queuedByHandAtOf(item) != null

    /** Returns [item] marked as queued by hand at [atMs], or without that mark when null. */
    fun withQueuedByHandAt(item: MediaItem, atMs: Long?): MediaItem {
        if (queuedByHandAtOf(item) == atMs) return item
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply {
            if (atMs == null) remove(EXTRA_QUEUED_BY_HAND_AT) else putLong(EXTRA_QUEUED_BY_HAND_AT, atMs)
        }
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    /** Returns [item], built again for the queue entry [entry], with what belongs to the entry and not to the song. */
    fun withEntryTagsOf(entry: MediaItem, item: MediaItem): MediaItem {
        val tagged = withQueuedByHandAt(withPlaylistId(item, playlistIdOf(entry)), queuedByHandAtOf(entry))
        return originalPositionOf(entry)?.let { withOriginalPosition(tagged, it) } ?: tagged
    }

    /** Returns [item] tagged with [playlistId], keeping its other extras. */
    fun withPlaylistId(item: MediaItem, playlistId: String?): MediaItem {
        if (playlistId.isNullOrBlank() || playlistIdOf(item) == playlistId) return item
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply {
            putString(EXTRA_PLAYLIST_ID, playlistId)
        }
        return item.buildUpon()
            .setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }

    /**
     * Returns [item] with the cover [rawArtworkUri], or null when it already has that one. The
     * item may name it by the address other apps get.
     */
    fun withArtwork(item: MediaItem, rawArtworkUri: String, packageName: String): MediaItem? {
        val current = item.mediaMetadata.artworkUri?.toString()
        if (current != null && SharedArtworkContentProvider.toInternalArtworkUri(current, packageName) == rawArtworkUri) {
            return null
        }
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply {
            putString(EXTERNAL_EXTRA_ALBUM_ART, rawArtworkUri)
        }
        return item.buildUpon()
            .setMediaMetadata(
                item.mediaMetadata.buildUpon()
                    .setArtworkUri(artworkUri(rawArtworkUri) ?: return null)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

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
    const val EXTERNAL_EXTRA_CUE_START_MS = EXTERNAL_EXTRA_PREFIX + "CUE_START_MS"
    const val EXTERNAL_EXTRA_CUE_END_MS = EXTERNAL_EXTRA_PREFIX + "CUE_END_MS"

    /** The stored names of an item whose placeholders [withNameLabels] replaced. */
    private const val EXTRA_STORED_TITLE = EXTERNAL_EXTRA_PREFIX + "STORED_TITLE"
    private const val EXTRA_STORED_ARTIST = EXTERNAL_EXTRA_PREFIX + "STORED_ARTIST"
    private const val EXTRA_STORED_ALBUM = EXTERNAL_EXTRA_PREFIX + "STORED_ALBUM"

    /**
     * [metadata] with the placeholders of missing tags in the app's language, for whoever shows
     * the session. The app reads the names of its songs back with [withStoredNames], because it
     * recognises a missing tag by the placeholder. Returns [metadata] itself when nothing changes.
     */
    fun withNameLabels(metadata: MediaMetadata, resources: Resources): MediaMetadata {
        val title = metadata.title?.toString()
        val artist = metadata.artist?.toString()
        val album = metadata.albumTitle?.toString()
        val titleLabel = title?.let(resources::titleLabel)
        val artistLabel = artist?.let(resources::artistLabel)
        val albumLabel = album?.let(resources::albumLabel)
        if (titleLabel == title && artistLabel == artist && albumLabel == album) return metadata
        val extras = Bundle(metadata.extras ?: Bundle()).apply {
            if (titleLabel != title) putString(EXTRA_STORED_TITLE, title)
            if (artistLabel != artist) putString(EXTRA_STORED_ARTIST, artist)
            if (albumLabel != album) putString(EXTRA_STORED_ALBUM, album)
        }
        return metadata.buildUpon()
            .setTitle(titleLabel)
            .setArtist(artistLabel)
            .setAlbumTitle(albumLabel)
            .setExtras(extras)
            .build()
    }

    /** Undoes [withNameLabels] on an item read from the session. */
    fun withStoredNames(item: MediaItem): MediaItem {
        val metadata = item.mediaMetadata
        val extras = metadata.extras ?: return item
        val title = extras.getString(EXTRA_STORED_TITLE)
        val artist = extras.getString(EXTRA_STORED_ARTIST)
        val album = extras.getString(EXTRA_STORED_ALBUM)
        if (title == null && artist == null && album == null) return item
        val storedExtras = Bundle(extras).apply {
            remove(EXTRA_STORED_TITLE)
            remove(EXTRA_STORED_ARTIST)
            remove(EXTRA_STORED_ALBUM)
        }
        return item.buildUpon()
            .setMediaMetadata(
                metadata.buildUpon()
                    .setTitle(title ?: metadata.title)
                    .setArtist(artist ?: metadata.artist)
                    .setAlbumTitle(album ?: metadata.albumTitle)
                    .setExtras(storedExtras)
                    .build()
            )
            .build()
    }

    fun build(song: Song): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(playbackUri(song))
            .setMimeType(playbackMimeType(song))
            .setMediaMetadata(buildMediaMetadataForSong(song))
        cueClippingConfiguration(song)?.let(builder::setClippingConfiguration)
        return builder.build()
    }

    fun buildForExternalController(context: Context, song: Song): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(playbackUri(song))
            .setMimeType(playbackMimeType(song))
            .setMediaMetadata(
                buildMediaMetadataForSong(
                    song = song,
                    exposedArtworkUri = externalControllerArtworkUri(context, song.albumArtUriString)
                )
            )
        cueClippingConfiguration(song)?.let(builder::setClippingConfiguration)
        return builder.build()
    }

    /**
     * Playback window of a CUE sheet track. ExoPlayer's default media source factory wraps the
     * image in a ClippingMediaSource, whose duration and positions are relative to the window.
     */
    fun cueClippingConfiguration(song: Song): MediaItem.ClippingConfiguration? {
        val startMs = song.cueStartMs ?: return null
        val endMs = song.cueEndMs ?: return null
        if (startMs < 0L || endMs <= startMs) return null
        return MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .setEndPositionMs(endMs)
            .build()
    }

    fun cueClippingConfiguration(startMs: Long?, endMs: Long?): MediaItem.ClippingConfiguration? {
        if (startMs == null || endMs == null || startMs < 0L || endMs <= startMs) return null
        return MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .setEndPositionMs(endMs)
            .build()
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
     * Artwork URIs are surfaced to external controllers, widgets, and system media surfaces.
     * Keep only schemes that these surfaces can usually resolve, and normalize raw paths.
     */
    fun artworkUri(rawArtworkUri: String?): Uri? {
        return normalizeArtworkUri(rawArtworkUri, SUPPORTED_INTERNAL_ARTWORK_SCHEMES)
    }

    internal fun isSupportedInternalArtworkScheme(scheme: String): Boolean {
        return scheme.lowercase() in SUPPORTED_INTERNAL_ARTWORK_SCHEMES
    }

    fun externalControllerArtworkUri(context: Context, rawArtworkUri: String?): Uri? {
        if (LocalArtworkUri.isLocalArtworkUri(rawArtworkUri)) {
            val songId = rawArtworkUri?.let(LocalArtworkUri::parseSongId) ?: return null
            return SharedArtworkContentProvider.buildSongUri(
                context = context.applicationContext,
                songId = songId,
                cacheBustToken = LocalArtworkUri.extractCacheBustToken(rawArtworkUri)
            )
        }

        LocalArtworkUri.parseSongIdFromVolatileArtworkUri(rawArtworkUri)?.let { songId ->
            return SharedArtworkContentProvider.buildSongUri(
                context = context.applicationContext,
                songId = songId,
                cacheBustToken = LocalArtworkUri.extractCacheBustToken(rawArtworkUri)
            )
        }

        val internalArtworkUri = normalizeArtworkUri(
            rawArtworkUri,
            CLOUD_ARTWORK_SCHEMES
        )
        if (internalArtworkUri != null) {
            return SharedArtworkContentProvider.buildCloudUri(
                context = context.applicationContext,
                rawArtworkUri = internalArtworkUri.toString()
            )
        }

        val normalizedUri = normalizeArtworkUri(rawArtworkUri, SUPPORTED_EXTERNAL_ARTWORK_SCHEMES)
            ?: return null
        return when (normalizedUri.scheme?.lowercase()) {
            "file" -> normalizedUri.path
                ?.takeIf { it.isNotBlank() }
                ?.let(::File)
                ?.let { file -> providerBackedArtworkUri(context, file) ?: normalizedUri }
                ?: normalizedUri
            null -> null
            else -> normalizedUri
        }
    }

    @OptIn(UnstableApi::class)
    private fun buildMediaMetadataForSong(
        song: Song,
        exposedArtworkUri: Uri? = artworkUri(song.albumArtUriString)
    ): MediaMetadata {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.displayArtist)
            .setAlbumTitle(song.album)
        if (RadioStationMedia.isStation(song.id)) {
            metadataBuilder
                .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                .setStation(song.album)
        }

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
            song.cueStartMs?.let { putLong(EXTERNAL_EXTRA_CUE_START_MS, it) }
            song.cueEndMs?.let { putLong(EXTERNAL_EXTRA_CUE_END_MS, it) }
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

    @Volatile
    private var cachedStorageRoots: Pair<String, List<String>>? = null

    private fun isInsideAppStorage(context: Context, file: File): Boolean {
        val cacheDirPath = context.cacheDir.path
        val filesDirPath = context.filesDir.path
        val cacheKey = "$cacheDirPath|$filesDirPath"
        val storageRootPaths = cachedStorageRoots
            ?.takeIf { it.first == cacheKey }
            ?.second
            ?: listOf(context.cacheDir, context.filesDir)
                .mapNotNull { root -> runCatching { root.canonicalFile.path }.getOrNull() }
                .also { cachedStorageRoots = cacheKey to it }

        return storageRootPaths.any { rootPath ->
            file.path == rootPath || file.path.startsWith(rootPath + File.separator)
        }
    }
}
