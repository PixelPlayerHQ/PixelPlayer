package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import com.pixel.player.data.preferences.NavBarStyle
import com.pixel.player.presentation.components.MiniPlayerHeight

/** A collapsed card with no bar right below it, or with a floating one, is round all over. */
private val FreeCardCornerRadius = 32.dp

/** Bottom corners of a collapsed card that sits on the default bottom bar. */
private val CardOnBarCornerRadius = 10.dp

/**
 * How the player card looks at its current position. All of it changes on every frame of a drag or
 * animation, so read the providers only while laying out or drawing.
 */
internal data class SheetVisualState(
    val playerContentAreaHeightPxProvider: () -> Float,
    val overallSheetTopCornerRadiusProvider: () -> Dp,
    val playerContentActualBottomRadiusProvider: () -> Dp,
    val currentHorizontalPaddingStartPxProvider: () -> Float,
    val currentHorizontalPaddingEndPxProvider: () -> Float
)

/** Space beside the collapsed player card above a bottom bar. A full-width bar has none of its own to share. */
internal fun collapsedCardSidePadding(navBarStyle: String, sidePadding: Dp): Dp =
    if (navBarStyle == NavBarStyle.FULL_WIDTH) 14.dp else sidePadding

/** @param navBarVisibility 1 with the bottom bar in place, 0 with it gone or with a side rail. */
internal fun collapsedCardTopRadius(
    navBarStyle: String,
    navBarCornerRadius: Dp,
    navBarVisibility: Float
): Dp {
    val aboveBar = when (navBarStyle) {
        NavBarStyle.FULL_WIDTH, NavBarStyle.EXPRESSIVE -> FreeCardCornerRadius
        else -> navBarCornerRadius
    }
    return lerp(FreeCardCornerRadius, aboveBar, navBarVisibility)
}

/**
 * @param navBarVisibility 1 with the bottom bar in place, 0 with it gone or with a side rail.
 * @param swipeDismissProgress from 0 to 1 while the card is swiped away from the bar.
 */
internal fun collapsedCardBottomRadius(
    navBarStyle: String,
    navBarCornerRadius: Dp,
    navBarVisibility: Float,
    swipeDismissProgress: Float
): Dp {
    val aboveBar = when (navBarStyle) {
        NavBarStyle.DEFAULT -> lerp(CardOnBarCornerRadius, navBarCornerRadius, swipeDismissProgress)
        NavBarStyle.FULL_WIDTH, NavBarStyle.EXPRESSIVE -> FreeCardCornerRadius
        else -> navBarCornerRadius
    }
    return lerp(FreeCardCornerRadius, aboveBar, navBarVisibility)
}

/**
 * @param navBarVisibilityProvider see [collapsedCardTopRadius].
 * @param swipeDismissProgressProvider see [collapsedCardBottomRadius].
 */
@Composable
internal fun rememberSheetVisualState(
    playerContentExpansionFraction: Animatable<Float, AnimationVector1D>,
    containerHeight: Dp,
    collapsedPaddingStartProvider: () -> Dp,
    collapsedPaddingEndProvider: () -> Dp,
    navBarStyle: String,
    navBarCornerRadiusDp: Dp,
    navBarVisibilityProvider: () -> Float,
    swipeDismissProgressProvider: () -> Float
): SheetVisualState {
    val density = LocalDensity.current
    return remember(
        playerContentExpansionFraction,
        containerHeight,
        collapsedPaddingStartProvider,
        collapsedPaddingEndProvider,
        navBarStyle,
        navBarCornerRadiusDp,
        navBarVisibilityProvider,
        swipeDismissProgressProvider,
        density
    ) {
        val miniHeightPx = with(density) { MiniPlayerHeight.toPx() }
        val containerHeightPx = with(density) { containerHeight.toPx() }
        fun sidePaddingPx(collapsedPadding: Dp): Float {
            val collapsedPx = with(density) { collapsedPadding.toPx() }
            return lerp(collapsedPx, 0f, playerContentExpansionFraction.value)
        }
        SheetVisualState(
            playerContentAreaHeightPxProvider = {
                lerp(miniHeightPx, containerHeightPx, playerContentExpansionFraction.value)
            },
            overallSheetTopCornerRadiusProvider = {
                val collapsedRadius = collapsedCardTopRadius(
                    navBarStyle = navBarStyle,
                    navBarCornerRadius = navBarCornerRadiusDp,
                    navBarVisibility = navBarVisibilityProvider()
                )
                lerp(collapsedRadius, 0.dp, playerContentExpansionFraction.value)
            },
            playerContentActualBottomRadiusProvider = {
                val collapsedRadius = collapsedCardBottomRadius(
                    navBarStyle = navBarStyle,
                    navBarCornerRadius = navBarCornerRadiusDp,
                    navBarVisibility = navBarVisibilityProvider(),
                    swipeDismissProgress = swipeDismissProgressProvider()
                )
                lerp(collapsedRadius, 0.dp, playerContentExpansionFraction.value)
            },
            currentHorizontalPaddingStartPxProvider = { sidePaddingPx(collapsedPaddingStartProvider()) },
            currentHorizontalPaddingEndPxProvider = { sidePaddingPx(collapsedPaddingEndProvider()) }
        )
    }
}
