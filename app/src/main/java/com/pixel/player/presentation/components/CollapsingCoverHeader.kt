package com.pixel.player.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.ui.theme.PixelPlayerStatusBarStyle
import com.pixel.player.ui.theme.RoundedSans
import kotlin.math.roundToInt

private val CoverStatusBarFade = 40.dp

/** How far the hero of an album or artist page rides up over the bottom of the open cover. */
internal val HeroCoverOverlap = 120.dp

/** How far the list has ridden down with the open bar, less [overlapPx] of its cover. */
internal fun CollapsibleTopBarState.listOffsetPx(overlapPx: Float): Int =
    (heightPx - minHeightPx - overlapPx * (1f - collapseFraction)).roundToInt().coerceAtLeast(0)

/**
 * Artwork behind an open top bar, melting into the page at the bottom and fading out over the first
 * half of the collapse. It is measured once at the full height and then only moves.
 */
@Composable
internal fun CollapsingCoverBackdrop(
    state: CollapsibleTopBarState,
    modifier: Modifier = Modifier,
    artwork: @Composable () -> Unit
) {
    val surface = MaterialTheme.colorScheme.surface
    val pageFade = remember(surface) {
        Brush.verticalGradient(
            listOf(surface.copy(alpha = 0f), surface.copy(alpha = 0.22f), surface.copy(alpha = 0.82f), surface)
        )
    }
    Layout(
        content = {
            Box(propagateMinConstraints = true) { artwork() }
            Box(Modifier.background(pageFade))
        },
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
    ) { measurables, constraints ->
        val fullSize = Constraints.fixed(constraints.maxWidth, state.maxHeightPx.roundToInt())
        val (cover, fade) = measurables.map { it.measure(fullSize) }
        val height = state.heightPx.roundToInt()
        layout(constraints.maxWidth, height) {
            cover.placeWithLayer(0, (height - cover.height) / 2) {
                alpha = 1f - state.solidAlpha
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            fade.placeWithLayer(0, height - fade.height) {
                // Nothing is left to cover, and the page itself has this color.
                alpha = if (state.solidAlpha < 1f) 1f else 0f
            }
        }
    }
}

/**
 * Tones a cover under the status bar toward the page, so that the clock and icons can be read on
 * any cover: they take the color that suits the page. Even for the whole height of the status bar,
 * because the clock sits at its bottom.
 */
@Composable
internal fun CoverStatusBarScrim(modifier: Modifier = Modifier) {
    val tone = if (LocalPixelPlayerDarkTheme.current) Color.Black.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.55f)
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val height = statusBarHeight + CoverStatusBarFade
    val brush = remember(tone, height) {
        Brush.verticalGradient(
            0f to tone,
            statusBarHeight / height to tone,
            1f to tone.copy(alpha = 0f)
        )
    }
    PixelPlayerStatusBarStyle(color = MaterialTheme.colorScheme.surface)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(brush)
    )
}

/**
 * The bar of an album or artist page. The hero's title docks into its title slot
 * ([DetailHeroFloatingLayer]), so its own title only shows where the hero's can't, and the subtitle
 * settles in under the docked title.
 */
@Composable
internal fun DetailTopBar(
    title: String,
    subtitle: String,
    state: CollapsibleTopBarState,
    dock: DetailHeroDock,
    onBackClick: () -> Unit,
    titleEndPadding: Dp,
    actions: @Composable RowScope.() -> Unit
) {
    val fillDistancePx = with(LocalDensity.current) { 24.dp.toPx() }
    // Keeps the z-index of the bar to itself, so that the hero after it stays above the bar.
    Box(Modifier.fillMaxWidth()) {
        CoverStatusBarScrim()
        CollapsibleCommonTopBar(
            title = title,
            state = state,
            onBackClick = onBackClick,
            subtitle = subtitle,
            expandedTitleStartPadding = 24.dp,
            collapsedTitleEndPadding = titleEndPadding,
            expandedTitleEndPadding = titleEndPadding,
            expandedTitleHeight = 112.dp,
            titleStyle = MaterialTheme.typography.headlineMedium.copy(
                fontFamily = RoundedSans,
                fontWeight = FontWeight.SemiBold,
                textGeometricTransform = TextGeometricTransform(scaleX = 1.08f)
            ),
            titleFontSizeRange = 30.sp to 18.sp,
            containerColor = MaterialTheme.colorScheme.surface,
            // Clear until something scrolls under the bar. The hero overlaps the artwork, so filling in
            // with the collapse would dim it in the middle of a gesture.
            containerAlpha = {
                val list = state.lazyListState
                val scrolledUnder = if (list.firstVisibleItemIndex > 0) {
                    1f
                } else {
                    (list.firstVisibleItemScrollOffset / fillDistancePx).coerceIn(0f, 1f)
                }
                maxOf(scrolledUnder, dock.barContainerAlpha) * state.solidAlpha
            },
            titleAlpha = { dock.barTitleAlpha },
            subtitleAlpha = { dock.barSubtitleAlpha },
            syncStatusBarWithContainer = false,
            marqueeCollapsedTitle = true,
            actions = actions
        )
    }
}
