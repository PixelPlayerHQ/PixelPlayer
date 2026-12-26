package com.pixel.player.video

import android.content.Context
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Video thumbnails made by the system, a few at a time so that fast scrolling stays smooth. */
internal object VideoThumbnails {
    private val cache = LruCache<Uri, ImageBitmap>(60)
    private val dispatcher = Dispatchers.IO.limitedParallelism(3)

    fun cached(uri: Uri): ImageBitmap? = cache.get(uri)

    /** Null when the system cannot make one, as with a damaged file. */
    suspend fun load(context: Context, uri: Uri): ImageBitmap? = cached(uri) ?: withContext(dispatcher) {
        try {
            context.contentResolver.loadThumbnail(uri, Size(480, 270), null)
                .asImageBitmap()
                .also { cache.put(uri, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
