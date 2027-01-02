package com.pixel.player.presentation.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val FadeHeight = 28.dp

/**
 * Lets what scrolls out at the top of a list fade into the plain [background] instead of being cut
 * off below controls that stay. The fade grows with the first bit of scrolling.
 */
internal fun Modifier.scrolledTopFade(state: LazyListState, background: Color): Modifier =
    scrolledTopFade(background, { state.firstVisibleItemIndex }, { state.firstVisibleItemScrollOffset })

internal fun Modifier.scrolledTopFade(state: LazyGridState, background: Color): Modifier =
    scrolledTopFade(background, { state.firstVisibleItemIndex }, { state.firstVisibleItemScrollOffset })

private fun Modifier.scrolledTopFade(
    background: Color,
    firstIndex: () -> Int,
    firstOffset: () -> Int,
): Modifier = drawWithCache {
    val height = FadeHeight.toPx()
    val fade = Brush.verticalGradient(
        0f to background,
        0.25f to background.copy(alpha = 0.85f),
        1f to background.copy(alpha = 0f),
        endY = height
    )
    val area = Size(size.width, height)
    onDrawWithContent {
        drawContent()
        val scrolled = if (firstIndex() > 0) height else firstOffset().toFloat()
        val alpha = (scrolled / height).coerceAtMost(1f)
        if (alpha > 0f) drawRect(fade, size = area, alpha = alpha)
    }
}
