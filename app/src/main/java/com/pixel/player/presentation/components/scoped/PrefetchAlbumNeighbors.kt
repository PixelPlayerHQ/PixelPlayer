package com.pixel.player.presentation.components.scoped

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil.request.CachePolicy
import coil.size.Size
import com.pixel.player.data.image.withNavidromeCoverSize
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.albumArtMemoryCacheKey
import com.pixel.player.presentation.components.safeAlbumArtTargetSize
import com.pixel.player.presentation.components.withLocalArtworkCacheVersion
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.LocalArtworkUri
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun PrefetchAlbumNeighbors(
    isActive: Boolean,
    pagerState: PagerState,
    queue: ImmutableList<Song>,
    radius: Int = 1,
    targetSize: Size = Size(600, 600),
    anchorIndex: Int? = null,
    navidromeCoverSizePx: Int,
) {
    if (!isActive || queue.isEmpty()) return
    val context = LocalContext.current
    val imageLoader = coil.Coil.imageLoader(context)
    val requestTargetSize = remember(targetSize) {
        safeAlbumArtTargetSize(targetSize)
    }

    val artworkVersion = AlbumArtUtils.artworkCacheVersionState

    LaunchedEffect(pagerState, queue, anchorIndex, requestTargetSize, navidromeCoverSizePx, artworkVersion) {
        snapshotFlow { 
            if (pagerState.isScrollInProgress) pagerState.currentPage 
            else anchorIndex ?: pagerState.currentPage 
        }
            .distinctUntilChanged()
            .collect { page ->
                val indices = (page - radius..page + radius)
                    .filter { it in queue.indices && it != page }
                indices.forEach { idx ->
                    queue[idx].albumArtUriString?.withNavidromeCoverSize(navidromeCoverSizePx)?.let { uri ->
                        val diskPolicy = if (LocalArtworkUri.isLocalArtworkUri(uri)) coil.request.CachePolicy.DISABLED else coil.request.CachePolicy.ENABLED
                        // The same model and key as OptimizedAlbumArt, or it would load the cover again.
                        val model = withLocalArtworkCacheVersion(uri, artworkVersion)
                        val memoryCacheKey = albumArtMemoryCacheKey(model, requestTargetSize)
                        val req = coil.request.ImageRequest.Builder(context)
                            .data(model)
                            .size(requestTargetSize)
                            .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                            .apply {
                                if (memoryCacheKey != null) {
                                    memoryCacheKey(memoryCacheKey)
                                }
                            }
                            .diskCachePolicy(diskPolicy)
                            .networkCachePolicy(coil.request.CachePolicy.ENABLED)
                            .allowHardware(true)
                            .build()
                        imageLoader.enqueue(req)
                    }
                }
            }
    }
}
