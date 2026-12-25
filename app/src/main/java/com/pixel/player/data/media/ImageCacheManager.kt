package com.pixel.player.data.media

import android.content.Context
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.pixel.player.data.image.RemoteArtworkCache
import com.pixel.player.data.provider.SharedArtworkContentProvider
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.LocalArtworkUri
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImageCacheManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /**
     * Drops every decoded and on-disk image Coil holds.
     *
     * Needed when artwork changes for the whole library at once and there is no list of affected
     * URIs to hand to [invalidateCoverArtCaches].
     */
    @OptIn(ExperimentalCoilApi::class)
    fun clearAllCoverArtCaches() {
        val imageLoader = context.imageLoader
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
        RemoteArtworkCache.clearCache(context.cacheDir)
    }

    /**
     * Drops everything cached for the covers at [uriStrings], at every size. For a song on the
     * device that covers all versions of its URI, and the form handed to other apps.
     */
    @OptIn(ExperimentalCoilApi::class)
    fun invalidateCoverArtCaches(vararg uriStrings: String?) {
        val imageLoader = context.imageLoader
        val staleUris = uriStrings.filterNotNull().filter(String::isNotBlank).flatMapTo(HashSet()) { uri ->
            val songId = LocalArtworkUri.parseSongId(uri)
            if (songId != null) {
                AlbumArtUtils.clearCacheForSong(context, songId)
                listOf(
                    LocalArtworkUri.buildSongUri(songId),
                    SharedArtworkContentProvider.buildSongUriString(context.packageName, songId)
                )
            } else {
                imageLoader.diskCache?.remove(uri)
                listOf(uri)
            }
        }
        val memoryCache = imageLoader.memoryCache ?: return
        memoryCache.keys
            .filter { key -> staleUris.any { isCacheKeyOfCover(key.key, it) } }
            .forEach { memoryCache.remove(it) }
    }
}

/**
 * Whether [cacheKey] belongs to the cover at [coverUri]. Memory cache keys are the URI itself or
 * the URI followed by a query (its version) and a size suffix such as `_600x600`.
 */
internal fun isCacheKeyOfCover(cacheKey: String, coverUri: String): Boolean =
    cacheKey.startsWith(coverUri) &&
        (cacheKey.length == coverUri.length || cacheKey[coverUri.length] == '?' || cacheKey[coverUri.length] == '_')
