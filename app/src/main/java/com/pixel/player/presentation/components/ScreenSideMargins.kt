package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.plus
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Side margins that keep a screen's content centered and at most as wide as its [ScreenWrapper]
 * asks for; zero on screens without a maximum width. The screen itself still fills the window:
 * lists add the margins to their content padding (see [screenContentPadding]), so the empty sides
 * of a wide window scroll too, and bars paint their background from edge to edge.
 */
val LocalScreenSideMargins = staticCompositionLocalOf { PaddingValues(0.dp) }

/**
 * Content padding of a screen's main list: the given padding inside [LocalScreenSideMargins] and
 * below [topBar], which the list follows while it is measured.
 */
@Composable
fun screenContentPadding(
    start: Dp = 0.dp,
    top: Dp = 0.dp,
    end: Dp = 0.dp,
    bottom: Dp = 0.dp,
    topBar: CollapsibleTopBarState? = null
): PaddingValues {
    val margins = LocalScreenSideMargins.current
    return remember(margins, start, top, end, bottom, topBar) {
        val padding = margins + PaddingValues(start = start, top = top, end = end, bottom = bottom)
        if (topBar == null) padding else padding + topBar.padding
    }
}

/** Space under the last item of a screen's list, so it can scroll clear of the mini player. */
@Composable
fun miniPlayerClearance(): Dp =
    MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp

/** Fills the window and provides the [LocalScreenSideMargins] that center [content] in it. */
@Composable
internal fun ProvideScreenSideMargins(maxContentWidth: Dp, content: @Composable () -> Unit) {
    val margins = remember(maxContentWidth) { CenteringMargins(maxContentWidth) }
    Box(modifier = Modifier.fillMaxSize().then(margins.measuredWidth)) {
        CompositionLocalProvider(LocalScreenSideMargins provides margins, content = content)
    }
}

/**
 * Set while the screen is measured and read while its content is, so the first frame is already
 * centered and a resized window needs no recomposition.
 */
@Stable
private class CenteringMargins(private val maxContentWidth: Dp) : PaddingValues {
    private var side by mutableStateOf(0.dp)

    val measuredWidth: Modifier = Modifier.layout { measurable, constraints ->
        side = ((constraints.maxWidth.toDp() - maxContentWidth) / 2).coerceAtLeast(0.dp)
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = side

    override fun calculateTopPadding(): Dp = 0.dp

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = side

    override fun calculateBottomPadding(): Dp = 0.dp
}
