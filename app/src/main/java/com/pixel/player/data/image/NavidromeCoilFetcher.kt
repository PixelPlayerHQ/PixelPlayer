package com.pixel.player.data.image

import android.net.Uri
import coil.ImageLoader
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import coil.size.Dimension
import coil.size.Size
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeCoverUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

internal fun String.withNavidromeCoverSize(sizePx: Int): String {
    if (!startsWith("navidrome_cover://") && !startsWith("jellyfin_cover://")) return this
    val uri = substringBefore('#')
    val query = uri.substringAfter('?', "").split('&')
        .filter { it.isNotEmpty() && it.substringBefore('=') != "size" } + "size=$sizePx"
    return uri.substringBefore('?') + "?" + query.joinToString("&") + substring(uri.length)
}

private const val THUMBNAIL_COVER_SIZE_PX = 300

/** Requested size buckets, smallest first; `0` (original) is larger than any of them. */
private val COVER_SIZE_BUCKETS = listOf(THUMBNAIL_COVER_SIZE_PX, RemoteArtworkCache.DEFAULT_COVER_SIZE_PX, 800, 0)

/** Buckets whose cached file can serve a request for [sizePx]: itself, then the larger ones. */
internal fun coverSizesServing(sizePx: Int): List<Int> {
    val index = COVER_SIZE_BUCKETS.indexOf(sizePx)
    return if (index < 0) listOf(sizePx) else COVER_SIZE_BUCKETS.subList(index, COVER_SIZE_BUCKETS.size)
}

/**
 * Resolves the server cover size to request for cloud artwork.
 *
 * Explicit `?size=` parameters win (`0` requests the server's original image). Otherwise, Coil's
 * requested [Size] is mapped into stable cache buckets (`300` for list thumbnails, `500`, `800`,
 * or `0` for original quality) so small rows don't download grid-sized covers and hero headers
 * and high-DPI views do not upscale 500px server-recompressed thumbnails.
 */
internal fun resolveCloudCoverSize(explicitSizeParam: Int?, requestedSize: Size?): Int {
    if (explicitSizeParam != null) return explicitSizeParam.coerceAtLeast(0)
    if (requestedSize == null) return RemoteArtworkCache.DEFAULT_COVER_SIZE_PX
    if (requestedSize == Size.ORIGINAL) return 0

    val widthPx = (requestedSize.width as? Dimension.Pixels)?.px ?: 0
    val heightPx = (requestedSize.height as? Dimension.Pixels)?.px ?: 0
    val maxPx = maxOf(widthPx, heightPx)
    if (maxPx <= 0) return 0
    return when {
        maxPx <= THUMBNAIL_COVER_SIZE_PX -> THUMBNAIL_COVER_SIZE_PX
        maxPx <= RemoteArtworkCache.DEFAULT_COVER_SIZE_PX -> RemoteArtworkCache.DEFAULT_COVER_SIZE_PX
        maxPx <= 800 -> 800
        else -> 0
    }
}

/**
 * Custom Coil Fetcher for Navidrome album art.
 * Handles URIs in format `navidrome_cover://<accountId>/<coverArtId>` (legacy:
 * `navidrome_cover://<coverArtId>`, of the migrated account).
 *
 * Converts the cover art ID to a full HTTP URL with the API client of the cover's account
 * and downloads the image to that account's part of the local cache.
 */
class NavidromeCoilFetcher(
    private val uri: Uri,
    private val accounts: NavidromeAccounts,
    private val okHttpClient: OkHttpClient,
    private val cacheDir: File,
    private val requestedSize: Size? = null
) : Fetcher {

    companion object {
        private const val TAG = "NavidromeCoilFetcher"
        private val recentlyLoggedFailures = ConcurrentHashMap<String, Long>()
        private const val LOG_FAILURE_COOLDOWN_MS = 60_000L

        /** Navidrome answers more than about 4 parallel `getCoverArt` calls with 429 and no `Retry-After`. */
        private const val MAX_CONCURRENT_COVER_DOWNLOADS = 4
        private val downloadLimiters = ConcurrentHashMap<String, Semaphore>()

        private fun downloadLimiterFor(serverUrl: String?): Semaphore =
            downloadLimiters.getOrPut(serverUrl.orEmpty()) { Semaphore(MAX_CONCURRENT_COVER_DOWNLOADS) }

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

        val ref = NavidromeCoverUri.parse(uri.toString())
        if (ref == null) {
            Timber.w("$TAG: Invalid URI format: $uri")
            return null
        }
        val coverArtId = ref.coverArtId

        val repository = accounts.forCover(ref)
        if (repository == null) {
            Timber.v("$TAG: Account unknown or switched off, skipping fetch")
            return null
        }
        val partition = repository.accountId

        val sizeParam = resolveCloudCoverSize(
            explicitSizeParam = uri.getQueryParameter("size")?.toIntOrNull(),
            requestedSize = requestedSize
        )

        // A larger cached copy serves a smaller request; Coil scales it down.
        for (size in coverSizesServing(sizeParam)) {
            val candidate = File(cacheDir, RemoteArtworkCache.cacheFileName(NavidromeCoverUri.SCHEME, coverArtId, size, partition))
            RemoteArtworkCache.cachedResult(candidate)?.let { return it }
        }
        val cachedFile = File(
            cacheDir,
            RemoteArtworkCache.cacheFileName(NavidromeCoverUri.SCHEME, coverArtId, sizeParam, partition)
        )

        val coverArtUrl = repository.getCoverArtUrl(coverArtId, sizeParam)
        if (coverArtUrl.isNullOrBlank()) {
            if (shouldLogFailure("no_url_$coverArtId")) {
                Timber.w("$TAG: No cover art URL for $coverArtId")
            }
            return null
        }

        return try {
            val request = Request.Builder().url(coverArtUrl).get().build()
            RemoteArtworkCache.download(okHttpClient, request, cachedFile, downloadLimiterFor(repository.serverUrl))
        } catch (e: Exception) {
            // A cancelled fetch (its list item scrolled away) is not a failed download.
            if (e is CancellationException) throw e
            if (e !is RemoteArtworkCache.ServerUnreachableException && shouldLogFailure("download_$coverArtId")) {
                Timber.w(e, "$TAG: Failed to download cover art for $coverArtId")
            }
            null
        }
    }

    /**
     * Factory for creating NavidromeCoilFetcher instances.
     * Registered with Coil's ImageLoader to handle navidrome_cover:// URIs.
     */
    class Factory @Inject constructor(
        private val accounts: dagger.Lazy<NavidromeAccounts>,
        private val okHttpClient: dagger.Lazy<OkHttpClient>
    ) : Fetcher.Factory<Uri> {

        private var cacheDir: File? = null

        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            return if (data.scheme == NavidromeCoverUri.SCHEME) {
                val cache = cacheDir ?: options.context.cacheDir.also { cacheDir = it }
                NavidromeCoilFetcher(data, accounts.get(), okHttpClient.get(), cache, options.size)
            } else {
                null
            }
        }
    }
}
