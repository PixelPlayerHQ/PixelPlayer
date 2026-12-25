package com.pixel.player.ui.glancewidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.ArtworkTransportSanitizer
import com.pixel.player.utils.LocalArtworkUri
import timber.log.Timber

private val LOCAL_ARTWORK_SCHEMES = setOf("content", "file", "android.resource")

/** Whether the cover at [rawUri] is on this device, where [decodeWidgetAlbumArtBitmap] reads it. */
internal fun isLocalWidgetArtwork(rawUri: String): Boolean =
    LocalArtworkUri.isLocalArtworkUri(rawUri) ||
        rawUri.startsWith("/") ||
        rawUri.substringBefore(':', missingDelimiterValue = "").lowercase() in LOCAL_ARTWORK_SCHEMES

internal fun decodeWidgetAlbumArtBitmap(
    context: Context,
    rawUri: String,
    targetWidthPx: Int,
    targetHeightPx: Int,
): Bitmap? {
    // A provider reports a song without a cover by throwing.
    val encodedBytes = try {
        AlbumArtUtils.openArtworkInputStream(context.applicationContext, Uri.parse(rawUri))?.use { input ->
            readBytesCapped(input, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit)
        }
    } catch (e: Exception) {
        Timber.tag("WidgetArtworkDecoder").w(e, "Could not read widget artwork %s", rawUri)
        null
    } ?: return null
    return decodeSampledBitmap(encodedBytes, targetWidthPx, targetHeightPx)
}

/** Decodes [encodedBytes] at the smallest power-of-two fraction that still covers the target. */
internal fun decodeSampledBitmap(encodedBytes: ByteArray, targetWidthPx: Int, targetHeightPx: Int): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(encodedBytes, 0, encodedBytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null

    var inSampleSize = 1
    while (
        options.outHeight / (inSampleSize * 2) >= targetHeightPx &&
        options.outWidth / (inSampleSize * 2) >= targetWidthPx
    ) {
        inSampleSize *= 2
    }
    options.inSampleSize = inSampleSize
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(encodedBytes, 0, encodedBytes.size, options)
}

/** Null for more than [maxBytes], and for nothing at all. */
internal fun readBytesCapped(input: java.io.InputStream, maxBytes: Int): ByteArray? {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var totalRead = 0
    while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        totalRead += read
        if (totalRead > maxBytes) return null
        output.write(buffer, 0, read)
    }
    return output.toByteArray().takeIf { it.isNotEmpty() }
}
