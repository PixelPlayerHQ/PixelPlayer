package com.pixel.player.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavOptionsBuilder

private fun NavController.isReadyForNavigation(): Boolean {
    return runCatching {
        currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
    }.getOrDefault(false)
}

fun NavController.navigateSafely(route: String): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = true
    }
    return true
}

fun NavController.navigateSafely(
    route: String,
    builder: NavOptionsBuilder.() -> Unit
): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = true
        builder()
    }
    return true
}

fun NavController.navigateSafelyReplacing(
    route: String,
    patternToPop: String,
    builder: NavOptionsBuilder.() -> Unit = {}
): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = false
        popUpTo(patternToPop) {
            inclusive = true
        }
        builder()
    }
    return true
}

/**
 * Goes back from [entry] on a button tap. A screen stays tappable while it slides away, so a
 * second tap must not close the one behind it as well. When nothing is behind [entry], [onRoot]
 * runs instead: popping the start destination would leave the NavHost empty.
 */
fun NavController.popBackStackFrom(entry: NavBackStackEntry, onRoot: () -> Unit = {}) {
    if (currentBackStackEntry?.id != entry.id) return
    if (previousBackStackEntry != null) popBackStack() else onRoot()
}

/** The action of a back button on the destination this is called from; see [popBackStackFrom]. */
@Composable
fun rememberBackAction(navController: NavController, onRoot: () -> Unit = {}): () -> Unit {
    val entry = LocalLifecycleOwner.current as? NavBackStackEntry
    val currentOnRoot by rememberUpdatedState(onRoot)
    return remember(navController, entry) {
        {
            if (entry != null) navController.popBackStackFrom(entry) { currentOnRoot() }
        }
    }
}

fun NavController.navigateToTopLevelSafely(route: String): Boolean {
    val startDestinationId = runCatching { graph.startDestinationId }.getOrNull() ?: return false
    navigate(route) {
        popUpTo(startDestinationId) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
    return true
}
