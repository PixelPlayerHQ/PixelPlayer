package com.pixel.player.video

import android.content.Context
import android.media.ThumbnailUtils
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Video thumbnails made by the system, a few at a time so that fast scrolling stays smooth. */
internal object VideoThumbnails {
    private val cache = LruCache<Uri, ImageBitmap>(80)
    private val dispatcher = Dispatchers.IO.limitedParallelism(3)

    fun cached(uri: Uri): ImageBitmap? = cache.get(uri)

    fun forget(uri: Uri) {
        cache.remove(uri)
    }

    /** Null when the system cannot make one, as with a damaged file. */
    suspend fun load(context: Context, uri: Uri): ImageBitmap? = cached(uri) ?: withContext(dispatcher) {
        try {
            val size = Size(480, 480)
            val bitmap = if (uri.scheme == "file") {
                ThumbnailUtils.createVideoThumbnail(File(requireNotNull(uri.path)), size, null)
            } else {
                context.contentResolver.loadThumbnail(uri, size, null)
            }
            bitmap.asImageBitmap().also { cache.put(uri, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
