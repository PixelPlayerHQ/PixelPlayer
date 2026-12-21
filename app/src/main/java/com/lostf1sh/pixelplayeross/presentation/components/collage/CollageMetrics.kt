package com.lostf1sh.pixelplayeross.presentation.components.collage

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Share of the Your Mix row the collage takes beside the mix header when Home shows a navigation
 * rail; the header takes the rest.
 */
internal const val HomeCollageWideWeight = 0.54f

/** Horizontal padding of the Your Mix row beside the navigation rail. */
internal val HomeCollageWideRowPadding: Dp = 8.dp

/** Width of the navigation rail that sits beside Home on wide windows. */
private val HomeNavigationRailWidth: Dp = 80.dp

/**
 * Narrowest window that shows the Your Mix header beside the collage. Narrower windows with a
 * rail (split screen, small tablets) stack them as phones do, so the header keeps room for its
 * title and shuffle button.
 */
private val HomeCollageSideBySideMinWindowWidth: Dp = 760.dp

/** Whether Home puts the Your Mix header beside the collage in a window [windowWidth] wide. */
internal fun homeCollageSideBySide(windowWidth: Dp, useNavigationRail: Boolean): Boolean =
    useNavigationRail && windowWidth >= HomeCollageSideBySideMinWindowWidth

/**
 * The height Home gives the collage. Shared with the settings preview so the preview is the
 * collage at Home's real proportions, not a lookalike.
 */
internal fun homeCollageHeight(sideBySide: Boolean): Dp =
    if (sideBySide) 290.dp else 400.dp

/** The padding Home puts around the collage. */
internal fun homeCollagePadding(sideBySide: Boolean): Dp =
    if (sideBySide) 12.dp else 14.dp

/** The width Home gives the collage in a window [windowWidth] wide. */
internal fun homeCollageWidth(windowWidth: Dp, useNavigationRail: Boolean): Dp {
    val contentWidth = if (useNavigationRail) windowWidth - HomeNavigationRailWidth else windowWidth
    return if (homeCollageSideBySide(windowWidth, useNavigationRail)) {
        (contentWidth - HomeCollageWideRowPadding * 2) * HomeCollageWideWeight
    } else {
        contentWidth
    }
}

/** Width of the window Home lays out in; Home and the settings preview both size from it. */
@Composable
internal fun homeWindowWidth(): Dp =
    with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
