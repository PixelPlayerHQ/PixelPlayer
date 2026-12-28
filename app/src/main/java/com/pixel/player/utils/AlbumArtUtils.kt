package com.pixel.player.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.mutableLongStateOf
import androidx.core.content.ContextCompat
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.diagnostics.PerformanceMetrics
import com.pixel.player.data.image.RemoteArtworkCache
import com.pixel.player.data.media.AudioMetadataArtwork
import com.pixel.player.data.media.AudioMetadataReader
import com.pixel.player.data.preferences.UserPreferencesRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AlbumArtLibraryEntryPoint {
    fun musicDao(): MusicDao
}

object AlbumArtUtils {
    // Part of every cache file name. Bump it when covers cached by older versions must not be
    // served any more; AlbumArtCacheManager deletes files of other versions.
    private const val CACHE_VERSION_SUFFIX = "_v5"

    /** Covers being written; they get their real name when they are complete. */
    private const val TEMP_FILE_SUFFIX = ".tmp"
    private const val ABANDONED_TEMP_FILE_AGE_MS = 10L * 60L * 1000L

    // Cached covers are display-only; the source audio file keeps its original art untouched.
    // Embedded covers can be multi-megabyte full-resolution scans, and re-decoding such a blob
    // on every cold artwork load is the dominant avoidable artwork cost. Bounding the cached
    // copy to 1536 px JPEG is invisible on phone-class displays (the full player tops out at
    // 2048 px) while cutting heavy covers to a few hundred KB — far cheaper to decode and
    // lighter on RAM/IPC.
    private const val MAX_CACHED_ART_DIMENSION_PX = 1536

    // A cover may be stored somewhat below the maximum when subsampling lands there directly:
    // a 3000 px cover then decodes to 1500 px (9 MB) instead of 3000 px (36 MB) plus a scaled copy.
    private const val MIN_SUBSAMPLED_ART_DIMENSION_PX = 1100
    private const val CACHED_ART_JPEG_QUALITY = 90

    // Covers with more encoded bytes than this are re-encoded even when their dimensions fit.
    private const val OVERSIZED_CACHED_ART_BYTES = 900L * 1024

    // Folder covers are arbitrary user files with no size ceiling, unlike embedded pictures which
    // a tagger already had to fit into the audio file. Refuse absurd ones before reading them
    // whole into memory to be bounded.
    private const val MAX_EXTERNAL_ART_BYTES = 20L * 1024 * 1024

    // Throttle LRU mtime updates on cached cover files so scrolling and library scans avoid
    // issuing thousands of synchronous utimensat metadata writes on flash storage.
    private const val ARTWORK_MTIME_TOUCH_INTERVAL_MS = 6L * 60L * 60L * 1000L

    private fun touchCachedFileIfStale(file: File) {
        val now = System.currentTimeMillis()
        if (now - file.lastModified() >= ARTWORK_MTIME_TOUCH_INTERVAL_MS) {
            file.setLastModified(now)
        }
    }

    /**
     * Mirrors `UserPreferencesRepository.useFolderAlbumArtFlow`. AlbumArtUtils is a plain object
     * reached from a Coil fetcher and a ContentProvider, so it cannot take a DI dependency; the
     * value is pushed in from PixelPlayerApplication and from SettingsViewModel, the same way as
     * [AlbumArtCacheManager.configuredCacheLimitMb].
     *
     * Null means "not read yet" rather than "disabled" — treating the two alike would let an
     * artwork request that beats startup cache the wrong result permanently.
     */
    @Volatile
    private var folderAlbumArtPreference: Boolean? = null

    fun setFolderAlbumArtPreference(enabled: Boolean) {
        folderAlbumArtPreference = enabled
    }

    /** The mirrored preference, or null if it has not been read yet. */
    fun folderAlbumArtPreferenceOrNull(): Boolean? = folderAlbumArtPreference

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val artworkCacheWriteLock = Any()
    private val artworkCacheGeneration = AtomicLong()

    /** One song's cover being loaded; the fields are guarded by [artworkCacheWriteLock]. */
    private class ArtworkLoad {
        var holders = 0

        /** The song's cover was cleared while it was being read, so the bytes read may be the old ones. */
        var stale = false
    }

    private val artworkLoads = HashMap<Long, ArtworkLoad>()

    /** Lets one load per song run at a time; the others wait for it and can then use its result. */
    private inline fun <T> withArtworkLoad(songId: Long, block: (ArtworkLoad) -> T): T {
        val load = synchronized(artworkCacheWriteLock) {
            artworkLoads.getOrPut(songId, ::ArtworkLoad).apply { holders++ }
        }
        try {
            return synchronized(load) { block(load) }
        } finally {
            synchronized(artworkCacheWriteLock) {
                if (--load.holders == 0) artworkLoads.remove(songId)
            }
        }
    }

    private val _artworkCacheVersion = MutableStateFlow(0L)
    val artworkCacheVersion = _artworkCacheVersion.asStateFlow()
    private val _artworkCacheVersionState = mutableLongStateOf(0L)
    internal val artworkCacheVersionState: Long
        get() = _artworkCacheVersionState.longValue

    /** Publish only after file and Coil caches are cleared, so mounted images can reload safely. */
    internal fun notifyArtworkCacheInvalidated() {
        val next = _artworkCacheVersion.updateAndGet { it + 1L }
        _artworkCacheVersionState.longValue = next
    }

    /** Prevent in-flight reads from restoring covers or miss markers after settings invalidate them. */
    internal fun bumpArtworkCacheGeneration() {
        synchronized(artworkCacheWriteLock) {
            artworkCacheGeneration.incrementAndGet()
        }
    }

    /** Trusted cover file names, best first. */
    private val commonArtworkFileNames = listOf(
        "cover.jpg", "cover.png", "cover.jpeg",
        "folder.jpg", "folder.png", "folder.jpeg",
        "album.jpg", "album.png", "album.jpeg",
        "albumart.jpg", "albumart.png", "albumart.jpeg",
        "artwork.jpg", "artwork.png", "artwork.jpeg",
        "front.jpg", "front.png", "front.jpeg",
        ".folder.jpg", ".albumart.jpg",
        "thumb.jpg", "thumbnail.jpg",
        "scan.jpg", "scanned.jpg"
    )
    private val genericMixedDirectoryNames = setOf(
        "download",
        "downloads",
        "music",
        "songs",
        "audio",
        "studio",
        "gallery",
        "pictures",
        "photos",
        "images",
        "dcim",
        "camera",
        "screenshots"
    )

    /**
     * Main function to get album art for local songs.
     *
     * Local artwork is embedded-only unless the user opts in to folder covers, which
     * [isFolderAlbumArtEnabled] resolves. That opt-in exists because falling back to folder images such as
     * cover.jpg/thumb.jpg unasked can pick unrelated Gallery files when music is stored in mixed
     * directories, and can duplicate the same image across unrelated tracks.
     */
    fun getAlbumArtUri(
        appContext: Context,
        path: String,
        songId: Long,
        forceRefresh: Boolean
    ): String? {
        return if (hasLocalAlbumArt(appContext, path, songId, forceRefresh)) {
            LocalArtworkUri.buildSongUri(songId)
        } else {
            null
        }
    }

    /**
     * Lightweight scan-time artwork resolution.
     *
     * Full embedded-art extraction can allocate large ByteArrays per song. During a library scan
     * we only store the lazy URI, or null for a song known to have no cover; the normal
     * image-loading path extracts/caches artwork later for visible rows.
     *
     * A file that changed or moved gets a new URI; a rescan of an unchanged one returns the same.
     */
    fun getAlbumArtUriForLibraryScan(
        appContext: Context,
        songId: Long,
        filePath: String,
        forceRefresh: Boolean
    ): String? {
        if (forceRefresh) clearCacheForSong(appContext, songId)

        val cachedFile = getCachedAlbumArtFile(appContext, songId)
        if (cachedFile.length() > 0L) {
            touchCachedFileIfStale(cachedFile)
        } else if (noArtMarkerFile(appContext, songId).exists()) {
            return null
        }
        return LocalArtworkUri.buildSongUriForFile(songId, filePath)
    }

    /**
     * The song's cached cover. Without one, [scheduleWarmup] is called to load it for the next time,
     * unless the song is known to have none.
     */
    internal fun getOrWarmCachedAlbumArtFile(
        appContext: Context,
        songId: Long,
        scheduleWarmup: (Context, Long) -> Unit
    ): File? {
        val file = getCachedAlbumArtFile(appContext, songId)
        if (file.isFile && file.canRead() && file.length() > 0L) return file
        if (!noArtMarkerFile(appContext, songId).exists()) {
            scheduleWarmup(appContext, songId)
        }
        return null
    }

    /**
     * Whether the song's cover is cached or known to be missing, so that [ensureAlbumArtCachedFile]
     * answers without reading the audio file.
     */
    internal fun isAlbumArtResolved(appContext: Context, songId: Long): Boolean =
        getCachedAlbumArtFile(appContext, songId).length() > 0L || noArtMarkerFile(appContext, songId).exists()

    /** The song's cached cover, extracted first if needed, or null when it has none or it can't be read. */
    fun ensureAlbumArtCachedFile(
        appContext: Context,
        songId: Long,
        filePath: String? = null
    ): File? {
        val cachedFile = getCachedAlbumArtFile(appContext, songId)
        val noArtFile = noArtMarkerFile(appContext, songId)

        if (cachedFile.length() > 0L) {
            touchCachedFileIfStale(cachedFile)
            PerformanceMetrics.increment(PerformanceMetrics.Counters.ARTWORK_CACHE_HIT)
            return cachedFile
        }
        if (noArtFile.exists()) {
            return null
        }
        PerformanceMetrics.increment(PerformanceMetrics.Counters.ARTWORK_CACHE_MISS)

        return withArtworkLoad(songId) { load ->
            when {
                // Another request loaded this cover while this one waited.
                cachedFile.length() > 0L -> cachedFile
                noArtFile.exists() -> null
                else -> loadAndCacheAlbumArt(appContext, songId, filePath, load)
            }
        }
    }

    private fun loadAndCacheAlbumArt(
        appContext: Context,
        songId: Long,
        filePath: String?,
        load: ArtworkLoad
    ): File? {
        val cachedFile = getCachedAlbumArtFile(appContext, songId)
        val noArtFile = noArtMarkerFile(appContext, songId)

        while (true) {
            val generation = synchronized(artworkCacheWriteLock) {
                load.stale = false
                artworkCacheGeneration.get()
            }
            // A cover is also cleared because its file moved, so each attempt asks where it is now.
            val audioFile = File(filePath ?: resolveSongPath(appContext, songId) ?: return null)
            if (!audioFile.exists()) return null

            // Folder covers outrank embedded pictures when the user has opted in: a cover.jpg is
            // usually the full-resolution original, while embedded art is often a downscaled copy.
            val artwork = readExternalAlbumArtBytes(audioFile.path, isFolderAlbumArtEnabled(appContext))
                ?: extractEmbeddedAlbumArtBytes(audioFile.path)
            val tempFile = artwork?.let {
                writeArtworkTempFile(cachedFile, boundArtworkForCache(it)) ?: return null
            }

            synchronized(artworkCacheWriteLock) {
                when {
                    generation != artworkCacheGeneration.get() -> {
                        tempFile?.delete()
                        return null
                    }
                    // Read the edited file again.
                    load.stale -> tempFile?.delete()
                    tempFile == null -> {
                        // A file that disappeared while it was being read says nothing about its cover.
                        if (audioFile.exists()) runCatching { noArtFile.createNewFile() }
                        return null
                    }
                    else -> {
                        // Readers see either no file or the whole cover, never a part of it.
                        if (!tempFile.renameTo(cachedFile)) {
                            tempFile.delete()
                            return null
                        }
                        noArtFile.delete()
                        val writtenBytes = cachedFile.length()
                        appScope.launch { AlbumArtCacheManager.onCoverCached(appContext, writtenBytes) }
                        return cachedFile
                    }
                }
            }
        }
    }

    /**
     * Writes [bytes] to a new file next to [target], or returns null when that fails, e.g. because
     * the storage is full. The name keeps the cache prefix, so [AlbumArtCacheManager] finds a file
     * left behind by a killed process.
     */
    private fun writeArtworkTempFile(target: File, bytes: ByteArray): File? {
        var tempFile: File? = null
        return try {
            File.createTempFile("${target.name}.", TEMP_FILE_SUFFIX, target.parentFile)
                .also { tempFile = it }
                .apply { writeBytes(bytes) }
        } catch (e: IOException) {
            Timber.tag("AlbumArtUtils").w(e, "Failed to write artwork to the cache")
            tempFile?.delete()
            null
        }
    }

    /**
     * The original cover bytes of the audio file at [filePath], for export: not the bounded display
     * cache. Folder covers win when enabled, mirroring [ensureAlbumArtCachedFile]. The MIME type is
     * read from the image signature, or null when it isn't recognized.
     */
    fun readOriginalAlbumArt(appContext: Context, filePath: String): AudioMetadataArtwork? {
        if (filePath.isBlank() || !File(filePath).exists()) return null
        val bytes = readExternalAlbumArtBytes(filePath, isFolderAlbumArtEnabled(appContext))
            ?: extractEmbeddedAlbumArtBytesInternal(filePath)
            ?: return null
        return AudioMetadataArtwork(bytes, RemoteArtworkCache.imageMimeType(bytes))
    }

    fun openArtworkInputStream(
        appContext: Context,
        uri: Uri
    ): InputStream? {
        val uriString = uri.toString()
        return when {
            LocalArtworkUri.isLocalArtworkUri(uriString) -> {
                val songId = LocalArtworkUri.parseSongId(uriString) ?: return null
                ensureAlbumArtCachedFile(appContext, songId)?.inputStream()
            }
            uri.scheme.isNullOrBlank() && uri.toString().startsWith("/") -> File(uri.toString()).inputStream()
            else -> appContext.contentResolver.openInputStream(uri)
        }
    }

    private fun hasLocalAlbumArt(
        appContext: Context,
        filePath: String,
        songId: Long,
        deepScan: Boolean
    ): Boolean {
        val generation = artworkCacheGeneration.get()
        val audioFile = File(filePath)
        if (!audioFile.exists() || !audioFile.canRead()) {
            return false
        }

        val cachedFile = getCachedAlbumArtFile(appContext, songId)
        val noArtFile = noArtMarkerFile(appContext, songId)

        if (!deepScan) {
            if (noArtFile.exists()) {
                if (cachedFile.exists()) {
                    cachedFile.delete()
                }
                return false
            }

            if (cachedFile.exists() && cachedFile.length() > 0) {
                return true
            }
        } else {
            noArtFile.delete()
        }

        if (readExternalAlbumArtBytes(filePath, isFolderAlbumArtEnabled(appContext)) != null) {
            noArtFile.delete()
            return true
        }

        val hasEmbeddedArt = extractEmbeddedAlbumArtBytes(filePath)?.isNotEmpty() == true
        if (hasEmbeddedArt) {
            noArtFile.delete()
            return true
        }

        synchronized(artworkCacheWriteLock) {
            if (generation == artworkCacheGeneration.get()) {
                cachedFile.delete()
                noArtFile.createNewFile()
            }
        }
        return false
    }

    /**
     * Whether folder covers should be used right now: the user opted in *and* the app can
     * actually read image files.
     *
     * The permission is checked rather than assumed because it can be taken away after the user
     * opts in — revoked in system settings, or auto-reset while the app goes unused. Without the
     * check the stored preference would keep claiming the feature is on while every folder read
     * silently failed.
     */
    internal fun isFolderAlbumArtEnabled(appContext: Context): Boolean {
        val preferred = folderAlbumArtPreference
            ?: UserPreferencesRepository.readUseFolderAlbumArtBlocking(appContext)
                .also { folderAlbumArtPreference = it }
        return preferred && canReadImageFiles(appContext)
    }

    /** Both image access and legacy shared-storage access can be revoked in system settings. */
    @android.annotation.SuppressLint("InlinedApi") // Guarded by the SDK argument, injectable for tests.
    internal fun canReadImageFiles(
        appContext: Context,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        val permission = if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Artwork bytes from a cover image sitting next to the audio file, or null when folder covers
     * are not in use, no trusted cover exists, or the candidate is too large to bound safely.
     */
    internal fun readExternalAlbumArtBytes(
        filePath: String,
        enabled: Boolean,
        maxBytes: Long = MAX_EXTERNAL_ART_BYTES
    ): ByteArray? {
        if (!enabled) return null
        return externalAlbumArtCandidates(filePath).firstNotNullOfOrNull { artFile ->
            readExternalArtworkFileBytes(artFile, maxBytes)
        }
    }

    internal fun findExternalAlbumArtFile(filePath: String): File? =
        externalAlbumArtCandidates(filePath).firstOrNull()

    private fun externalAlbumArtCandidates(filePath: String): List<File> {
        val directory = File(filePath).parentFile ?: return emptyList()
        if (!directory.isDirectory || !shouldTrustDirectoryArtwork(directory.name)) return emptyList()

        // Android file systems are case-sensitive, but cover names frequently use .JPG or Cover.jpg.
        // The folder can hold thousands of songs, so only files with a matching name are looked at.
        fun rankOf(name: String) = commonArtworkFileNames.indexOfFirst { it.equals(name, ignoreCase = true) }
        return directory.list { _, name -> rankOf(name) >= 0 }.orEmpty()
            .sortedWith(compareBy<String> { rankOf(it) }.thenBy { it })
            .map { File(directory, it) }
            .filter { it.isFile && it.length() > 0 }
    }

    /** Shared validation for folder album covers and artist portraits. */
    internal fun isUsableExternalArtwork(file: File): Boolean =
        readExternalArtworkFileBytes(file) != null

    internal fun readExternalArtworkFileBytes(
        file: File,
        maxBytes: Long = MAX_EXTERNAL_ART_BYTES
    ): ByteArray? = runCatching {
        if (!file.isFile || !file.canRead() || file.length() > maxBytes) return null
        val bytes = file.inputStream().use { readArtworkBytesWithinLimit(it, maxBytes) } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        // Bounds alone also succeed for some truncated images. Check a small decoded thumbnail
        // before allowing an arbitrary sibling file to override embedded artwork.
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateArtworkInSampleSize(bounds.outWidth, bounds.outHeight, 64)
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        decoded.recycle()
        bytes
    }.getOrNull()

    internal fun readArtworkBytesWithinLimit(input: InputStream, maxBytes: Long): ByteArray? {
        if (maxBytes <= 0) return null
        return ByteArrayOutputStream().use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0L
            while (true) {
                // Read at most one byte beyond the limit, even if the file grows after stat().
                val remaining = maxBytes - total
                val readLength = if (remaining >= buffer.size) buffer.size else remaining.toInt() + 1
                val count = input.read(buffer, 0, readLength)
                if (count == -1) break
                total += count
                if (total > maxBytes) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray().takeIf { it.isNotEmpty() }
        }
    }

    internal fun shouldTrustDirectoryArtwork(directoryName: String): Boolean {
        val normalized = directoryName.trim().lowercase()
        if (normalized.isBlank()) return false
        return normalized !in genericMixedDirectoryNames
    }

    /**
     * Delete both the cached artwork and the "no art" marker for a specific song. A load of the
     * song's cover that is running right now starts over, so it can't bring the old cover back.
     */
    fun clearCacheForSong(appContext: Context, songId: Long) {
        synchronized(artworkCacheWriteLock) {
            artworkLoads[songId]?.stale = true
            getCachedAlbumArtFile(appContext, songId).delete()
            noArtMarkerFile(appContext, songId).delete()
        }
    }

    private const val ALBUM_ART_DIR_NAME = "album_art"

    fun getAlbumArtDir(appContext: Context): File {
        val dir = File(appContext.filesDir, ALBUM_ART_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun getCachedAlbumArtFile(appContext: Context, songId: Long): File {
        return File(getAlbumArtDir(appContext), "song_art_${songId}${CACHE_VERSION_SUFFIX}.jpg")
    }

    /**
     * Whether a file in the album art folder is of no use any more: written by another version of
     * the cache, or left half-written by a killed process. A write takes seconds at most.
     */
    internal fun isObsoleteCacheFile(file: File): Boolean =
        CACHE_VERSION_SUFFIX !in file.name ||
            (file.name.endsWith(TEMP_FILE_SUFFIX) &&
                System.currentTimeMillis() - file.lastModified() > ABANDONED_TEMP_FILE_AGE_MS)

    /**
     * Returns artwork bytes bounded for the display cache: longest edge at most
     * [MAX_CACHED_ART_DIMENSION_PX], re-encoded as JPEG when the source is oversized by
     * dimension or by on-disk size. Returns the original bytes unchanged when they are already
     * small enough or when decoding fails, so artwork is never dropped or needlessly re-encoded.
     */
    private fun boundArtworkForCache(bytes: ByteArray): ByteArray {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val srcWidth = bounds.outWidth
            val srcHeight = bounds.outHeight
            if (srcWidth <= 0 || srcHeight <= 0) return bytes

            val oversizedByDimension = maxOf(srcWidth, srcHeight) > MAX_CACHED_ART_DIMENSION_PX
            val oversizedBySize = bytes.size > OVERSIZED_CACHED_ART_BYTES
            if (!oversizedByDimension && !oversizedBySize) return bytes

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = calculateArtworkInSampleSize(srcWidth, srcHeight, MIN_SUBSAMPLED_ART_DIMENSION_PX)
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions) ?: return bytes
            val scaled = scaleArtworkDownTo(decoded, MAX_CACHED_ART_DIMENSION_PX)
            val encoded = ByteArrayOutputStream().use { stream ->
                scaled.compress(Bitmap.CompressFormat.JPEG, CACHED_ART_JPEG_QUALITY, stream)
                stream.toByteArray()
            }
            if (scaled !== decoded) decoded.recycle()
            scaled.recycle()
            if (encoded.isNotEmpty() && encoded.size < bytes.size) encoded else bytes
        } catch (e: Throwable) {
            Timber.tag("AlbumArtUtils").w(e, "Failed to bound artwork for cache; keeping original bytes")
            bytes
        }
    }

    /** Largest power-of-two subsample that keeps the decoded longest edge >= [minDimensionPx]. */
    private fun calculateArtworkInSampleSize(srcWidth: Int, srcHeight: Int, minDimensionPx: Int): Int {
        var inSampleSize = 1
        val longestEdge = maxOf(srcWidth, srcHeight)
        while (longestEdge / (inSampleSize * 2) >= minDimensionPx) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    /** Scales [src] so its longest edge is [maxDimensionPx]; returns [src] unchanged if already smaller. */
    private fun scaleArtworkDownTo(src: Bitmap, maxDimensionPx: Int): Bitmap {
        val longestEdge = maxOf(src.width, src.height)
        if (longestEdge <= maxDimensionPx) return src
        val scale = maxDimensionPx.toFloat() / longestEdge
        val targetWidth = (src.width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (src.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, targetWidth, targetHeight, true)
    }

    private fun noArtMarkerFile(appContext: Context, songId: Long): File {
        return File(getAlbumArtDir(appContext), "song_art_${songId}${CACHE_VERSION_SUFFIX}_no.jpg")
    }

    private fun resolveSongPath(appContext: Context, songId: Long): String? = runCatching {
        val mediaStorePath = appContext.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media.DATA),
            "${MediaStore.Audio.Media._ID} = ?",
            arrayOf(songId.toString()),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        if (!mediaStorePath.isNullOrBlank()) return@runCatching mediaStorePath

        // CUE tracks have synthetic ids and play from their album image, which MediaStore does
        // not know by that id. Their row in the library still points at the image path.
        val musicDao = EntryPointAccessors
            .fromApplication(appContext, AlbumArtLibraryEntryPoint::class.java)
            .musicDao()
        runBlocking { musicDao.getSongFilePathOnce(songId) }
    }.getOrNull()

    private fun extractEmbeddedAlbumArtBytes(filePath: String): ByteArray? {
        val startNanos = System.nanoTime()
        val bytes = extractEmbeddedAlbumArtBytesInternal(filePath)
        PerformanceMetrics.recordTiming(
            PerformanceMetrics.Timings.ARTWORK_EXTRACT,
            (System.nanoTime() - startNanos) / 1_000_000
        )
        if (bytes != null) {
            PerformanceMetrics.increment(PerformanceMetrics.Counters.ARTWORK_EXTRACTED_FRESH)
            // Only the byte size is recorded — a free field read. Embedded artwork
            // *dimensions* are intentionally NOT decoded here: a per-file bitmap decode
            // during scan is exactly the kind of overhead this diagnostic must avoid.
            // Decoded dimensions belong to the real decode path (CoilBitmapLoader) instead.
            PerformanceMetrics.recordEmbeddedArtwork(bytes.size.toLong())
        }
        return bytes
    }

    private fun extractEmbeddedAlbumArtBytesInternal(filePath: String): ByteArray? {
        // The platform retriever ignores picture types: of several pictures in a file it can
        // return a booklet page.
        AudioMetadataReader.readFrontCover(File(filePath))?.let { return it.bytes }

        val retrieverArtwork = MediaMetadataRetrieverPool.withRetriever { retriever ->
            try {
                retriever.setDataSource(filePath)
            } catch (e: IllegalArgumentException) {
                try {
                    FileInputStream(filePath).use { fis ->
                        retriever.setDataSource(fis.fd)
                    }
                } catch (e2: Exception) {
                    return@withRetriever null
                }
            }

            retriever.embeddedPicture?.takeIf { it.isNotEmpty() }
        }

        if (retrieverArtwork != null) {
            return retrieverArtwork
        }

        return runCatching {
            AudioMetadataReader.read(File(filePath))?.artwork?.bytes?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }
}
