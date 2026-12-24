package com.pixel.player

import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The screen a shortcut, tile or notification asked for, until the NavHost has opened it. Setup can
 * come first and take the user out of the app, and a restored activity does not act on its intent
 * again, so the route is saved with the activity.
 */
internal class PendingRoute {
    private val _route = MutableStateFlow<String?>(null)
    val route: StateFlow<String?> = _route.asStateFlow()

    fun request(route: String) {
        _route.value = route
    }

    /** Leaves a route that was requested after [route] in place. */
    fun clear(route: String) {
        _route.compareAndSet(route, null)
    }

    fun saveTo(state: Bundle) {
        state.putString(KEY, _route.value)
    }

    fun restoreFrom(state: Bundle?) {
        _route.value = state?.getString(KEY)
    }

    private companion object {
        const val KEY = "pending_route"
    }
}
