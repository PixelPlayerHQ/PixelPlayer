package com.pixel.player.data.provider

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.size.Precision
import com.pixel.player.data.image.EXACT_COVER_SIZE_PARAMETER
import com.pixel.player.data.image.RemoteArtworkCache
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.radio.RadioLibraryStore
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.service.auto.AutoLibraryAccess
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.LocalArtworkUri
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore as BlockingSemaphore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * Hands the library's covers to other apps: the car screen, and the system's media controls.
 *
 * It only ever serves files that are ready on disk. Most callers read synchronously: Bluetooth's
 * AVRCP target (it holds MEDIA_CONTENT_CONTROL, so it may open the published cover) decodes the
 * session's artwork URI on the Bluetooth process's main thread, several times per metadata or
 * playback-state change. Downloading and re-encoding the cover inside that read stalled
 * com.android.bluetooth until it crashed or dropped the headset while streaming. So a cover that is
 * not cached fails fast and is loaded in the background for the next read. Only a verified car
 * screen waits for it a moment: it loads its rows off its main thread, and asks once per row.
 */
class SharedArtworkContentProvider : ContentProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Library {
        fun musicRepository(): MusicRepository
        fun radioLibraryStore(): RadioLibraryStore
        fun playlistPreferencesRepository(): PlaylistPreferencesRepository
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? {
        val appContext = context?.applicationContext ?: return null
        val artwork = parseArtwork(uri.toString(), appContext.packageName) ?: return null
        // Covers are served as cached, in whatever format the server or the audio file had.
        val file = when (artwork) {
            is SharedArtwork.Song -> AlbumArtUtils.getCachedAlbumArtFile(appContext, artwork.songId)
            is SharedArtwork.Cloud -> resolveCachedCloudArtwork(appContext.cacheDir, artwork.rawUri)
            is SharedArtwork.Picture -> artwork.cacheFile(appContext.cacheDir)
        }
        return file?.takeIf { it.isFile && it.canRead() }
            ?.let(RemoteArtworkCache::imageMimeType)
            ?: DEFAULT_CONTENT_TYPE
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") {
            throw FileNotFoundException("Shared artwork provider is read-only")
        }

        val appContext = context?.applicationContext
            ?: throw FileNotFoundException("Artwork provider is unavailable")
        val callingUid = Binder.getCallingUid()
        val isSelfCaller = callingUid == appContext.applicationInfo.uid
        val isCarHost = !isSelfCaller && AutoLibraryAccess.isCarHost(appContext, callingUid)
        if (!isCarHost) enforceArtworkReadAccess(uri, appContext)
        val artwork = parseArtwork(uri.toString(), appContext.packageName)
            ?: throw FileNotFoundException("Unsupported artwork URI")

        val file = if (isSelfCaller && artwork is SharedArtwork.Song) {
            AlbumArtUtils.ensureAlbumArtCachedFile(appContext, artwork.songId)?.takeIf { it.isFile && it.canRead() }
        } else {
            openableFile(appContext, artwork, mayWait = isCarHost)
        } ?: throw FileNotFoundException("Artwork is not available yet")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        val fileDescriptor = openFile(uri, mode)
        return AssetFileDescriptor(fileDescriptor, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    /**
     * Some vendor System UI implementations reject URI grants before attempting to open a
     * non-exported provider. The provider is therefore exported for compatibility, while every
     * file open still requires our own UID, a verified car screen, a grant issued by the media
     * session, or a privileged media surface reading what the session currently publishes. The
     * manifest sets `forceUriPermissions`, without which Android records no grants for an exported
     * provider that has no permission of its own.
     *
     * A car screen may browse the whole library, so it may read every cover too and doesn't get
     * here. It is recognised by its package and signature rather than by a grant, which Android
     * drops when the app is updated or stopped.
     *
     * System UI's media controls read the platform session's artwork URI without ever
     * connecting as a Media3 controller, so they never receive a grant. They hold
     * MEDIA_CONTENT_CONTROL (signature|privileged) and already see the session's metadata;
     * they may open only the artwork that metadata currently points at, not arbitrary songs.
     */
    private fun enforceArtworkReadAccess(uri: Uri, appContext: Context) {
        val callingUid = Binder.getCallingUid()
        val callingPid = Binder.getCallingPid()
        val permissionResult = appContext.checkUriPermission(
            uri,
            callingPid,
            callingUid,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        val mediaControlResult = appContext.checkPermission(
            Manifest.permission.MEDIA_CONTENT_CONTROL,
            callingPid,
            callingUid,
        )
        if (
            !hasArtworkReadAccess(
                callingUid = callingUid,
                providerUid = appContext.applicationInfo.uid,
                uriPermissionResult = permissionResult,
                mediaContentControlResult = mediaControlResult,
                isPublishedSessionArtwork = isPublishedSessionArtwork(uri.toString(), appContext.packageName),
            )
        ) {
            // FileNotFoundException is intentionally used here: media clients commonly treat a
            // missing cover as optional, whereas vendor System UI code may crash on SecurityException.
            throw FileNotFoundException("Artwork URI has not been granted to the caller")
        }
    }

    /**
     * The file to serve for [artwork] now, or null. What is missing is loaded in the background;
     * with [mayWait] the caller gets it if that doesn't take long.
     */
    private fun openableFile(appContext: Context, artwork: SharedArtwork, mayWait: Boolean): File? {
        val cached = lookUp(appContext, artwork)
        if (cached.canImprove) {
            val loading = startLoading(appContext, artwork)
            if (cached.file == null && mayWait && waitFor(loading)) return lookUp(appContext, artwork).file
        }
        return cached.file
    }

    /**
     * What the cache has for an artwork: the [file] other apps can be given, and whether loading it
     * [canImprove] on that. It can't when there is no cover, or only one too large to share.
     */
    private class CachedArtwork(val file: File?, val canImprove: Boolean)

    private fun lookUp(appContext: Context, artwork: SharedArtwork): CachedArtwork = when (artwork) {
        is SharedArtwork.Song -> {
            var isMissing = false
            val file = AlbumArtUtils.getOrWarmCachedAlbumArtFile(appContext, artwork.songId) { _, _ -> isMissing = true }
            CachedArtwork(file?.takeIf { isSafeForExternalArtworkReader(it) }, canImprove = isMissing)
        }
        is SharedArtwork.Cloud -> {
            val file = resolveCachedCloudArtwork(appContext.cacheDir, artwork.rawUri)
            file?.let(RemoteArtworkCache::touchIfStale)
            CachedArtwork(file, canImprove = needsCloudDownload(appContext.cacheDir, artwork.rawUri, file))
        }
        is SharedArtwork.Picture -> {
            val file = artwork.cacheFile(appContext.cacheDir).takeIf { isSafeForExternalArtworkReader(it) }
            file?.let(RemoteArtworkCache::touchIfStale)
            CachedArtwork(file, canImprove = file == null)
        }
    }

    /** Loads [artwork] into the cache, unless that is under way already. */
    private fun startLoading(appContext: Context, artwork: SharedArtwork): Job =
        loadsInProgress.computeIfAbsent(artwork) {
            // Started below: a load that finishes at once must find itself in the map to leave it.
            loadScope.launch(start = CoroutineStart.LAZY) {
                try {
                    load(appContext, artwork)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag(TAG).w(e, "Could not load a cover for other apps")
                } finally {
                    loadsInProgress.remove(artwork)
                }
            }
        }.also { it.start() }

    private suspend fun load(appContext: Context, artwork: SharedArtwork) {
        when (artwork) {
            is SharedArtwork.Song -> withContext(localLoadDispatcher) {
                AlbumArtUtils.ensureAlbumArtCachedFile(appContext, artwork.songId)
            }
            is SharedArtwork.Cloud -> remoteLoads.withPermit {
                // The fetcher stores the file; the decoded image isn't needed.
                loadImage(appContext, Uri.parse(artwork.rawUri))
            }
            is SharedArtwork.Picture -> {
                val source = sourceOfVersion(sourcesOf(appContext, artwork), artwork.version) ?: return
                remoteLoads.withPermit {
                    val bitmap = (loadImage(appContext, source).drawable as? BitmapDrawable)?.bitmap ?: return
                    storePicture(artwork.cacheFile(appContext.cacheDir), bitmap)
                }
            }
        }
    }

    private suspend fun loadImage(appContext: Context, data: Any): ImageResult =
        appContext.imageLoader.execute(
            ImageRequest.Builder(appContext)
                .data(data)
                .size(RemoteArtworkCache.DEFAULT_COVER_SIZE_PX)
                .setParameter(EXACT_COVER_SIZE_PARAMETER, true)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
        )

    /**
     * The address or path of a [picture], looked up by its id: a caller must not be able to have
     * the app open an address or a file of its choice. An artist can come with the online photo
     * first and with the one from the music folder a moment later.
     */
    private suspend fun sourcesOf(appContext: Context, picture: SharedArtwork.Picture): Flow<String?> {
        val library = EntryPointAccessors.fromApplication(appContext, Library::class.java)
        return when (picture.kind) {
            PictureKind.ARTIST -> picture.id.toLongOrNull()
                ?.let { id -> library.musicRepository().getArtistById(id).map { it?.effectiveImageUrl } }
                ?: emptyFlow()
            PictureKind.STATION -> flowOf(library.radioLibraryStore().knownStations()[picture.id]?.favicon)
            PictureKind.PLAYLIST ->
                flowOf(library.playlistPreferencesRepository().getPlaylistOnce(picture.id)?.coverImageUri)
        }
    }

    private suspend fun storePicture(file: File, bitmap: Bitmap) = withContext(Dispatchers.IO) {
        // Station logos are often drawn on a transparent background, which JPEG would turn black.
        val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        RemoteArtworkCache.store(file) { output ->
            if (!bitmap.compress(format, PICTURE_JPEG_QUALITY, output)) throw IOException("Could not encode $file")
        }
    }

    /**
     * Waits for [loading] on this binder thread; false when it takes too long, or when so many
     * reads wait already that playback commands would run out of threads.
     */
    private fun waitFor(loading: Job): Boolean {
        if (!waitingReads.tryAcquire()) return false
        return try {
            runBlocking { withTimeoutOrNull(CAR_READ_WAIT_MS) { loading.join() } } != null
        } finally {
            waitingReads.release()
        }
    }

    companion object {
        private const val AUTHORITY_SUFFIX = ".artwork"
        private const val PATH_SONG = "song"
        private const val PATH_CLOUD = "cloud"
        private const val PICTURE_VERSION_QUERY = "v="
        private const val DEFAULT_CONTENT_TYPE = "image/jpeg"
        private const val TAG = "SharedArtwork"
        private const val PICTURE_JPEG_QUALITY = 90
        private const val CAR_READ_WAIT_MS = 2_500L

        /** Looking through the music folders of many artists takes a while after a start. */
        private const val PICTURE_SOURCE_WAIT_MS = 15_000L

        /** Of the 15 binder threads of the process, which also carry the playback commands. */
        private const val MAX_WAITING_READS = 8
        private const val PARALLEL_LOADS = 3
        private val CLOUD_ARTWORK_SCHEMES = setOf("navidrome_cover", "jellyfin_cover")

        private val loadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val localLoadDispatcher = Dispatchers.IO.limitedParallelism(PARALLEL_LOADS)
        private val remoteLoads = Semaphore(PARALLEL_LOADS)
        private val waitingReads = BlockingSemaphore(MAX_WAITING_READS)
        private val loadsInProgress = ConcurrentHashMap<SharedArtwork, Job>()

        /*
         * Covers are cached server-resized to about 500 px, i.e. tens to a few hundred KB. A
         * larger file means the server ignored the size and sent the original, which readers
         * such as Bluetooth would decode at full resolution in their own process.
         */
        internal const val MAX_SHARED_CLOUD_ARTWORK_BYTES = 2L * 1024 * 1024

        /*
         * The byte limit doesn't bound the decoded size: a highly compressed original can be
         * small on disk and still decode to a huge bitmap, so the dimensions are checked too.
         */
        internal const val MAX_SHARED_CLOUD_ARTWORK_DIMENSION_PX = 2048

        /**
         * The cached cover file for [rawArtworkUri] to serve as-is, or null. The app caches a cover
         * in the sizes its screens asked for: the shared size is the first choice, then a larger
         * copy, then a smaller one.
         */
        internal fun resolveCachedCloudArtwork(
            cacheDir: File,
            rawArtworkUri: String,
            readArtworkImageBounds: (File) -> ArtworkImageBounds? = ::decodeArtworkImageBounds,
        ): File? {
            if (!isSupportedCloudArtworkUri(rawArtworkUri)) return null
            return RemoteArtworkCache.cacheFilesFor(cacheDir, rawArtworkUri)
                .firstOrNull { isSafeForExternalArtworkReader(it, readArtworkImageBounds) }
        }

        /**
         * Whether to download [rawArtworkUri] in the shared size, with [served] being what the
         * cache has to offer. Not when that size is cached but too large to serve: the server
         * ignores the size, and would send the same original again.
         */
        internal fun needsCloudDownload(cacheDir: File, rawArtworkUri: String, served: File?): Boolean {
            val sharedSize = RemoteArtworkCache.cacheFileFor(cacheDir, rawArtworkUri) ?: return false
            if (served == sharedSize || RemoteArtworkCache.isCachedImage(sharedSize)) return false
            return served == null || served in RemoteArtworkCache.smallerCacheFilesFor(cacheDir, rawArtworkUri)
        }

        internal fun isSafeForExternalArtworkReader(
            file: File,
            readArtworkImageBounds: (File) -> ArtworkImageBounds? = ::decodeArtworkImageBounds,
        ): Boolean {
            if (!file.isFile || !file.canRead()) return false
            if (file.length() <= 0L || file.length() > MAX_SHARED_CLOUD_ARTWORK_BYTES) return false
            if (!RemoteArtworkCache.isCachedImage(file)) return false
            val bounds = readArtworkImageBounds(file) ?: return false
            return bounds.width <= MAX_SHARED_CLOUD_ARTWORK_DIMENSION_PX &&
                bounds.height <= MAX_SHARED_CLOUD_ARTWORK_DIMENSION_PX
        }

        /** Reads only the image header; null when the platform can't decode it. */
        private fun decodeArtworkImageBounds(file: File): ArtworkImageBounds? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            return ArtworkImageBounds(options.outWidth, options.outHeight)
                .takeIf { it.width > 0 && it.height > 0 }
        }

        fun authority(packageName: String): String = packageName + AUTHORITY_SUFFIX

        fun buildSongUri(
            context: Context,
            songId: Long,
            cacheBustToken: String? = null
        ): Uri = buildSongUri(context.packageName, songId, cacheBustToken)

        internal fun buildSongUri(
            packageName: String,
            songId: Long,
            cacheBustToken: String? = null
        ): Uri {
            return Uri.parse(buildSongUriString(packageName, songId, cacheBustToken))
        }

        fun buildCloudUri(context: Context, rawArtworkUri: String): Uri? {
            return buildCloudUriString(context.packageName, rawArtworkUri)?.let(Uri::parse)
        }

        internal fun buildCloudUriString(
            packageName: String,
            rawArtworkUri: String,
        ): String? {
            if (!isSupportedCloudArtworkUri(rawArtworkUri)) return null
            val encodedUri = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(rawArtworkUri.toByteArray(Charsets.UTF_8))
            return "content://${authority(packageName)}/$PATH_CLOUD/$encodedUri"
        }

        internal fun parseCloudArtworkUri(
            uriString: String,
            packageName: String? = null,
        ): String? {
            val expectedPrefix = packageName
                ?.let(::authority)
                ?.let { "content://$it/$PATH_CLOUD/" }
                ?: return null
            if (!uriString.startsWith(expectedPrefix)) return null

            val encodedUri = uriString
                .removePrefix(expectedPrefix)
                .substringBefore('?')
                .substringBefore('/')
                .takeIf { it.isNotBlank() }
                ?: return null
            val rawArtworkUri = runCatching {
                String(Base64.getUrlDecoder().decode(encodedUri), Charsets.UTF_8)
            }.getOrNull() ?: return null
            return rawArtworkUri.takeIf(::isSupportedCloudArtworkUri)
        }

        /**
         * The shared URI of the [kind] picture of [id], which the app has at [source]. A picture
         * that changes gets another URI, so that nobody shows the old one from its own cache.
         */
        fun buildPictureUri(context: Context, kind: PictureKind, id: String, source: String): Uri =
            Uri.parse(buildPictureUriString(context.packageName, kind, id, source))

        internal fun buildPictureUriString(
            packageName: String,
            kind: PictureKind,
            id: String,
            source: String,
        ): String {
            val encodedId = URLEncoder.encode(id, Charsets.UTF_8.name())
            return "content://${authority(packageName)}/${kind.path}/$encodedId?$PICTURE_VERSION_QUERY${versionOf(source)}"
        }

        private fun versionOf(source: String): String {
            // A picture the user picks for an artist replaces the file of the last one.
            val changedAt = if (source.startsWith("/")) File(source).lastModified() else 0L
            return (31 * source.hashCode() + changedAt.hashCode()).toUInt().toString(radix = 36)
        }

        /**
         * The one of [sources] that a URI with [version] was built for, or null when it doesn't
         * come in time. Another picture must not be cached under that version: it would stay.
         */
        internal suspend fun sourceOfVersion(sources: Flow<String?>, version: String): String? =
            withTimeoutOrNull(PICTURE_SOURCE_WAIT_MS) {
                sources.firstOrNull { it != null && versionOf(it) == version }
            }

        private fun parsePicture(uriString: String, packageName: String): SharedArtwork.Picture? {
            val path = uriString.removePrefix("content://${authority(packageName)}/")
                .takeIf { it.length < uriString.length }
                ?: return null
            val kind = PictureKind.entries.firstOrNull { path.startsWith("${it.path}/") } ?: return null
            val id = runCatching {
                URLDecoder.decode(path.removePrefix("${kind.path}/").substringBefore('?'), Charsets.UTF_8.name())
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
            val version = path.substringAfter('?', missingDelimiterValue = "").removePrefix(PICTURE_VERSION_QUERY)
            return SharedArtwork.Picture(kind, id, version)
        }

        /** What [uriString] points at, or null when it is no URI of this provider. */
        internal fun parseArtwork(uriString: String, packageName: String): SharedArtwork? =
            parseSongId(uriString, packageName)?.let { SharedArtwork.Song(it) }
                ?: parseCloudArtworkUri(uriString, packageName)?.let { SharedArtwork.Cloud(it) }
                ?: parsePicture(uriString, packageName)

        /**
         * Turns a URI made by [buildSongUri] or [buildCloudUri] back into the one the library
         * uses, so a cover has a single identity inside the app. Other URIs are returned as is.
         */
        internal fun toInternalArtworkUri(uriString: String, packageName: String): String {
            parseSongId(uriString, packageName)?.let { songId ->
                val token = LocalArtworkUri.extractCacheBustToken(uriString)
                return LocalArtworkUri.buildSongUri(songId) + token?.let { "?t=$it" }.orEmpty()
            }
            return parseCloudArtworkUri(uriString, packageName) ?: uriString
        }

        private fun isSupportedCloudArtworkUri(rawArtworkUri: String): Boolean {
            val scheme = rawArtworkUri.substringBefore(':', missingDelimiterValue = "")
                .lowercase()
            return scheme in CLOUD_ARTWORK_SCHEMES && rawArtworkUri.startsWith("$scheme://")
        }

        internal fun buildSongUriString(
            packageName: String,
            songId: Long,
            cacheBustToken: String? = null
        ): String {
            val baseUri = "content://${authority(packageName)}/$PATH_SONG/$songId"
            return cacheBustToken
                ?.takeIf { it.isNotBlank() }
                ?.let { "$baseUri?t=$it" }
                ?: baseUri
        }

        internal fun parseSongId(uri: Uri, packageName: String? = null): Long? {
            return parseSongId(uri.toString(), packageName)
        }

        internal fun parseSongId(uriString: String, packageName: String? = null): Long? {
            val expectedPrefix = packageName
                ?.let(::authority)
                ?.let { "content://$it/$PATH_SONG/" }

            if (expectedPrefix != null && !uriString.startsWith(expectedPrefix)) {
                return null
            }

            val basePrefix = expectedPrefix ?: run {
                val authoritySeparator = "://"
                val schemeSplit = uriString.indexOf(authoritySeparator)
                if (schemeSplit < 0) return null
                val pathStart = uriString.indexOf('/', schemeSplit + authoritySeparator.length)
                if (pathStart < 0) return null
                val pathPrefix = uriString.substring(pathStart)
                if (!pathPrefix.startsWith("/$PATH_SONG/")) return null
                uriString.substring(0, pathStart) + "/$PATH_SONG/"
            }

            val songIdSegment = uriString
                .removePrefix(basePrefix)
                .substringBefore('?')
                .substringBefore('/')

            if (songIdSegment.isBlank()) {
                return null
            }
            return songIdSegment.toLongOrNull()
        }

        internal fun hasArtworkReadAccess(
            callingUid: Int,
            providerUid: Int,
            uriPermissionResult: Int,
            mediaContentControlResult: Int,
            isPublishedSessionArtwork: Boolean,
        ): Boolean {
            return callingUid == providerUid ||
                uriPermissionResult == PackageManager.PERMISSION_GRANTED ||
                (mediaContentControlResult == PackageManager.PERMISSION_GRANTED && isPublishedSessionArtwork)
        }

        /*
         * Artwork the media session currently publishes to platform surfaces, keyed by what the
         * URI points at (song id or raw cloud URI) so cache-bust tokens don't matter. A few recent
         * entries are kept because System UI may load a cover just after the track changes.
         */
        private const val MAX_PUBLISHED_SESSION_ARTWORK = 3
        private val publishedSessionArtwork = ArrayDeque<String>(MAX_PUBLISHED_SESSION_ARTWORK)

        /** Records artwork exposed through the session's current metadata. */
        fun publishSessionArtwork(packageName: String, artworkUri: String) {
            val key = artworkKey(artworkUri, packageName) ?: return
            synchronized(publishedSessionArtwork) {
                if (publishedSessionArtwork.lastOrNull() == key) return
                publishedSessionArtwork.remove(key)
                publishedSessionArtwork.addLast(key)
                while (publishedSessionArtwork.size > MAX_PUBLISHED_SESSION_ARTWORK) {
                    publishedSessionArtwork.removeFirst()
                }
            }
        }

        internal fun isPublishedSessionArtwork(uriString: String, packageName: String): Boolean {
            val key = artworkKey(uriString, packageName) ?: return false
            return synchronized(publishedSessionArtwork) { key in publishedSessionArtwork }
        }

        internal fun clearPublishedSessionArtwork() {
            synchronized(publishedSessionArtwork) { publishedSessionArtwork.clear() }
        }

        private fun artworkKey(uriString: String, packageName: String): String? =
            parseSongId(uriString, packageName)?.let { "song:$it" }
                ?: parseCloudArtworkUri(uriString, packageName)?.let { "cloud:$it" }
    }
}

internal data class ArtworkImageBounds(val width: Int, val height: Int)

/** Pictures of the library that belong to no song; [path] starts their shared URIs. */
enum class PictureKind(val path: String) {
    ARTIST("artist"),
    STATION("station"),
    PLAYLIST("playlist"),
}

/** What a URI of [SharedArtworkContentProvider] points at. */
internal sealed interface SharedArtwork {
    data class Song(val songId: Long) : SharedArtwork

    /** A server cover, named by the `navidrome_cover://` or `jellyfin_cover://` URI the library uses. */
    data class Cloud(val rawUri: String) : SharedArtwork

    data class Picture(val kind: PictureKind, val id: String, val version: String) : SharedArtwork {
        /** The copy that was shrunk for other apps. The id and version come from the caller, so they are hashed. */
        fun cacheFile(cacheDir: File): File {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("${kind.path}/$id?$version".toByteArray())
                .joinToString("") { "%02x".format(it) }
            return File(cacheDir, "${RemoteArtworkCache.SHARED_IMAGE_PREFIX}$digest.img")
        }
    }
}
