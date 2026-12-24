package com.pixel.player.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.model.Artist
import com.pixel.player.data.network.deezer.DeezerApiService
import com.pixel.player.data.network.deezer.DeezerArtist
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.FolderArtistArtUtils
import com.pixel.player.utils.NetworkRetryUtils
import com.pixel.player.utils.SharedWork
import com.pixel.player.utils.foldText
import com.pixel.player.utils.isMissingName
import com.pixel.player.utils.isRetryableNetworkError
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber
import androidx.core.graphics.scale

/** What became of a picture the user chose for an artist. */
enum class CustomArtistImageResult { SAVED, TOO_LARGE, UNREADABLE }

/**
 * Resolves local artist portraits before fetching and caching Deezer images.
 * Uses both in-memory LRU cache and Room database for persistent storage.
 */
@Singleton
class ArtistImageRepository @Inject constructor(
    private val deezerApiServiceProvider: dagger.Lazy<DeezerApiService>,
    private val musicDao: MusicDao,
    private val userPreferencesRepository: UserPreferencesRepository,
    @ApplicationContext private val context: Context
) {
    constructor(
        deezerApiService: DeezerApiService,
        musicDao: MusicDao,
        userPreferencesRepository: UserPreferencesRepository,
        context: Context
    ) : this(
        deezerApiServiceProvider = dagger.Lazy { deezerApiService },
        musicDao = musicDao,
        userPreferencesRepository = userPreferencesRepository,
        context = context
    )

    private val deezerApiService: DeezerApiService
        get() = deezerApiServiceProvider.get()
    companion object {
        private const val TAG = "ArtistImageRepository"
        private const val CACHE_SIZE = 100
        // Path/miss records are tiny; keep large artist lists from repeating disk discovery
        // whenever a single Deezer URL update causes the library to emit again.
        private const val FOLDER_IMAGE_CACHE_SIZE = 4_096
        private const val MAX_ARTIST_DIRECTORIES = 64
        private const val PREFETCH_CONCURRENCY = 3
        /** Artists whose images are stored together, because every write reloads the artist lists. */
        private const val PREFETCH_BATCH_SIZE = 12
        private const val CUSTOM_IMAGE_PREFIX = "artist_art_"
        /** Results to look through, as Deezer doesn't always list the exact name first. */
        private const val SEARCH_RESULTS = 5
        /** Deezer allows 50 requests in 5 seconds. */
        private const val REQUEST_INTERVAL_MS = 125L
        /** How long no image is looked up after Deezer could not be reached or refused to answer. */
        private const val FAILURE_PAUSE_MS = 30_000L
        /** The path Deezer gives an artist without a picture; it leads to a gray silhouette. */
        private const val DEEZER_PLACEHOLDER_PATH = "/images/artist//"
        /** [comparableName] of the credits that stand for many artists. */
        private val COMPILATION_CREDITS = setOf("various", "variousartists")
        private val deezerSizeRegex = Regex("/\\d{2,4}x\\d{2,4}([\\-.])")
        private const val NETWORK_RETRY_ATTEMPTS = 3
        private const val NETWORK_RETRY_INITIAL_DELAY_MS = 500L
        private const val UNUSED_IMAGE_MIN_AGE_MS = 24 * 60 * 60 * 1_000L
        private const val MAX_CUSTOM_IMAGE_SOURCE_BYTES = 24L * 1024L * 1024L
        private const val MAX_CUSTOM_IMAGE_DIMENSION_PX = 16_384
        private const val MAX_CUSTOM_IMAGE_TOTAL_PIXELS = 80_000_000L
        private const val TARGET_CUSTOM_IMAGE_MAX_DIMENSION_PX = 2_048
        private const val TARGET_CUSTOM_IMAGE_MAX_PIXELS = 4_194_304L

        internal fun calculateCustomImageSampleSize(width: Int, height: Int): Int {
            var sampleSize = 1
            while (
                width / sampleSize > TARGET_CUSTOM_IMAGE_MAX_DIMENSION_PX ||
                height / sampleSize > TARGET_CUSTOM_IMAGE_MAX_DIMENSION_PX ||
                (width.toLong() / sampleSize) * (height.toLong() / sampleSize) > TARGET_CUSTOM_IMAGE_MAX_PIXELS
            ) {
                sampleSize = sampleSize shl 1
            }
            return sampleSize.coerceAtLeast(1)
        }

        /**
         * The file for a new custom image of an artist. Every image gets a path of its own, so
         * nothing that is cached by path can show the previous one.
         */
        fun newCustomImageFile(context: Context, artistId: Long): File =
            File(context.filesDir, "$CUSTOM_IMAGE_PREFIX${artistId}_${System.currentTimeMillis()}.jpg")

        /** The name without case, accents, punctuation and a leading "The". */
        private fun comparableName(name: String): String {
            val folded = foldText(name).trim()
            return folded.removePrefix("the ")
                .replace("&", " and ")
                .filter(Char::isLetterOrDigit)
                .ifEmpty { folded }
        }

        /** Whether [name] is written in a script other than Latin, such as Cyrillic or Japanese. */
        private fun isNonLatin(name: String): Boolean =
            name.any(Char::isLetter) && foldText(name).none { it in 'a'..'z' }

        /** Whether [name] stands for no artist or for many. A search would find a stranger's picture. */
        private fun hasNoImage(name: String): Boolean =
            isMissingName(name) || comparableName(name) in COMPILATION_CREDITS
    }

    /** Images found on Deezer by lowercase name, also those of names that are not in the library. */
    private val memoryCache = LruCache<String, String>(CACHE_SIZE)
    private data class FolderImageResult(val path: String?, val revision: Long)
    private val folderImageCache = LruCache<Long, FolderImageResult>(FOLDER_IMAGE_CACHE_SIZE)
    private val folderLookupMutex = Mutex()
    private val _folderArtworkRevision = MutableStateFlow(0L)
    val folderArtworkRevision: StateFlow<Long> = _folderArtworkRevision.asStateFlow()
    
    private val _foundFolderImages = MutableStateFlow(0)
    /** Changes when [findImagesOf] found images that [knownFolderImage] returns from now on. */
    val foundFolderImages: StateFlow<Int> = _foundFolderImages.asStateFlow()

    private val prefetchSemaphore = Semaphore(PREFETCH_CONCURRENCY)

    private val searches = SharedWork<String, String?>(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    /** Lowercase names of artists Deezer has no image for. */
    private val namesWithoutImage: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val requestSlotMutex = Mutex()
    private var nextRequestAt = 0L
    @Volatile
    private var searchesPausedUntil = 0L

    /**
     * Get artist image URL, fetching from Deezer if not cached.
     * @param artistName Name of the artist
     * @param artistId Room database ID of the artist (for caching)
     * @return Image URL or null if not found
     */
    suspend fun getArtistImageUrl(artistName: String, artistId: Long): String? {
        if (artistName.isBlank()) return null
        getFolderArtistImageUrl(artistId, artistName)?.let { return it }
        if (!userPreferencesRepository.externalArtistImagesEnabledFlow.first()) return null
        return getOnlineImageUrl(artistName, artistId, musicDao::updateArtistImageUrl)
    }

    /**
     * Prefetch artist images for a list of artists in background.
     * Useful for batch loading when displaying artist lists. Artists that Deezer could not be
     * asked about get a second try after the pause.
     */
    suspend fun prefetchArtistImages(artists: List<Pair<Long, String>>) {
        retryAfterPause(searchImages(artists))
    }

    private suspend fun retryAfterPause(artists: List<Pair<Long, String>>) {
        if (artists.isEmpty()) return
        while (true) {
            val pauseMs = searchesPausedUntil - SystemClock.elapsedRealtime()
            if (pauseMs <= 0) break
            delay(pauseMs)
        }
        searchImages(artists)
    }

    /** Stores the images it finds and returns the artists that Deezer could not be asked about. */
    private suspend fun searchImages(
        artists: List<Pair<Long, String>>
    ): List<Pair<Long, String>> = withContext(Dispatchers.IO) {
        if (artists.isEmpty() || !userPreferencesRepository.externalArtistImagesEnabledFlow.first()) {
            return@withContext emptyList()
        }

        artists.chunked(PREFETCH_BATCH_SIZE).flatMap { batch ->
            val pendingDbUpdates = ConcurrentHashMap<Long, String>()
            val unanswered = batch.map { artist ->
                val (artistId, artistName) = artist
                async {
                    try {
                        val imageUrl = prefetchSemaphore.withPermit {
                            getFolderArtistImageUrl(artistId, artistName)
                                ?: getOnlineImageUrl(artistName, artistId) { id, url -> pendingDbUpdates[id] = url }
                        }
                        artist.takeIf { imageUrl == null && !hasNoImage(artistName) && !isKnownWithoutImage(artistName) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.tag(TAG).w("Failed to prefetch image for $artistName: ${e.message}")
                        null
                    }
                }
            }.awaitAll().filterNotNull()
            if (pendingDbUpdates.isNotEmpty()) {
                musicDao.updateArtistImageUrls(pendingDbUpdates)
            }
            unanswered
        }
    }

    private fun isKnownWithoutImage(artistName: String): Boolean =
        artistName.trim().lowercase() in namesWithoutImage

    /**
     * Finds the images that the artists on screen don't have yet, first in the music folders, then
     * on Deezer. Runs until it is cancelled. The artist list picks both up by itself: images from
     * Deezer are stored with the artist, those from folders are announced by [foundFolderImages].
     */
    suspend fun findImagesOf(visibleArtists: Flow<List<Artist>>) = coroutineScope {
        var retry: Job? = null
        combine(visibleArtists, folderArtworkRevision) { artists, _ -> artists }
            .conflate()
            .collect { artists ->
                retry?.cancel()
                findFolderImages(artists)
                val unanswered = searchImages(
                    artists.filter { it.effectiveImageUrl == null }.map { it.id to it.name }
                )
                // Apart from this collector, so that the next artists don't wait for the pause.
                retry = launch { retryAfterPause(unanswered) }
            }
    }

    private suspend fun findFolderImages(artists: List<Artist>) {
        if (!isFolderArtworkEnabled()) return
        var hasNews = false
        artists.forEach { artist ->
            if (!artist.customImageUri.isNullOrBlank()) return@forEach
            val knownImage = knownFolderImage(artist.id)
            val image = getFolderArtistImageUrlAssumeEnabled(artist.id, artist.name)
            val isShown = if (image != null) image == artist.imageUrl else knownImage == null
            if (!isShown) hasNews = true
        }
        if (hasNews) _foundFolderImages.update { it + 1 }
    }

    /** Reads the stored image, or searches Deezer and hands what it finds to [store]. */
    private suspend fun getOnlineImageUrl(
        artistName: String,
        artistId: Long,
        store: suspend (artistId: Long, imageUrl: String) -> Unit
    ): String? = withContext(Dispatchers.IO) {
        if (hasNoImage(artistName)) return@withContext null
        val libraryArtistId = musicDao.getArtistIdByName(artistName) ?: artistId
        val storedUrl = musicDao.getArtistImageUrl(libraryArtistId)?.takeIf { it.isNotEmpty() }
        val imageUrl = storedUrl?.let(::upgradeToHighResDeezerUrl) ?: searchImageUrl(artistName.trim())
        if (imageUrl != null && imageUrl != storedUrl) store(libraryArtistId, imageUrl)
        imageUrl
    }

    private suspend fun searchImageUrl(artistName: String): String? {
        val key = artistName.lowercase()
        memoryCache.get(key)?.let { return it }
        if (isKnownWithoutImage(artistName) || SystemClock.elapsedRealtime() < searchesPausedUntil) return null

        return searches.await(key) {
            try {
                val artists = withNetworkRetry("deezer_search:$artistName") {
                    awaitRequestSlot()
                    val response = deezerApiService.searchArtist(artistName, SEARCH_RESULTS)
                    if (response.error?.isTemporary == true) {
                        throw IOException("Deezer error ${response.error.code}")
                    }
                    response.data
                }
                val imageUrl = findImageUrl(artists, artistName)
                if (imageUrl != null) memoryCache.put(key, imageUrl) else namesWithoutImage += key
                imageUrl
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w("Error fetching artist image for $artistName: ${e.message}")
                searchesPausedUntil = SystemClock.elapsedRealtime() + FAILURE_PAUSE_MS
                null
            }
        }
    }

    /** Spreads the requests out, so that a long list of artists stays below Deezer's limit. */
    private suspend fun awaitRequestSlot() {
        val waitMs = requestSlotMutex.withLock {
            val now = SystemClock.elapsedRealtime()
            val slot = max(now, nextRequestAt)
            nextRequestAt = slot + REQUEST_INTERVAL_MS
            slot - now
        }
        delay(waitMs)
    }

    /**
     * Deezer answers with similar names when it doesn't know an artist, so the name has to be the
     * same. A name in another script can't be compared; there a result has to be the only one.
     */
    private fun findImageUrl(results: List<DeezerArtist>, artistName: String): String? {
        val name = comparableName(artistName)
        return results.filter { comparableName(it.name) == name }.firstNotNullOfOrNull(::imageUrlOf)
            ?: results.singleOrNull()
                ?.takeIf { isNonLatin(it.name) != isNonLatin(artistName) }
                ?.let(::imageUrlOf)
    }

    private fun imageUrlOf(artist: DeezerArtist): String? =
        (artist.pictureXl ?: artist.pictureBig ?: artist.pictureMedium ?: artist.picture)
            ?.takeIf { it.isNotEmpty() && DEEZER_PLACEHOLDER_PATH !in it }
            ?.let(::upgradeToHighResDeezerUrl)

    private suspend fun <T> withNetworkRetry(
        operationName: String,
        maxAttempts: Int = NETWORK_RETRY_ATTEMPTS,
        initialDelayMs: Long = NETWORK_RETRY_INITIAL_DELAY_MS,
        block: suspend () -> T
    ): T {
        return NetworkRetryUtils.withNetworkRetry(
            operationName = operationName,
            maxAttempts = maxAttempts,
            initialDelayMs = initialDelayMs,
            shouldRetry = { throwable -> throwable.isRetryableNetworkError() },
            onRetry = { attempt, attempts, throwable ->
                Timber.tag(TAG)
                    .d("Retrying $operationName after failure ($attempt/$attempts): ${throwable.message}")
            },
            block = block
        )
    }
    
    /**
     * Clear all cached images. Useful for debugging or forced refresh.
     */
    fun clearCache() {
        memoryCache.evictAll()
        namesWithoutImage.clear()
        // Outdates the folder images, which stay in use until they are looked up again.
        _folderArtworkRevision.update { it + 1 }
    }

    /**
     * Evict in-memory caches under OS memory pressure without bumping [_folderArtworkRevision],
     * so backgrounding or memory trimming does not trigger Room re-queries and folder rescans.
     */
    fun trimMemory() {
        memoryCache.evictAll()
        folderImageCache.evictAll()
    }

    /**
     * Folder images are kept separate from persisted third-party URLs and user overrides so
     * disabling the option (or losing image access) immediately restores the existing image.
     */
    suspend fun getFolderArtistImageUrl(artistId: Long, artistName: String): String? {
        if (artistName.isBlank() || !isFolderArtworkEnabled()) return null
        return getFolderArtistImageUrlAssumeEnabled(artistId, artistName)
    }

    /** The folder image found for an artist before, without looking for one. */
    internal fun knownFolderImage(artistId: Long): String? = folderImageCache.get(artistId)?.path

    internal suspend fun getFolderArtistImageUrlAssumeEnabled(artistId: Long, artistName: String): String? {
        if (artistName.isBlank()) return null
        return withContext(Dispatchers.IO) {
            folderLookupMutex.withLock {
                val revision = _folderArtworkRevision.value
                folderImageCache.get(artistId)?.takeIf { it.revision == revision }?.let { cached ->
                    if (cached.path == null || File(cached.path).let { it.isFile && it.canRead() }) {
                        return@withLock cached.path
                    }
                }
                val directories = musicDao.getLocalArtistDirectories(
                    artistId,
                    MAX_ARTIST_DIRECTORIES
                )
                val imagePath = FolderArtistArtUtils.findArtistImage(directories, artistName)?.absolutePath
                if (revision != _folderArtworkRevision.value) {
                    return@withLock null
                }
                folderImageCache.put(artistId, FolderImageResult(imagePath, revision))
                imagePath
            }
        }
    }

    internal suspend fun isFolderArtworkEnabled(): Boolean {
        return userPreferencesRepository.useFolderAlbumArtFlow.first() &&
            AlbumArtUtils.canReadImageFiles(context)
    }

    /**
     * Returns the effective image URL for an artist:
     * - If a custom (user-set) image exists in DB → returns that path
     * - Otherwise prefers an opted-in folder portrait when available
     * - Otherwise falls back to the Deezer URL (fetching from API if needed)
     */
    suspend fun getEffectiveArtistImageUrl(artistId: Long, artistName: String): String? {
        val customUri = withContext(Dispatchers.IO) { musicDao.getArtistCustomImage(artistId) }
        if (!customUri.isNullOrBlank()) return customUri
        return getArtistImageUrl(artistName, artistId)
    }

    /**
     * Saves a user-selected image as the artist's custom image.
     *
     * The content URI is resolved immediately and the bitmap is written to
     * internal storage. This avoids depending on a content URI that may expire
     * once the photo-picker dismisses.
     *
     * @param artistId The artist's database row ID
     * @param sourceUri URI returned by the system photo-picker
     */
    suspend fun setCustomArtistImage(artistId: Long, sourceUri: Uri): CustomArtistImageResult =
        withContext(Dispatchers.IO) {
            try {
                val bounds = readCustomImageBounds(sourceUri)
                    ?: return@withContext CustomArtistImageResult.UNREADABLE
                if (isTooLarge(sourceUri, bounds)) return@withContext CustomArtistImageResult.TOO_LARGE
                val bitmap = decodeCustomArtistBitmap(sourceUri, bounds)
                val scaledBitmap = scaleBitmapIfNeeded(bitmap)
                try {
                    val file = newCustomImageFile(context, artistId)
                    // Reports a failed write, as with full storage, only in its result.
                    val isWritten = FileOutputStream(file).use { out ->
                        scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    }
                    if (!isWritten) {
                        file.delete()
                        return@withContext CustomArtistImageResult.UNREADABLE
                    }
                    replaceCustomImage(artistId, file.absolutePath)
                    Timber.tag(TAG).d("Custom artist image saved: $file")
                    CustomArtistImageResult.SAVED
                } finally {
                    if (scaledBitmap !== bitmap) {
                        bitmap.recycle()
                    }
                    scaledBitmap.recycle()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                Timber.tag(TAG).e(e, "Failed to decode custom artist image due to OOM")
                CustomArtistImageResult.TOO_LARGE
            } catch (e: Exception) {
                Timber.tag(TAG)
                    .e("Failed to save custom artist image for id=$artistId: ${e.message}")
                CustomArtistImageResult.UNREADABLE
            }
        }

    /** Stores the new path before the old file goes, so the stored path always leads to a file. */
    private suspend fun replaceCustomImage(artistId: Long, path: String?) {
        val oldPath = musicDao.getArtistCustomImage(artistId)
        musicDao.updateArtistCustomImage(artistId, path)
        if (!oldPath.isNullOrBlank()) File(oldPath).delete()
    }

    /** The image's size without decoding it, or null when it is not a readable image. */
    private fun readCustomImageBounds(sourceUri: Uri): BitmapFactory.Options? {
        val mimeType = context.contentResolver.getType(sourceUri)?.lowercase()
        if (mimeType != null && !mimeType.startsWith("image/")) {
            Timber.tag(TAG).w("Rejected custom artist image with unsupported MIME type: $mimeType")
            return null
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(sourceUri)?.use { inputStream ->
            BitmapFactory.decodeStream(inputStream, null, bounds)
        }
        return bounds.takeIf { it.outWidth > 0 && it.outHeight > 0 }
    }

    private fun isTooLarge(sourceUri: Uri, bounds: BitmapFactory.Options): Boolean {
        val declaredLength = runCatching { context.contentResolver.openAssetFileDescriptor(sourceUri, "r") }
            .getOrNull()
            ?.use { it.length }
            ?: 0L
        val width = bounds.outWidth
        val height = bounds.outHeight
        val tooLarge = declaredLength > MAX_CUSTOM_IMAGE_SOURCE_BYTES ||
            width > MAX_CUSTOM_IMAGE_DIMENSION_PX || height > MAX_CUSTOM_IMAGE_DIMENSION_PX ||
            width.toLong() * height.toLong() > MAX_CUSTOM_IMAGE_TOTAL_PIXELS
        if (tooLarge) {
            Timber.tag(TAG).w("Rejected custom artist image: ${width}x$height, $declaredLength bytes")
        }
        return tooLarge
    }

    /** Unlike `BitmapFactory`, `ImageDecoder` turns a photo upright whose EXIF data says it lies on its side. */
    private fun decodeCustomArtistBitmap(sourceUri: Uri, bounds: BitmapFactory.Options): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, sourceUri)) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
            decoder.setTargetSampleSize(calculateCustomImageSampleSize(bounds.outWidth, bounds.outHeight))
        }

    private fun scaleBitmapIfNeeded(bitmap: Bitmap): Bitmap {
        val longestEdge = max(bitmap.width, bitmap.height)
        if (longestEdge <= TARGET_CUSTOM_IMAGE_MAX_DIMENSION_PX) {
            return bitmap
        }

        val scale = TARGET_CUSTOM_IMAGE_MAX_DIMENSION_PX.toFloat() / longestEdge.toFloat()
        val scaledWidth = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val scaledHeight = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return bitmap.scale(scaledWidth, scaledHeight)
    }

    /**
     * Removes the user's custom artist image, reverting to the image from the folder or Deezer.
     *
     * @param artistId The artist's database row ID
     */
    suspend fun clearCustomArtistImage(artistId: Long) = withContext(Dispatchers.IO) {
        replaceCustomImage(artistId, path = null)
    }

    /**
     * Deletes custom image files that no artist uses any more, such as those of a removed account.
     * Leaves recent files alone: one may have been written just now and not be stored yet.
     */
    suspend fun deleteUnusedCustomImages() = withContext(Dispatchers.IO) {
        val newestDeletable = System.currentTimeMillis() - UNUSED_IMAGE_MIN_AGE_MS
        val candidates = context.filesDir.listFiles { file ->
            file.name.startsWith(CUSTOM_IMAGE_PREFIX) && file.lastModified() < newestDeletable
        }
        if (candidates.isNullOrEmpty()) return@withContext
        val usedPaths = musicDao.getCustomArtistImageUris().toHashSet()
        candidates.forEach { file ->
            if (file.absolutePath !in usedPaths) file.delete()
        }
    }

    private fun upgradeToHighResDeezerUrl(url: String): String {
        if (!url.contains("dzcdn.net/images/artist")) return url
        return deezerSizeRegex.replace(url, "/1000x1000$1")
    }
}
