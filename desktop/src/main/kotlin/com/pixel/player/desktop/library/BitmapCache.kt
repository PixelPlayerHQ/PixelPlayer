package com.pixel.player.desktop.library

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import java.util.WeakHashMap
import org.jetbrains.skia.Bitmap

/**
 * The bitmaps used last, up to [maxBytes] of pixels. One that drops out is freed at once if everyone
 * who got it has called [release], and otherwise when nobody refers to it any more. Thread-safe.
 */
internal class BitmapCache(private val maxBytes: Long) {
    private class Uses(var count: Int = 0, var isCached: Boolean = true)

    private val images = LinkedHashMap<Long, ImageBitmap>(64, 0.75f, true)
    private val uses = WeakHashMap<ImageBitmap, Uses>()

    /** Of the bitmaps in the cache. */
    @get:Synchronized
    var bytes = 0L
        private set

    @Synchronized
    operator fun get(key: Long): ImageBitmap? = images[key]?.also { uses.getValue(it).count++ }

    /** Takes over [bitmap] and returns it as [get] does. */
    @Synchronized
    fun put(key: Long, bitmap: Bitmap): ImageBitmap {
        val image = bitmap.asComposeImageBitmap()
        uses[image] = Uses(count = 1)
        bytes += bitmap.computeByteSize()
        images.put(key, image)?.let(::drop)
        val eldest = images.values.iterator()
        while (bytes > maxBytes && eldest.hasNext()) {
            val candidate = eldest.next()
            eldest.remove()
            drop(candidate)
        }
        return image
    }

    @Synchronized
    fun release(image: ImageBitmap) {
        val use = uses[image] ?: return
        use.count--
        if (use.count == 0 && !use.isCached) free(image)
    }

    @Synchronized
    fun clear() {
        images.values.forEach(::drop)
        images.clear()
    }

    private fun drop(image: ImageBitmap) {
        bytes -= image.asSkiaBitmap().computeByteSize()
        val use = uses.getValue(image)
        use.isCached = false
        if (use.count == 0) free(image)
    }

    private fun free(image: ImageBitmap) {
        uses.remove(image)
        image.asSkiaBitmap().close()
    }
}
