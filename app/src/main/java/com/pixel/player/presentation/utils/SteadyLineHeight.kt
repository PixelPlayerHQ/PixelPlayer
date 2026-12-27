package com.pixel.player.presentation.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.roundToInt

/**
 * For a text of one line in [style]: takes the height and baseline of a line of plain letters.
 * Symbols and stacked marks come from other fonts, whose taller glyphs stretch the line even when
 * the style sets a line height, so cards next to each other would end up at different heights.
 * What is taller than the line is drawn over the space around it.
 */
@Composable
fun Modifier.steadyLineHeight(style: TextStyle): Modifier {
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val line = remember(measurer, style) { measurer.measure("A", style, maxLines = 1) }
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, line.size.height) {
            placeable.place(0, line.firstBaseline.roundToInt() - placeable[FirstBaseline])
        }
    }
}
