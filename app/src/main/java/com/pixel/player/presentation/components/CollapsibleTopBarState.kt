package com.pixel.player.presentation.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

/**
 * Whether a bar that was left at [collapseFraction] comes to rest collapsed. It can only be open
 * while its list is at the start; there it opens past the halfway point, or when it was [pulledOpen].
 */
internal fun restsCollapsed(collapseFraction: Float, isListAtStart: Boolean, pulledOpen: Boolean): Boolean =
    !(isListAtStart && (pulledOpen || collapseFraction < 0.5f))

private val LazyListState.isAtStart: Boolean
    get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

/**
 * A top bar that collapses before its list scrolls and opens again once the list is back at the
 * start. Between gestures it is either open or collapsed.
 *
 * [collapseFraction] and [heightPx] change on every frame of a scroll. Read them in a layout, layer
 * or draw lambda, never while composing.
 */
@Stable
class CollapsibleTopBarState internal constructor(
    internal val lazyListState: LazyListState,
    startsCollapsed: Boolean = false,
    private val opensWhenPulled: Boolean = false
) {
    /** 0 at the full height, 1 once collapsed. */
    var collapseFraction by mutableFloatStateOf(
        // The list may have been restored further down, where the bar is always collapsed.
        if (startsCollapsed || !Snapshot.withoutReadObservation { lazyListState.isAtStart }) 1f else 0f
    )
        private set

    internal var minHeightPx by mutableFloatStateOf(0f)
        private set
    internal var maxHeightPx by mutableFloatStateOf(1f)
        private set
    private var density by mutableFloatStateOf(1f)
    private var lastScrollPulledDown = false

    val heightPx: Float get() = minHeightPx + (maxHeightPx - minHeightPx) * (1f - collapseFraction)

    /** The room the bar takes at the top of the screen. */
    val padding: PaddingValues = DeferredPaddingValues(top = { (heightPx / density).dp })

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            Offset(0f, consumeScroll(available.y))
    }

    private val restsCollapsed: Boolean
        get() = restsCollapsed(collapseFraction, lazyListState.isAtStart, opensWhenPulled && lastScrollPulledDown)

    internal fun updateHeights(minHeight: Dp, maxHeight: Dp, density: Density) = with(density) {
        minHeightPx = minHeight.toPx()
        // The status bar can outgrow the open bar, and the range must not be empty.
        maxHeightPx = maxOf(maxHeight.toPx(), minHeightPx + 1f)
        this@CollapsibleTopBarState.density = this.density
    }

    /** Takes the bar's share of a scroll by [deltaPx] and returns it. */
    private fun consumeScroll(deltaPx: Float): Float {
        if (deltaPx == 0f) return 0f
        lastScrollPulledDown = deltaPx > 0f
        if (deltaPx > 0f && !lazyListState.isAtStart) return 0f

        val range = maxHeightPx - minHeightPx
        val previous = collapseFraction
        val unbounded = previous - deltaPx / range
        collapseFraction = unbounded.coerceIn(0f, 1f)
        return if (collapseFraction == unbounded) deltaPx else (previous - collapseFraction) * range
    }

    /** Opens or collapses the bar whenever a scroll ends or the list jumps. */
    internal suspend fun settleAfterScrolls() {
        snapshotFlow { if (lazyListState.isScrollInProgress) null else lazyListState.isAtStart }
            .collectLatest { isAtStart -> if (isAtStart != null) settle() }
    }

    private suspend fun settle() {
        val target = if (restsCollapsed) 1f else 0f
        // A pull that ended further down must not open the bar when the list later jumps to its start.
        if (!lazyListState.isAtStart) lastScrollPulledDown = false
        if (collapseFraction == target) return
        animate(
            initialValue = collapseFraction,
            targetValue = target,
            animationSpec = spring(
                stiffness = Spring.StiffnessMedium,
                visibilityThreshold = 0.5f / (maxHeightPx - minHeightPx)
            )
        ) { value, _ ->
            // A new scroll may start before this animation is cancelled for it.
            if (!lazyListState.isScrollInProgress) collapseFraction = value.coerceIn(0f, 1f)
        }
    }

    internal companion object {
        fun saver(lazyListState: LazyListState, opensWhenPulled: Boolean): Saver<CollapsibleTopBarState, Boolean> =
            Saver(
                save = { it.restsCollapsed },
                restore = { CollapsibleTopBarState(lazyListState, startsCollapsed = it, opensWhenPulled) }
            )
    }
}

/**
 * Remembers the bar above [lazyListState]. Whether it is collapsed is saved next to the list's
 * scroll position, so going back to a screen shows both as they were.
 *
 * @param opensWhenPulled opens the bar after any pull at the start of the list, however short.
 */
@Composable
fun rememberCollapsibleTopBarState(
    lazyListState: LazyListState,
    minHeight: Dp,
    maxHeight: Dp,
    opensWhenPulled: Boolean = false
): CollapsibleTopBarState {
    val saver = remember(lazyListState, opensWhenPulled) {
        CollapsibleTopBarState.saver(lazyListState, opensWhenPulled)
    }
    val state = rememberSaveable(lazyListState, saver = saver) {
        CollapsibleTopBarState(lazyListState, opensWhenPulled = opensWhenPulled)
    }
    state.updateHeights(minHeight, maxHeight, LocalDensity.current)
    LaunchedEffect(state) { state.settleAfterScrolls() }
    return state
}

/**
 * For a box that covers the rows of [listState]: a tap on an empty part of it no longer reaches the
 * row behind it, while a drag still scrolls the list. Put it before the content of the box and never
 * around it: a moving list takes the next press, which buttons inside would then miss.
 */
@Composable
internal fun BoxScope.ScrollsListBehind(listState: LazyListState) {
    Box(
        Modifier
            .matchParentSize()
            .scrollable(state = listState, orientation = Orientation.Vertical, reverseDirection = true)
    )
}

/**
 * As high as [state] asks for. The content is always measured at the full height, so collapsing
 * the bar measures none of it again.
 */
internal fun Modifier.collapsibleTopBarHeight(state: CollapsibleTopBarState): Modifier =
    layout { measurable, constraints ->
        val fullHeight = state.maxHeightPx.roundToInt()
        val placeable = measurable.measure(constraints.copy(minHeight = fullHeight, maxHeight = fullHeight))
        layout(placeable.width, state.heightPx.roundToInt()) { placeable.place(0, 0) }
    }
