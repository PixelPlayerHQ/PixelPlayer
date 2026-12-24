package com.pixel.player.presentation.components

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.utils.LocalArtworkUri

val SmartImageCompactListTargetSize = Size(96, 96)
val SmartImageListTargetSize = Size(128, 128)
private val DefaultSmartImageSize = Size(300, 300)

/** Decode size for square artwork drawn at [drawnSize], so it is sharp on every screen density. */
@Composable
internal fun rememberArtworkTargetSize(drawnSize: Dp, maxPx: Int = 512): Size {
    val sizePx = with(LocalDensity.current) { drawnSize.roundToPx() }.coerceIn(1, maxPx)
    return remember(sizePx) { Size(sizePx, sizePx) }
}

@Composable
fun SmartImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholderResId: Int = R.drawable.ic_music_placeholder,
    errorResId: Int = R.drawable.ic_music_placeholder,
    shape: Shape = RectangleShape,
    contentScale: ContentScale = ContentScale.Crop,
    crossfadeDurationMillis: Int = 300,
    useDiskCache: Boolean = true,
    useMemoryCache: Boolean = true,
    allowHardware: Boolean = true,
    targetSize: Size = DefaultSmartImageSize,
    colorFilter: ColorFilter? = null,
    alpha: Float = 1f,
    placeholderModel: Any? = null,
    placeHolderBackgroundColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    placeholderIconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onState: ((AsyncImagePainter.State) -> Unit)? = null
) {
    val context = LocalContext.current
    val clippedModifier = modifier.clip(shape)
    val requestTargetSize = remember(targetSize) {
        safeAlbumArtTargetSize(targetSize)
    }

    if (model == null || model is ImageVector || model is Painter || model is ImageBitmap || model is Bitmap) {
        if (model == null) {
            Placeholder(
                modifier = clippedModifier,
                drawableResId = placeholderResId,
                contentDescription = contentDescription,
                containerColor = placeHolderBackgroundColor,
                iconColor = placeholderIconTint,
                alpha = alpha
            )
        } else {
            handleDirectModel(
                data = model,
                modifier = clippedModifier,
                contentDescription = contentDescription,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
        }
        return
    }

    val artworkModel = rememberArtworkModelWithCacheVersion(model)
    val request = remember(
        context,
        artworkModel,
        crossfadeDurationMillis,
        useDiskCache,
        useMemoryCache,
        allowHardware,
        requestTargetSize
    ) {
        if (artworkModel is ImageRequest) {
            if (targetSize == DefaultSmartImageSize && artworkModel.defined.sizeResolver != null) {
                artworkModel
            } else {
                artworkModel.newBuilder(context)
                    .size(requestTargetSize)
                    .build()
            }
        } else {
            ImageRequest.Builder(context)
                .data(artworkModel)
                .crossfade(crossfadeDurationMillis)
                .diskCachePolicy(
                    if (useDiskCache && !LocalArtworkUri.isLocalArtworkUri(artworkModel as? String)) {
                        CachePolicy.ENABLED
                    } else {
                        CachePolicy.DISABLED
                    }
                )
                .memoryCachePolicy(if (useMemoryCache) CachePolicy.ENABLED else CachePolicy.DISABLED)
                .allowHardware(allowHardware)
                .size(requestTargetSize)
                .build()
        }
    }

    if (placeholderModel != null) {
        var imageState by remember(request) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
        val handleState: (AsyncImagePainter.State) -> Unit = { next ->
            imageState = next
            onState?.invoke(next)
        }
        Box(modifier = clippedModifier) {
            when (imageState) {
                is AsyncImagePainter.State.Success -> Unit
                is AsyncImagePainter.State.Loading -> {
                    AsyncImage(
                        model = placeholderModel,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = contentScale,
                        colorFilter = colorFilter,
                        alpha = alpha
                    )
                }
                else -> {
                    Placeholder(
                        modifier = Modifier.fillMaxSize(),
                        drawableResId = if (imageState is AsyncImagePainter.State.Error) errorResId else placeholderResId,
                        contentDescription = contentDescription,
                        containerColor = placeHolderBackgroundColor,
                        iconColor = placeholderIconTint,
                        alpha = alpha
                    )
                }
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha,
                onLoading = handleState,
                onSuccess = handleState,
                onError = handleState
            )
        }
    } else {
        val placeholderPainter = rememberPlaceholderPainter(
            drawableResId = placeholderResId,
            containerColor = placeHolderBackgroundColor,
            iconColor = placeholderIconTint
        )
        val errorPainter = if (errorResId == placeholderResId) {
            placeholderPainter
        } else {
            rememberPlaceholderPainter(
                drawableResId = errorResId,
                containerColor = placeHolderBackgroundColor,
                iconColor = placeholderIconTint
            )
        }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            modifier = clippedModifier,
            contentScale = contentScale,
            colorFilter = colorFilter,
            alpha = alpha,
            placeholder = placeholderPainter,
            error = errorPainter,
            onLoading = onState,
            onSuccess = onState,
            onError = onState
        )
    }
}

@Composable
private fun handleDirectModel(
    data: Any?,
    modifier: Modifier,
    contentDescription: String?,
    contentScale: ContentScale,
    colorFilter: ColorFilter?,
    alpha: Float
): Any? {
    return when (data) {
        is ImageVector -> {
            Image(
                imageVector = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is Painter -> {
            Image(
                painter = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is ImageBitmap -> {
            Image(
                bitmap = data,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        is Bitmap -> {
            Image(
                bitmap = data.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale,
                colorFilter = colorFilter,
                alpha = alpha
            )
            data
        }
        else -> null
    }
}

private val PlaceholderIconSize = 32.dp

/** The look of [Placeholder] as a painter, for an image that is loading or failed to load. */
@Composable
private fun rememberPlaceholderPainter(
    @DrawableRes drawableResId: Int,
    containerColor: Color,
    iconColor: Color
): Painter {
    val icon = painterResource(drawableResId)
    val iconSizePx = with(LocalDensity.current) { PlaceholderIconSize.toPx() }
    return remember(icon, iconSizePx, containerColor, iconColor) {
        PlaceholderPainter(icon, iconSizePx, containerColor, ColorFilter.tint(iconColor))
    }
}

/**
 * Fills its bounds with [containerColor] and centers [icon] on them. Without an intrinsic size the
 * image's content scale can't enlarge and crop the icon.
 */
private class PlaceholderPainter(
    private val icon: Painter,
    private val iconSizePx: Float,
    private val containerColor: Color,
    private val iconFilter: ColorFilter
) : Painter() {
    private var alpha = 1f
    private var colorFilter: ColorFilter? = null

    override val intrinsicSize: androidx.compose.ui.geometry.Size
        get() = androidx.compose.ui.geometry.Size.Unspecified

    override fun applyAlpha(alpha: Float): Boolean {
        this.alpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        this.colorFilter = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        // A color filter means the image itself is a tinted glyph; a filled box would flash behind it.
        if (colorFilter == null) drawRect(containerColor, alpha = alpha)
        val side = minOf(iconSizePx, size.minDimension)
        inset(horizontal = (size.width - side) / 2f, vertical = (size.height - side) / 2f) {
            with(icon) { draw(size, alpha, colorFilter ?: iconFilter) }
        }
    }
}

@Composable
private fun Placeholder(
    modifier: Modifier,
    @DrawableRes drawableResId: Int,
    contentDescription: String?,
    containerColor: Color,
    iconColor: Color,
    alpha: Float,
) {
    Box(
        modifier = modifier
            .alpha(alpha)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(drawableResId),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(iconColor),
            modifier = Modifier.size(PlaceholderIconSize),
            contentScale = ContentScale.Fit
        )
    }
}
