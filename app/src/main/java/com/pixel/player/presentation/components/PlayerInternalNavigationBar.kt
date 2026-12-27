package com.pixel.player.presentation.components

import com.pixel.player.presentation.navigation.navigateToTopLevelSafely

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.pixel.player.BottomNavItem
import com.pixel.player.data.preferences.NavBarStyle
import com.pixel.player.presentation.components.scoped.CustomNavigationBarItem
import com.pixel.player.presentation.navigation.Screen
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val NavBarContentHeight = 90.dp
internal val NavBarCompactContentHeight = 64.dp
private val MainScreenBottomGradientExtraHeight = MiniPlayerHeight + MiniPlayerBottomSpacer + 8.dp
internal val MaxNavigationBarBottomInset = 96.dp
internal val NavBarLabelMinFontSize = 9.sp

internal fun sanitizeNavigationBarBottomInset(systemNavBarInset: Dp): Dp {
    if (!systemNavBarInset.value.isFinite()) return 0.dp
    return systemNavBarInset.coerceIn(0.dp, MaxNavigationBarBottomInset)
}

internal fun calculatePlayerSheetCollapsedTargetY(
    containerHeightPx: Float,
    collapsedContentHeightPx: Float,
    bottomMarginPx: Float,
    bottomSpacerPx: Float
): Float {
    val safeContainerHeightPx = containerHeightPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeCollapsedContentHeightPx = collapsedContentHeightPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeBottomMarginPx = bottomMarginPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeBottomSpacerPx = bottomSpacerPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val maxTargetY = (safeContainerHeightPx - safeCollapsedContentHeightPx).coerceAtLeast(0f)

    return (safeContainerHeightPx - safeCollapsedContentHeightPx - safeBottomMarginPx - safeBottomSpacerPx)
        .coerceIn(0f, maxTargetY)
}

internal fun resolveMainScreenBottomGradientHeight(
    layout: NavBarLayout,
    useNavigationRail: Boolean = false
): Dp =
    if (useNavigationRail) {
        MiniPlayerHeight + MiniPlayerBottomSpacer + 24.dp
    } else {
        resolveNavBarContentHeight(layout.style, layout.compactMode) + MainScreenBottomGradientExtraHeight
    }

internal fun resolveNavBarSurfaceHeight(
    navBarStyle: String,
    systemNavBarInset: Dp,
    compactMode: Boolean
): Dp {
    val contentHeight = resolveNavBarContentHeight(navBarStyle, compactMode)
    return if (navBarStyle == NavBarStyle.FULL_WIDTH) {
        contentHeight + systemNavBarInset
    } else {
        contentHeight
    }
}

/** Opens the tab with the given route; a second quick tap on Search calls [onSearchIconDoubleTap]. */
@Composable
private fun rememberNavItemClickHandler(
    navController: NavHostController,
    currentRoute: String?,
    onSearchIconDoubleTap: () -> Unit
): (String) -> Unit {
    val latestCurrentRoute by rememberUpdatedState(currentRoute)
    val latestOnSearchIconDoubleTap by rememberUpdatedState(onSearchIconDoubleTap)
    val scope = rememberCoroutineScope()
    var lastSearchTapTimestamp by remember { mutableLongStateOf(0L) }
    return remember(navController, scope) {
        click@{ itemRoute ->
            if (latestCurrentRoute == null) {
                lastSearchTapTimestamp = 0L
                return@click
            }

            val isSearchTab = itemRoute == Screen.Search.route
            val isAlreadySelected = latestCurrentRoute == itemRoute

            if (isSearchTab) {
                val now = SystemClock.elapsedRealtime()
                val isDoubleTap = now - lastSearchTapTimestamp <= 350L
                lastSearchTapTimestamp = now

                if (!isAlreadySelected) {
                    if (!navController.navigateToTopLevelSafely(itemRoute)) {
                        lastSearchTapTimestamp = 0L
                        return@click
                    }
                }

                if (isDoubleTap) {
                    lastSearchTapTimestamp = 0L
                    if (isAlreadySelected) {
                        latestOnSearchIconDoubleTap()
                    } else {
                        scope.launch {
                            delay(160L)
                            latestOnSearchIconDoubleTap()
                        }
                    }
                }
            } else {
                lastSearchTapTimestamp = 0L
                if (!isAlreadySelected) navController.navigateToTopLevelSafely(itemRoute)
            }
        }
    }
}

@Composable
private fun PlayerInternalNavigationItemsRow(
    navController: NavHostController,
    navItems: ImmutableList<BottomNavItem>,
    currentRoute: String?,
    modifier: Modifier = Modifier,
    navBarStyle: String,
    compactMode: Boolean,
    bottomBarPadding: PaddingValues,
    onSearchIconDoubleTap: () -> Unit
) {
    val navBarInsetPadding = sanitizeNavigationBarBottomInset(
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    )
    val innerRowPadding = remember(navBarInsetPadding, bottomBarPadding) {
        DeferredPaddingValues {
            (navBarInsetPadding - bottomBarPadding.calculateBottomPadding()).coerceAtLeast(0.dp)
        }
    }
    val onItemClick = rememberNavItemClickHandler(navController, currentRoute, onSearchIconDoubleTap)

    val rowModifier = if (navBarStyle == NavBarStyle.FULL_WIDTH) {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(innerRowPadding)
    } else {
        modifier
            .padding(horizontal = 10.dp)
            .padding(innerRowPadding)
            .fillMaxWidth()
    }
    Row(
        modifier = rowModifier.selectableGroup(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        navItems.forEach { item ->
            val isSelected = currentRoute != null && currentRoute == item.screen.route
            val selectedColor = MaterialTheme.colorScheme.primary
            val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
            val indicatorColorFromTheme = MaterialTheme.colorScheme.secondaryContainer

            val iconPainterResId = if (isSelected && item.selectedIconResId != null && item.selectedIconResId != 0) {
                item.selectedIconResId
            } else {
                item.iconResId
            }
            // Keyed on the resolved text so a language change rebuilds the lambdas.
            val label = stringResource(item.labelResId)
            val iconLambda: @Composable () -> Unit = remember(iconPainterResId, label) {
                {
                    Icon(
                        painter = painterResource(id = iconPainterResId),
                        contentDescription = label
                    )
                }
            }
            val selectedIconLambda: @Composable () -> Unit = remember(iconPainterResId, label) {
                {
                    Icon(
                        painter = painterResource(id = iconPainterResId),
                        contentDescription = label
                    )
                }
            }
            val labelLambda: (@Composable () -> Unit)? = if (compactMode) {
                null
            } else {
                remember(label) {
                    // The bar's height leaves room for one line only.
                    { ButtonLabel(label, minFontSize = NavBarLabelMinFontSize) }
                }
            }
            val onClickLambda: () -> Unit = remember(item.screen.route, onItemClick) {
                { onItemClick(item.screen.route) }
            }
            CustomNavigationBarItem(
                modifier = Modifier.weight(1f),
                selected = isSelected,
                onClick = onClickLambda,
                enabled = currentRoute != null,
                compactMode = compactMode,
                icon = iconLambda,
                selectedIcon = selectedIconLambda,
                label = labelLambda,
                contentDescription = label,
                alwaysShowLabel = true,
                selectedIconColor = selectedColor,
                unselectedIconColor = unselectedColor,
                selectedTextColor = selectedColor,
                unselectedTextColor = unselectedColor,
                indicatorColor = indicatorColorFromTheme
            )
        }
    }
}

/** The expressive style keeps its last tab selected while a page without a tab covers it. */
@Composable
private fun PlayerExpressiveNavigationItems(
    navController: NavHostController,
    navItems: ImmutableList<BottomNavItem>,
    currentRoute: String?,
    dock: NavBarDock,
    openWidth: Dp,
    onSearchIconDoubleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val onItemClick = rememberNavItemClickHandler(navController, currentRoute, onSearchIconDoubleTap)
    val lastSelected = remember { intArrayOf(-1) }
    val currentIndex = navItems.indexOfFirst { it.screen.route == currentRoute }
    if (currentIndex >= 0) lastSelected[0] = currentIndex
    ExpressiveNavigationItems(
        navItems = navItems,
        selectedIndex = lastSelected[0],
        dock = dock,
        openWidth = openWidth,
        onItemClick = { index ->
            dock.collapse.onTabPicked()
            onItemClick(navItems[index].screen.route)
        },
        enabled = currentRoute != null,
        modifier = modifier
    )
}

/**
 * @param dock moves the expressive style between open and collapsed.
 * @param openWidth width of the open bar, used by the expressive style.
 */
@Composable
internal fun PlayerInternalNavigationBar(
    navController: NavHostController,
    navItems: ImmutableList<BottomNavItem>,
    currentRoute: String?,
    modifier: Modifier = Modifier,
    navBarStyle: String,
    compactMode: Boolean,
    bottomBarPadding: PaddingValues,
    dock: NavBarDock,
    openWidth: Dp,
    onSearchIconDoubleTap: () -> Unit = {}
) {
    if (navBarStyle == NavBarStyle.EXPRESSIVE) {
        PlayerExpressiveNavigationItems(
            navController = navController,
            navItems = navItems,
            currentRoute = currentRoute,
            dock = dock,
            openWidth = openWidth,
            onSearchIconDoubleTap = onSearchIconDoubleTap,
            modifier = modifier
        )
        return
    }
    PlayerInternalNavigationItemsRow(
        navController = navController,
        navItems = navItems,
        currentRoute = currentRoute,
        navBarStyle = navBarStyle,
        compactMode = compactMode,
        bottomBarPadding = bottomBarPadding,
        onSearchIconDoubleTap = onSearchIconDoubleTap,
        modifier = modifier
    )
}
