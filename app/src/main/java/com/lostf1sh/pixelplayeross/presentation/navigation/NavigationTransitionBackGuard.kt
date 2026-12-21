package com.lostf1sh.pixelplayeross.presentation.navigation

import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.MainThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController

/**
 * Consumes back while the current destination is still settling into place, so a rapid second
 * gesture can't interrupt the transition or pop an additional screen.
 *
 * Register after NavHost so a settling transition consumes back before the host can seek again.
 */
@Composable
internal fun NavigationTransitionBackGuard(navController: NavController) {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return
    val owner = LocalLifecycleOwner.current
    DisposableEffect(navController, dispatcher, owner) {
        val guard = TransitionBackGuard()
        val listener = NavController.OnDestinationChangedListener { controller, _, _ ->
            guard.observe(controller.currentBackStackEntry?.lifecycle)
        }
        // The dispatcher keeps an in-progress gesture with the handler that started it.
        dispatcher.addCallback(owner, guard.callback)
        navController.addOnDestinationChangedListener(listener)
        onDispose {
            navController.removeOnDestinationChangedListener(listener)
            guard.dispose()
        }
    }
}

/**
 * Enables [callback] while the observed destination is visible but not yet resumed, i.e. while
 * its enter or pop transition runs. Lifecycle changes update it synchronously, so consecutive
 * back events before the next composition frame are covered too.
 */
@MainThread
internal class TransitionBackGuard {
    val callback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = Unit
    }

    private var observed: Lifecycle? = null
    private val observer = LifecycleEventObserver { _, _ -> updateEnabled() }

    fun observe(lifecycle: Lifecycle?) {
        observed?.removeObserver(observer)
        observed = lifecycle
        lifecycle?.addObserver(observer)
        updateEnabled()
    }

    fun dispose() {
        observed?.removeObserver(observer)
        observed = null
        callback.remove()
    }

    private fun updateEnabled() {
        val state = observed?.currentState
        callback.isEnabled = state != null &&
            state.isAtLeast(Lifecycle.State.STARTED) &&
            state != Lifecycle.State.RESUMED
    }
}
