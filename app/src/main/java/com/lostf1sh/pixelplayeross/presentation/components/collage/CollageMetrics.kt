package com.lostf1sh.pixelplayeross.presentation.components.collage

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
 * The height Home gives the collage. Shared with the settings preview so the preview is the
 * collage at Home's real proportions, not a lookalike.
 */
internal fun homeCollageHeight(useNavigationRail: Boolean): Dp =
    if (useNavigationRail) 290.dp else 400.dp

/** The padding Home puts around the collage. */
internal fun homeCollagePadding(useNavigationRail: Boolean): Dp =
    if (useNavigationRail) 12.dp else 14.dp

/** The width Home gives the collage in a window [windowWidth] wide. */
internal fun homeCollageWidth(windowWidth: Dp, useNavigationRail: Boolean): Dp =
    if (useNavigationRail) {
        (windowWidth - HomeNavigationRailWidth - HomeCollageWideRowPadding * 2) * HomeCollageWideWeight
    } else {
        windowWidth
    }
