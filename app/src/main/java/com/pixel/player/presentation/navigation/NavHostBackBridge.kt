package com.pixel.player.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.HostDefaultKey
import androidx.compose.runtime.HostDefaultProvider
import androidx.compose.runtime.LocalHostDefaultProvider
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationEventDispatcherOwnerHostDefaultKey

/** The host defaults outside NavHost, which destinations return to; see [rememberNavHostBackBridge]. */
internal val LocalScreenHostDefaults = staticCompositionLocalOf<HostDefaultProvider?> { null }

/**
 * Locals for NavHost's place that hand it only the first [gestureShare] of its transition while
 * the finger drags. NavHost plays whatever is left of the transition after a commit, so without
 * the cap a long swipe leaves no time for the screen to leave.
 *
 * They replace the host's default dispatcher, not [LocalNavigationEventDispatcherOwner] itself:
 * a value provided there would also win inside dialogs and sheets, whose windows have their own
 * dispatcher, and back would stop closing them.
 */
@Composable
internal fun rememberNavHostBackBridge(gestureShare: Float): Array<ProvidedValue<*>> {
    val outer = LocalNavigationEventDispatcherOwner.current ?: return emptyArray()
    val hostDefaults = LocalHostDefaultProvider.current
    val bridge = remember(gestureShare) { BackBridge(gestureShare) }
    // Registered where NavHost would register itself: below every handler of its destinations.
    DisposableEffect(outer, bridge) {
        outer.navigationEventDispatcher.addHandler(bridge.handler)
        onDispose { bridge.handler.remove() }
    }
    return remember(hostDefaults, bridge) {
        arrayOf(
            LocalScreenHostDefaults provides hostDefaults,
            LocalHostDefaultProvider provides BridgedHostDefaults(hostDefaults, bridge)
        )
    }
}

private class BridgedHostDefaults(
    private val host: HostDefaultProvider,
    private val bridge: BackBridge
) : HostDefaultProvider {
    @Suppress("UNCHECKED_CAST")
    override fun <T> getHostDefault(key: HostDefaultKey<T>): T =
        if (key == NavigationEventDispatcherOwnerHostDefaultKey) bridge as T else host.getHostDefault(key)
}

internal class BackBridge(private val gestureShare: Float) : NavigationEventDispatcherOwner {
    // Declared before the dispatcher: adding the input calls back into the handler right away.
    val handler = object : NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, isBackEnabled = false) {
        override fun onBackStarted(event: NavigationEvent) = input.started(event.scaled())
        override fun onBackProgressed(event: NavigationEvent) = input.progressed(event.scaled())
        override fun onBackCompleted() = input.completed()
        override fun onBackCancelled() = input.cancelled()
    }
    private val input = Input()

    override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(input) }

    private fun NavigationEvent.scaled() =
        NavigationEvent(swipeEdge, progress * gestureShare, touchX, touchY, frameTimeMillis)

    private inner class Input : NavigationEventInput() {
        override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
            handler.isBackEnabled = hasEnabledHandlers
        }

        fun started(event: NavigationEvent) = dispatchOnBackStarted(event)
        fun progressed(event: NavigationEvent) = dispatchOnBackProgressed(event)
        fun completed() = dispatchOnBackCompleted()
        fun cancelled() = dispatchOnBackCancelled()
    }
}
