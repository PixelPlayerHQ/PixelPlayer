package com.pixel.player.desktop.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit

/** Keeps [content] as it is in every language: a song runs from left to right, and so does the scale of its frequencies. */
@Composable
fun LeftToRight(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

internal val LayoutDirection.isMirrored get() = this == LayoutDirection.Rtl

/** Turns a way towards the end of a line into one to the right: -1 in a mirrored window. */
internal val LayoutDirection.forward get() = if (isMirrored) -1 else 1

/** The left edge of something [width] wide that is [distance] away from where a line begins. */
internal fun DrawScope.fromStart(distance: Float, width: Float): Float =
    if (layoutDirection.isMirrored) size.width - distance - width else distance

/**
 * For text in a mirrored window: a name in Latin letters keeps its own order, full stop and brackets
 * included, and stands at the right like everything else. Letters that join can't be moved together.
 */
@Composable
internal fun TextStyle.forWindow(): TextStyle {
    val direction = LocalLayoutDirection.current
    return if (direction.isMirrored) remember(this) { mirrored() } else this
}

internal fun TextStyle.mirrored() = copy(
    textDirection = TextDirection.ContentOrRtl,
    textAlign = if (textAlign == TextAlign.Unspecified) TextAlign.Right else textAlign,
    letterSpacing = TextUnit.Unspecified,
)
