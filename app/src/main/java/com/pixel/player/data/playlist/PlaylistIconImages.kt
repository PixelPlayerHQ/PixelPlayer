package com.pixel.player.data.playlist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/*
 * The icon name of a playlist is one of the built-in names or, for an image the user picked, the
 * path of the PNG file the app made of it. Until the playlist is saved it is the picked image's URI.
 */

const val DEFAULT_PLAYLIST_ICON = "MusicNote"

/** How the names of the files start that [savePlaylistIcon] makes. */
internal const val PLAYLIST_ICON_FILE_PREFIX = "playlist_icon_"

/** The longest side of a saved icon, in pixels. */
private const val PLAYLIST_ICON_SIZE = 512

private const val OPAQUE_ALPHA = 128
private const val VISIBLE_ALPHA = 24

/** Whether [iconName] is an image of the user instead of a built-in icon. */
fun isCustomPlaylistIcon(iconName: String): Boolean = iconName.startsWith('/') || isPickedPlaylistIcon(iconName)

/** Whether [iconName] is an image that was picked but isn't saved yet. */
internal fun isPickedPlaylistIcon(iconName: String): Boolean = "://" in iconName

/** Whether an image can be shown as the silhouette of its opaque pixels. */
enum class PlaylistIconFit {
    USABLE,

    /** It would show as a filled square. */
    NO_TRANSPARENCY,

    /** It can't be read, or there is nothing to see in it. */
    UNUSABLE
}

/**
 * How the image with these ARGB [pixels] fits. A few stray transparent pixels don't make a
 * silhouette: at least one in a hundred has to be transparent.
 */
internal fun playlistIconFit(pixels: IntArray): PlaylistIconFit {
    var transparent = 0
    var hasVisible = false
    for (pixel in pixels) {
        val alpha = pixel ushr 24
        if (alpha < OPAQUE_ALPHA) transparent++
        if (alpha >= VISIBLE_ALPHA) hasVisible = true
    }
    return when {
        !hasVisible -> PlaylistIconFit.UNUSABLE
        transparent * 100L < pixels.size -> PlaylistIconFit.NO_TRANSPARENCY
        else -> PlaylistIconFit.USABLE
    }
}

/** The width and height to decode a [width] x [height] image at for an icon. */
internal fun playlistIconDecodeSize(width: Int, height: Int): Pair<Int, Int> {
    val scale = minOf(1f, PLAYLIST_ICON_SIZE.toFloat() / maxOf(width, height))
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}

suspend fun checkPlaylistIcon(context: Context, image: Uri): PlaylistIconFit = withContext(Dispatchers.IO) {
    readingImage { playlistIconFit(decodePlaylistIcon(context, image).pixels) } ?: PlaylistIconFit.UNUSABLE
}

/**
 * Saves the silhouette of the picked [image] in the app's storage, scaled down.
 *
 * @return the icon name to store, or null when the image can't be used.
 */
internal suspend fun savePlaylistIcon(context: Context, image: String): String? = withContext(Dispatchers.IO) {
    readingImage {
        val icon = decodePlaylistIcon(context, image.toUri())
        val pixels = icon.pixels
        if (playlistIconFit(pixels) != PlaylistIconFit.USABLE) return@readingImage null
        // Only the shape is ever shown, and without its colors the file is much smaller.
        for (index in pixels.indices) pixels[index] = pixels[index] and 0xFF000000.toInt()
        val silhouette = Bitmap.createBitmap(pixels, icon.width, icon.height, Bitmap.Config.ARGB_8888)
        val file = File(context.filesDir, "$PLAYLIST_ICON_FILE_PREFIX${UUID.randomUUID()}.png")
        try {
            file.outputStream().use { out ->
                if (!silhouette.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException("Could not write $file")
            }
        } catch (e: IOException) {
            file.delete()
            throw e
        } finally {
            silhouette.recycle()
        }
        file.absolutePath
    }
}

private class DecodedIcon(val pixels: IntArray, val width: Int, val height: Int)

private fun decodePlaylistIcon(context: Context, image: Uri): DecodedIcon {
    val source = ImageDecoder.createSource(context.contentResolver, image)
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val (width, height) = playlistIconDecodeSize(info.size.width, info.size.height)
        decoder.setTargetSize(width, height)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return DecodedIcon(pixels, bitmap.width, bitmap.height).also { bitmap.recycle() }
}

/** The app that provides the image can fail in any way, so every failure counts as no image. */
private inline fun <T> readingImage(read: () -> T?): T? = try {
    read()
} catch (e: Exception) {
    Timber.e(e, "Could not use an image as playlist icon")
    null
} catch (e: OutOfMemoryError) {
    Timber.e(e, "No memory for a playlist icon")
    null
}
