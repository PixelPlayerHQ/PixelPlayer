package com.lostf1sh.pixelplayeross.presentation.components

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints

/**
 * Blurs the content by [radiusPx], a radius in full-resolution pixels, in a layer of half its width
 * and height, so the GPU buffers of the blur are a quarter of the size. At radius 0 there is no
 * offscreen layer and the content draws sharp at full resolution.
 *
 * The content always fills the maximum constraints, which must be bounded. It is scaled while
 * drawing only: layout, coordinates and touch handling see it at its full size.
 *
 * Every distinct radius builds a new blur effect, so quantize [radiusPx]. Remember the returned
 * modifier.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal fun Modifier.halfResolutionBlur(radiusPx: State<Float>): Modifier {
    val effectCache = BlurEffectCache()
    // The draw blocks read this instead of the radius. A new radius then only swaps the effect;
    // recording the half-size layer again would make HWUI rasterise all of the content again.
    val isBlurred = derivedStateOf { radiusPx.value > 0f }

    return this
        .drawWithContent {
            if (isBlurred.value) {
                scale(
                    scaleX = 1f / halfSizeScale(size.width),
                    scaleY = 1f / halfSizeScale(size.height),
                    pivot = Offset.Zero
                ) {
                    this@drawWithContent.drawContent()
                }
            } else {
                drawContent()
            }
        }
        .layout { measurable, constraints ->
            // The maximum tells the layout below the full size; without a minimum it may report
            // half of that, which is the size of the layer between the two.
            val halfSize = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) { halfSize.place(0, 0) }
        }
        .graphicsLayer { renderEffect = effectCache.get(radiusPx.value / 2f) }
        .layout { measurable, constraints ->
            val fullSize = measurable.measure(
                Constraints.fixed(constraints.maxWidth, constraints.maxHeight)
            )
            layout(halfPx(constraints.maxWidth), halfPx(constraints.maxHeight)) {
                fullSize.place(0, 0)
            }
        }
        .drawWithContent {
            if (isBlurred.value) {
                scale(
                    scaleX = halfSizeScale(size.width),
                    scaleY = halfSizeScale(size.height),
                    pivot = Offset.Zero
                ) {
                    this@drawWithContent.drawContent()
                }
            } else {
                drawContent()
            }
        }
        // Keeps the content's own recording when the blocks above draw again.
        .graphicsLayer { }
}

private fun halfPx(fullPx: Int): Int = (fullPx + 1) / 2

/** Slightly above 0.5 for odd sizes, so the content fills the rounded-up layer to its last pixel. */
private fun halfSizeScale(fullPx: Float): Float = halfPx(fullPx.toInt()) / fullPx
