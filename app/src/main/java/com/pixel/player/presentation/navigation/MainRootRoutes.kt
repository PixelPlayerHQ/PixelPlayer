package com.pixel.player.presentation.navigation

internal fun isMainRootRoute(route: String?): Boolean = when (route) {
    Screen.Videos.route,
    Screen.Library.route,
    Screen.Search.route,
    Screen.More.route -> true
    else -> false
}

internal fun mainRootRouteIndex(route: String?): Int? = when (route) {
    Screen.Videos.route -> 0
    Screen.Library.route -> 1
    Screen.Search.route -> 2
    Screen.More.route -> 3
    else -> null
}

/**
 * The side the next main tab enters from: 1 for the right, -1 for the left. Null unless both
 * routes are different main tabs. The tabs follow the reading direction.
 */
internal fun mainRootEntrySide(fromRoute: String?, toRoute: String?, isRtl: Boolean): Int? {
    val from = mainRootRouteIndex(fromRoute) ?: return null
    val to = mainRootRouteIndex(toRoute) ?: return null
    if (from == to) return null
    return if ((to > from) != isRtl) 1 else -1
}
