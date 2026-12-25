package com.pixel.player.data.service

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.WidgetThemeColors
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import com.pixel.player.presentation.viewmodel.ColorSchemeProcessor
import com.pixel.player.ui.glancewidget.isLocalWidgetArtwork
import com.pixel.player.ui.glancewidget.readBytesCapped
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.ArtworkTransportSanitizer
import com.pixel.player.utils.MediaItemBuilder
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber

/** How the colors of a cover are made. */
internal data class WidgetPalette(val style: AlbumArtPaletteStyle, val colorAccuracy: Int)

/** Loads the current song's cover, small enough to be sent to a launcher, and its colors. */
internal class WidgetArtworkLoader(
    private val context: Context,
    private val musicRepository: MusicRepository,
    private val colorSchemeProcessor: ColorSchemeProcessor,
) {
    suspend fun load(request: WidgetArtworkRequest): WidgetArtwork = withContext(Dispatchers.IO) {
        val (cover, uri) = embeddedCover(request) ?: coverAtAnAddress(request)
            // Colors come from the same image, and asking a server again would take as long again.
            ?: return@withContext WidgetArtwork(cover = null, colors = null)
        val scheme = if (request.palette != null && uri != null) {
            colorSchemeProcessor.getOrGenerateColorScheme(
                albumArtUri = uri,
                paletteStyle = request.palette.style,
                colorAccuracyLevel = request.palette.colorAccuracy
            )
        } else {
            null
        }
        WidgetArtwork(cover, scheme?.toWidgetColors())
    }

    private fun embeddedCover(request: WidgetArtworkRequest): Pair<ByteArray, String?>? {
        val bytes = request.embedded?.takeIf { it.isNotEmpty() } ?: return null
        val sanitized = runCatching { sanitize(bytes) }.getOrNull() ?: return null
        return sanitized to request.uris.firstOrNull()
    }

    private suspend fun coverAtAnAddress(request: WidgetArtworkRequest): Pair<ByteArray, String>? {
        for (uri in request.uris) read(uri)?.let { return it to uri }
        val libraryUri = request.mediaId?.takeIf { it.isNotBlank() }
            ?.let { musicRepository.getSong(it).first() }
            ?.let(::widgetArtworkUri)
            ?.toString()
            ?.takeIf { it !in request.uris }
            ?: return null
        return read(libraryUri)?.let { it to libraryUri }
    }

    private suspend fun read(uri: String): ByteArray? = try {
        if (isLocalWidgetArtwork(uri)) {
            AlbumArtUtils.openArtworkInputStream(context, uri.toUri())
                ?.use { readBytesCapped(it, ArtworkTransportSanitizer.WIDGET_CONFIG.sourceBytesLimit) }
                ?.let(::sanitize)
        } else {
            readThroughImageLoader(uri)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "Could not read the widget cover %s", uri)
        null
    }

    private suspend fun readThroughImageLoader(uri: String): ByteArray? {
        val sizePx = ArtworkTransportSanitizer.WIDGET_CONFIG.maxDimensionPx
        val drawable = context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(uri.toUri())
                .size(sizePx, sizePx)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .networkCachePolicy(CachePolicy.ENABLED)
                .build()
        ).drawable ?: return null
        val bitmap = drawable.toBitmap(
            width = drawable.intrinsicWidth.takeIf { it > 0 } ?: sizePx,
            height = drawable.intrinsicHeight.takeIf { it > 0 } ?: sizePx,
            config = Bitmap.Config.ARGB_8888,
        )
        return ByteArrayOutputStream()
            .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            .toByteArray()
            .let(::sanitize)
    }

    private fun sanitize(bytes: ByteArray): ByteArray? = ArtworkTransportSanitizer.sanitizeEncodedBytes(
        data = bytes,
        config = ArtworkTransportSanitizer.WIDGET_CONFIG,
    )

    private fun ColorSchemePair.toWidgetColors() = WidgetThemeColors(
        lightSurfaceContainer = light.surfaceContainer.toArgb(),
        lightSurfaceContainerLowest = light.surfaceContainerLowest.toArgb(),
        lightSurfaceContainerLow = light.surfaceContainerLow.toArgb(),
        lightSurfaceContainerHigh = light.surfaceContainerHigh.toArgb(),
        lightSurfaceContainerHighest = light.surfaceContainerHighest.toArgb(),
        lightTitle = light.onSurface.toArgb(),
        lightArtist = light.onSurfaceVariant.toArgb(),
        lightPlayPauseBackground = light.primary.toArgb(),
        lightPlayPauseIcon = light.onPrimary.toArgb(),
        lightPrevNextBackground = light.onPrimary.toArgb(),
        lightPrevNextIcon = light.primary.toArgb(),

        darkSurfaceContainer = dark.surfaceContainer.toArgb(),
        darkSurfaceContainerLowest = dark.surfaceContainerLowest.toArgb(),
        darkSurfaceContainerLow = dark.surfaceContainerLow.toArgb(),
        darkSurfaceContainerHigh = dark.surfaceContainerHigh.toArgb(),
        darkSurfaceContainerHighest = dark.surfaceContainerHighest.toArgb(),
        darkTitle = dark.onSurface.toArgb(),
        darkArtist = dark.onSurfaceVariant.toArgb(),
        darkPlayPauseBackground = dark.primary.toArgb(),
        darkPlayPauseIcon = dark.onPrimary.toArgb(),
        darkPrevNextBackground = dark.onPrimary.toArgb(),
        darkPrevNextIcon = dark.primary.toArgb()
    )

    private companion object {
        const val TAG = "WidgetArtworkLoader"
    }
}

/** The library's cover of [song], in a form the widgets can load. */
internal fun widgetArtworkUri(song: Song): Uri? = widgetArtworkUri(song.albumArtUriString)

internal fun widgetArtworkUri(raw: String?): Uri? {
    if (raw.isNullOrBlank()) return null
    return MediaItemBuilder.artworkUri(raw)
        ?: if (raw.startsWith("/")) Uri.fromFile(File(raw)) else runCatching { raw.toUri() }.getOrNull()
}
