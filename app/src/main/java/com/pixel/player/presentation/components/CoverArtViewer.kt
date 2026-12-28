package com.pixel.player.presentation.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pixel.player.R

private const val MAX_ZOOM = 6f
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Larger covers are decoded smaller; a bitmap above this size may not fit a GPU texture. */
private const val MAX_VIEWED_COVER_PX = 4096

/** A cover on the whole screen that can be zoomed and saved. [loadCover] returns null if there is none to show. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CoverArtViewer(
    loadCover: suspend () -> ImageBitmap?,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        cover = loadCover()
        isLoading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val shown = cover
            when {
                shown != null -> ZoomableCover(shown)
                isLoading -> LoadingIndicator()
                else -> Text(
                    text = stringResource(R.string.edit_song_unable_to_load_image),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White,
                    modifier = Modifier.padding(32.dp)
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FilledTonalIconButton(onClick = onDismiss, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.cd_close))
                }
                if (shown != null) {
                    FilledTonalIconButton(onClick = onSave, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.FileDownload, stringResource(R.string.edit_song_export_cover_art))
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableCover(cover: ImageBitmap) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }

    fun moveTo(newZoom: Float, newPan: Offset) {
        zoom = newZoom.coerceIn(1f, MAX_ZOOM)
        pan = clampedPan(newPan, zoom, viewSize, cover.width, cover.height)
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        moveTo(zoom * zoomChange, pan + panChange)
    }
    Image(
        bitmap = cover,
        contentDescription = stringResource(R.string.cd_cover_art_preview),
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewSize = it }
            .pointerInput(cover) {
                detectTapGestures(
                    onDoubleTap = { tap ->
                        if (zoom > 1f) {
                            moveTo(1f, Offset.Zero)
                        } else {
                            // Keeps the point that was tapped under the finger.
                            val fromCenter = tap - Offset(size.width / 2f, size.height / 2f)
                            moveTo(DOUBLE_TAP_ZOOM, fromCenter * (1f - DOUBLE_TAP_ZOOM))
                        }
                    }
                )
            }
            .transformable(transformState)
            .graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = pan.x
                translationY = pan.y
            }
    )
}

/** Keeps the edges of the zoomed cover at or outside those of the view, and centers a side that fits. */
internal fun clampedPan(pan: Offset, zoom: Float, view: IntSize, coverWidth: Int, coverHeight: Int): Offset {
    if (view.width == 0 || view.height == 0) return Offset.Zero
    val fit = minOf(view.width.toFloat() / coverWidth, view.height.toFloat() / coverHeight)
    val maxX = ((coverWidth * fit * zoom - view.width) / 2f).coerceAtLeast(0f)
    val maxY = ((coverHeight * fit * zoom - view.height) / 2f).coerceAtLeast(0f)
    return Offset(pan.x.coerceIn(-maxX, maxX), pan.y.coerceIn(-maxY, maxY))
}

/** Decodes a cover for [CoverArtViewer]. Call it off the main thread. */
internal fun decodeCoverForViewer(bytes: ByteArray): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    var sampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / sampleSize > MAX_VIEWED_COVER_PX) sampleSize *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sampleSize
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}
