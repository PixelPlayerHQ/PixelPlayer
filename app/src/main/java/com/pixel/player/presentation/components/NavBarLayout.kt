package com.pixel.player.presentation.components

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.data.preferences.NavBarStyle

internal val ExpressiveNavBarHeight = 76.dp

/** Collapsed, the bar is as high as the mini player beside it. */
internal val ExpressiveNavBarDockedHeight = MiniPlayerHeight
internal val ExpressiveNavBarDockedWidth = 72.dp
internal val ExpressiveNavBarSideGap = 14.dp

/** The bar floats even where the system leaves no space below it. */
private val ExpressiveNavBarMinBottomGap = 12.dp

/** How far the mini player's start edge moves in to stand beside the collapsed bar. */
internal val ExpressiveNavBarMiniPlayerShift = ExpressiveNavBarDockedWidth + 8.dp

/** How far the mini player moves down from its place above the bar to the one beside it. */
internal val ExpressiveNavBarMiniPlayerDrop = ExpressiveNavBarHeight + MiniPlayerBottomSpacer

/** How far something right above the bar moves down when the bar collapses without a mini player. */
internal val ExpressiveNavBarDrop = ExpressiveNavBarHeight - ExpressiveNavBarDockedHeight

internal val NoNavBarDock: () -> Float = { 0f }

/**
 * What pages need to know about the bottom bar in front of them.
 *
 * @param dockProgress 1 with the expressive bar collapsed beside the mini player, 0 with it open,
 * hidden or replaced by the rail. A spring moves it, so it can pass both ends a little. Read it only
 * while laying out or drawing.
 */
@Immutable
internal data class NavBarLayout(
    val style: String = NavBarStyle.DEFAULT,
    val compactMode: Boolean = false,
    val isAlwaysCollapsed: Boolean = false,
    val hasMiniPlayer: Boolean = false,
    /** The bar shows the page blurred behind it. */
    val isTranslucent: Boolean = false,
    val dockProgress: () -> Float = NoNavBarDock
)

internal val LocalNavBarLayout = compositionLocalOf { NavBarLayout() }

/** Height of the open bar, without the space below it. */
internal fun resolveNavBarContentHeight(navBarStyle: String, compactMode: Boolean): Dp = when {
    navBarStyle == NavBarStyle.EXPRESSIVE -> ExpressiveNavBarHeight
    compactMode -> NavBarCompactContentHeight
    else -> NavBarContentHeight
}

/** Space between a floating bar and the bottom of the window. */
internal fun resolveNavBarBottomGap(navBarStyle: String, systemNavBarInset: Dp): Dp =
    if (navBarStyle == NavBarStyle.EXPRESSIVE) {
        maxOf(systemNavBarInset, ExpressiveNavBarMinBottomGap)
    } else {
        systemNavBarInset
    }

/**
 * What the bottom bar takes from the bottom of a page. Pages add [MiniPlayerHeight] themselves, so
 * a bar that is always collapsed takes only its gap once the mini player stands beside it.
 *
 * A bar that collapses on scrolling keeps its full height here. Following it would move the end of
 * the list that is being scrolled.
 */
internal fun resolveNavBarOccupiedHeight(
    layout: NavBarLayout,
    systemNavBarInset: Dp,
    useNavigationRail: Boolean
): Dp {
    if (useNavigationRail) return 0.dp
    val barHeight = when {
        layout.style != NavBarStyle.EXPRESSIVE || !layout.isAlwaysCollapsed ->
            resolveNavBarContentHeight(layout.style, layout.compactMode)
        layout.hasMiniPlayer -> 0.dp
        else -> ExpressiveNavBarDockedHeight
    }
    return barHeight + resolveNavBarBottomGap(layout.style, systemNavBarInset)
}

/**
 * How far a message placed above [occupiedHeight] has to move down to stay right above the bar and
 * the mini player.
 *
 * @param openHeight what the open bar occupies.
 * @param dockedDrop how far the message follows the collapsing bar.
 * @param navBarVisibility 1 with the bottom bar in place, 0 with it gone.
 */
internal fun resolveNavBarMessageDrop(
    occupiedHeight: Dp,
    openHeight: Dp,
    dockedDrop: Dp,
    dockProgress: Float,
    navBarVisibility: Float
): Dp = (occupiedHeight - openHeight) * navBarVisibility + dockedDrop * dockProgress

/**
 * Fits the fade at the bottom of the main tabs to the bar: it sinks with a collapsing one and lets
 * the page show through behind a translucent one.
 */
internal fun Modifier.mainScreenBottomGradientLayer(layout: NavBarLayout): Modifier =
    if (layout.style != NavBarStyle.EXPRESSIVE && !layout.isTranslucent) {
        this
    } else {
        graphicsLayer {
            translationY = (ExpressiveNavBarMiniPlayerDrop * layout.dockProgress()).toPx()
            if (layout.isTranslucent) {
                alpha = 0.5f
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
    }
