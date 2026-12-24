package com.pixel.player.presentation.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/**
 * Fades a horizontally scrolling row out over [width] at the edges it goes on past. The start is
 * the right edge in right-to-left languages.
 */
internal fun Modifier.horizontalEdgeFades(
    width: Dp,
    fadeStart: () -> Boolean,
    fadeEnd: () -> Boolean,
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val widthPx = width.toPx()
        val left = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = widthPx)
        val right = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - widthPx)
        val isRtl = layoutDirection == LayoutDirection.Rtl
        onDrawWithContent {
            drawContent()
            if (fadeStart()) drawRect(if (isRtl) right else left, blendMode = BlendMode.DstIn)
            if (fadeEnd()) drawRect(if (isRtl) left else right, blendMode = BlendMode.DstIn)
        }
    }
