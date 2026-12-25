package com.pixel.player.presentation.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventTransitionState

/** Clock of a transition whose screens have no recorded role. */
internal const val SCREEN_TRANSITION_DURATION = 450

/** Forward navigation: the incoming screen slides in from the right on a short clock. */
internal const val SCREEN_OPEN_DURATION = 280

/** Back commit: the expressive springs need room to settle, and a quick release must not feel clipped. */
internal const val SCREEN_BACK_DURATION = 520

/** Share of the back transition the finger can seek; the rest is always left for the commit. */
internal const val BACK_GESTURE_SHARE = .4f

/** More back transitions than anyone can overlap; keeps [ScreenMotion] from collecting old ids. */
private const val MaxInterruptedDismissals = 4

internal val LocalScreenMotion = staticCompositionLocalOf<ScreenMotion?> { null }

/**
 * Per-host transition metadata. NavHost owns seeking and disposal; ScreenWrapper draws the
 * surface motion. Both callbacks record the same segment before its content is composed.
 * Entry and direction changes notify the wrappers so their animation specs update even if the
 * host's callbacks run after the first composition. Progress remains the seekable child
 * transition's state, read in graphicsLayer rather than subscribed to here per frame.
 */
internal class ScreenMotion(
    val swipeEdge: BackSwipeEdge = BackSwipeEdge(),
    /** How much of the transition the back gesture itself seeks; 1 for hosts without [NavHostBackBridge]. */
    val gestureShare: Float = 1f,
    private val backSwipeDirection: () -> Int = swipeEdge::direction
) {
    private var fromId: String? by mutableStateOf(null)
    private var toId: String? by mutableStateOf(null)
    private var popping by mutableStateOf(false)
    /** Screens whose dismissal the next transition overtook. They are still drawn and must keep leaving. */
    private var interruptedDismissals by mutableStateOf(emptyList<String>())
    var swipeDirection: Int = 1
        private set

    /** Animations are off system-wide: surfaces cross-fade in place instead of moving. */
    var reducedMotion by mutableStateOf(false)

    fun role(entryId: String?): ScreenMotionRole? = when (entryId) {
        null -> null
        fromId -> if (popping) ScreenMotionRole.Dismiss else ScreenMotionRole.Recede
        toId -> if (popping) ScreenMotionRole.Return else ScreenMotionRole.Reveal
        in interruptedDismissals -> ScreenMotionRole.Dismiss
        else -> null
    }

    fun durationMillis(entryId: String?): Int = when (role(entryId)) {
        ScreenMotionRole.Reveal, ScreenMotionRole.Recede -> SCREEN_OPEN_DURATION
        ScreenMotionRole.Dismiss, ScreenMotionRole.Return -> SCREEN_BACK_DURATION
        null -> SCREEN_TRANSITION_DURATION
    }

    private fun record(from: String, to: String, isPop: Boolean) {
        val dismissed = fromId
        val leaving = if (popping && dismissed != null && from == toId) {
            interruptedDismissals + dismissed
        } else {
            interruptedDismissals
        }
        interruptedDismissals = leaving.filter { it != from && it != to }.takeLast(MaxInterruptedDismissals)
        fromId = from
        toId = to
        popping = isPop
        swipeDirection = if (isPop) backSwipeDirection() else 1
        if (!isPop) swipeEdge.resetDrag()
    }

    // Keep the host's own layer opaque. A no-op fade supplies a seekable clock; the wrapper
    // applies the surface transform and alpha together, without a second slide/scale layer.
    fun enter(from: String, to: String, isPop: Boolean): EnterTransition {
        record(from, to, isPop)
        return fadeIn(initialAlpha = 1f, animationSpec = tween(durationMillis(to), easing = LinearEasing))
    }

    fun exit(from: String, to: String, isPop: Boolean): ExitTransition {
        record(from, to, isPop)
        return fadeOut(targetAlpha = 1f, animationSpec = tween(durationMillis(from), easing = LinearEasing))
    }
}

internal enum class ScreenMotionRole { Reveal, Recede, Return, Dismiss }

/** Which edge the current (or last) back swipe started from, and how far it moved vertically. */
internal class BackSwipeEdge {
    private var dispatcher: NavigationEventDispatcher? = null
    private var latched = 1
    private var latchedAtNanos = 0L

    /**
     * How far the finger has moved vertically since the current (or last) swipe began, in px.
     * Deliberately not reset when the gesture ends: the commit animation continues from this value
     * and decays it itself, and the next gesture starts again from zero.
     */
    var dragY by mutableFloatStateOf(0f)
        private set

    /** A new forward navigation starts clean, whatever the last back swipe left behind. */
    fun resetDrag() {
        dragY = 0f
    }

    /** Keeps the last swipe side fresh through a long drag, so the commit animation keeps its side. */
    suspend fun track(target: NavigationEventDispatcher) {
        dispatcher = target
        try {
            var originY = 0f
            var active = false
            target.transitionState.collect { state ->
                record(state)
                val event = (state as? NavigationEventTransitionState.InProgress)?.latestEvent
                if (event == null) {
                    active = false
                } else if (event.touchY.isFinite()) {
                    if (!active) originY = event.touchY
                    active = true
                    dragY = event.touchY - originY
                }
            }
        } finally {
            if (dispatcher === target) dispatcher = null
        }
    }

    /** +1 moves the popping screen to the right, -1 to the left. */
    fun direction(): Int {
        val state = dispatcher?.transitionState?.value
        if (state != null && record(state)) return latched
        return if (System.nanoTime() - latchedAtNanos < LATCH_NANOS) latched else 1
    }

    private fun record(state: NavigationEventTransitionState): Boolean {
        val event = (state as? NavigationEventTransitionState.InProgress)?.latestEvent ?: return false
        latched = if (event.swipeEdge == NavigationEvent.EDGE_RIGHT) -1 else 1
        latchedAtNanos = System.nanoTime()
        return true
    }

    private companion object {
        const val LATCH_NANOS = 1_500_000_000L
    }
}
