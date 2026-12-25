package com.pixel.player.data.image

import android.net.Uri
import coil.ImageLoader
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import coil.size.Size
import com.pixel.player.data.jellyfin.JellyfinRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Coil fetcher for `jellyfin_cover://<item id>`, the cover of a song. A song without an image of its
 * own shows the one of its album, which is where Jellyfin puts a `cover.jpg` next to the files.
 */
class JellyfinCoilFetcher(
    private val uri: Uri,
    private val repository: JellyfinRepository,
    private val okHttpClient: OkHttpClient,
    private val cacheDir: File,
    private val requestedSize: Size? = null,
    private val exactSize: Boolean = false
) : Fetcher {

    companion object {
        private const val TAG = "JellyfinCoilFetcher"
        private val recentlyLoggedFailures = ConcurrentHashMap<String, Long>()
        private const val LOG_FAILURE_COOLDOWN_MS = 60_000L
        private const val HTTP_NOT_FOUND = 404

        private fun shouldLogFailure(key: String): Boolean {
            val now = System.currentTimeMillis()
            val lastLogged = recentlyLoggedFailures[key]
            return if (lastLogged == null || now - lastLogged > LOG_FAILURE_COOLDOWN_MS) {
                recentlyLoggedFailures[key] = now
                if (recentlyLoggedFailures.size > 100) {
                    recentlyLoggedFailures.entries.removeIf { now - it.value > LOG_FAILURE_COOLDOWN_MS }
                }
                true
            } else {
                false
            }
        }
    }

    override suspend fun fetch(): FetchResult? {
        Timber.v("$TAG: Fetching $uri")

        val itemId = uri.host ?: uri.path?.removePrefix("/")
        if (itemId.isNullOrBlank()) {
            Timber.w("$TAG: Invalid URI format: $uri")
            return null
        }

        if (!repository.isLoggedIn) {
            Timber.v("$TAG: Not logged in, skipping fetch")
            return null
        }

        val sizeParam = resolveCloudCoverSize(
            explicitSizeParam = uri.getQueryParameter("size")?.toIntOrNull(),
            requestedSize = requestedSize
        )

        // A larger cached copy serves a smaller request; Coil scales it down.
        val usableSizes = if (exactSize) listOf(sizeParam) else coverSizesServing(sizeParam)
        cachedCover(itemId, usableSizes)?.let { return it }

        val downloaded = try {
            downloadCover(itemId, sizeParam)
        } catch (e: Exception) {
            // A cancelled fetch (its list item scrolled away) is not a failed download.
            if (e is CancellationException) throw e
            if (e !is RemoteArtworkCache.ServerUnreachableException && shouldLogFailure("download_$itemId")) {
                Timber.w(e, "$TAG: Failed to download cover art for $itemId")
            }
            null
        }
        if (downloaded != null || exactSize) return downloaded
        // Offline, a list may have cached a smaller copy than the player asks for.
        return cachedCover(itemId, coverSizesLargestFirst) ?: cachedAlbumCover(itemId)
    }

    private fun coverFile(itemId: String, sizePx: Int) =
        File(cacheDir, RemoteArtworkCache.cacheFileName("jellyfin_cover", itemId, sizePx))

    private suspend fun cachedCover(itemId: String, sizes: List<Int>): FetchResult? =
        RemoteArtworkCache.firstCachedResult(sizes.map { coverFile(itemId, it) })

    /**
     * The image of [itemId], else the one of its album, cached as the song's cover: the
     * notification, widgets and Android Auto look for that file. Null when the server has neither.
     */
    private suspend fun downloadCover(itemId: String, sizePx: Int): FetchResult? {
        downloadImage(itemId, sizePx)?.let { return it }
        val albumId = repository.getAlbumItemId(itemId)?.takeIf { it != itemId } ?: return null
        // Kept under the album's id as well, so that its other songs don't download it again.
        val albumCover = coverFile(albumId, sizePx)
        if (RemoteArtworkCache.cachedResult(albumCover) == null) downloadImage(albumId, sizePx) ?: return null
        val songCover = coverFile(itemId, sizePx)
        withContext(Dispatchers.IO) {
            RemoteArtworkCache.store(songCover) { output -> albumCover.inputStream().use { it.copyTo(output) } }
        }
        return RemoteArtworkCache.cachedResult(songCover)
    }

    /** Downloads the image of [itemId] into its cache file; null when the server says it has none. */
    private suspend fun downloadImage(itemId: String, sizePx: Int): FetchResult? {
        if (RemoteArtworkCache.isKnownMissing(itemId)) return null
        val imageUrl = repository.getImageUrl(itemId, sizePx)
        if (imageUrl.isNullOrBlank()) {
            if (shouldLogFailure("no_url_$itemId")) {
                Timber.w("$TAG: No image URL for $itemId")
            }
            return null
        }
        val authHeader = repository.getAuthorizationHeader()
        val request = Request.Builder()
            .url(imageUrl)
            .apply { if (authHeader != null) header("Authorization", authHeader) }
            .get()
            .build()
        return try {
            RemoteArtworkCache.download(okHttpClient, request, coverFile(itemId, sizePx))
        } catch (e: RemoteArtworkCache.HttpStatusException) {
            if (e.code != HTTP_NOT_FOUND) throw e
            RemoteArtworkCache.rememberMissing(itemId)
            null
        }
    }

    /**
     * Cached cover of [itemId]'s album, for when the song's own cover can't be fetched (e.g.
     * offline). Never cached as the song's cover.
     */
    private suspend fun cachedAlbumCover(itemId: String): FetchResult? {
        val albumCoverId = repository.getAlbumCoverItemId(itemId) ?: return null
        return cachedCover(albumCoverId, coverSizesLargestFirst)
    }

    class Factory @Inject constructor(
        private val repository: dagger.Lazy<JellyfinRepository>,
        private val okHttpClient: dagger.Lazy<OkHttpClient>
    ) : Fetcher.Factory<Uri> {

        private var cacheDir: File? = null

        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            return if (data.scheme == "jellyfin_cover") {
                val cache = cacheDir ?: options.context.cacheDir.also { cacheDir = it }
                JellyfinCoilFetcher(
                    data, repository.get(), okHttpClient.get(), cache, options.size,
                    exactSize = options.parameters.value<Boolean>(EXACT_COVER_SIZE_PARAMETER) == true
                )
            } else {
                null
            }
        }
    }
}
