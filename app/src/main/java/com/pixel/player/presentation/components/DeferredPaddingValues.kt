package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Padding whose sides are read while measuring, as lazy lists and padding modifiers read theirs.
 * The keyboard, a collapsing top bar or an animation that moves them every frame then lays the
 * content out again instead of recomposing it.
 */
@Stable
internal class DeferredPaddingValues(
    private val end: () -> Dp = { 0.dp },
    private val top: () -> Dp = { 0.dp },
    private val bottom: () -> Dp = { 0.dp },
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        if (layoutDirection == LayoutDirection.Ltr) 0.dp else end().coerceAtLeast(0.dp)

    override fun calculateTopPadding(): Dp = top().coerceAtLeast(0.dp)

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        if (layoutDirection == LayoutDirection.Ltr) end().coerceAtLeast(0.dp) else 0.dp

    override fun calculateBottomPadding(): Dp = bottom().coerceAtLeast(0.dp)
}
