package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Pure collapse math, characterized from the per-screen copies this replaced. */
internal fun collapsibleTopBarFraction(heightPx: Float, minHeightPx: Float, maxHeightPx: Float): Float {
    val range = maxHeightPx - minHeightPx
    if (range <= 0f) return 1f
    return 1f - ((heightPx - minHeightPx) / range).coerceIn(0f, 1f)
}

internal fun collapsibleTopBarConsumed(
    previousHeightPx: Float,
    deltaPx: Float,
    minHeightPx: Float,
    maxHeightPx: Float
): Pair<Float, Float> {
    val effectiveMax = maxOf(maxHeightPx, minHeightPx)
    val newHeight = (previousHeightPx + deltaPx).coerceIn(minHeightPx, effectiveMax)
    return newHeight to (newHeight - previousHeightPx)
}

internal fun collapsibleTopBarSnapTarget(
    heightPx: Float,
    minHeightPx: Float,
    maxHeightPx: Float,
    canExpand: Boolean
): Float {
    val effectiveMax = maxOf(maxHeightPx, minHeightPx)
    val shouldExpand = heightPx > (minHeightPx + effectiveMax) / 2
    return if (shouldExpand && canExpand) effectiveMax else minHeightPx
}

@Stable
class CollapsibleTopBarState internal constructor(
    private val heightAnimatable: Animatable<Float, *>,
    val minHeightPx: Float,
    val maxHeightPx: Float,
    val nestedScrollConnection: NestedScrollConnection
) {
    val heightPx: Float get() = heightAnimatable.value

    val collapseFractionState: State<Float> = derivedStateOf {
        collapsibleTopBarFraction(heightAnimatable.value, minHeightPx, maxHeightPx)
    }
    val collapseFraction: Float get() = collapseFractionState.value
}

/**
 * Shared collapsible top-bar state: height animation, collapse fraction and the
 * nested-scroll connection that drives them, plus snap-to-expanded/collapsed when
 * scrolling stops. Previously copied into each settings/detail screen, where a
 * LaunchedEffect copied the height into a separate fraction state every frame.
 * Here the fraction is derived, so readers recompose only when it actually changes.
 */
@Composable
fun rememberCollapsibleTopBarState(
    lazyListState: LazyListState,
    minHeight: Dp,
    maxHeight: Dp
): CollapsibleTopBarState {
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val minHeightPx = with(density) { minHeight.toPx() }
    val effectiveMaxHeightPx = maxOf(with(density) { maxHeight.toPx() }, minHeightPx + 1f)

    val topBarHeight = remember { Animatable(effectiveMaxHeightPx) }

    // A hidden status bar shrinks minHeightPx; pull the bar back into range when it returns.
    LaunchedEffect(minHeightPx, effectiveMaxHeightPx) {
        val clamped = topBarHeight.value.coerceIn(minHeightPx, effectiveMaxHeightPx)
        if (clamped != topBarHeight.value) topBarHeight.snapTo(clamped)
    }

    val nestedScrollConnection = remember(lazyListState, minHeightPx, effectiveMaxHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                val isScrollingDown = delta < 0

                if (!isScrollingDown && (lazyListState.firstVisibleItemIndex > 0 || lazyListState.firstVisibleItemScrollOffset > 0)) {
                    return Offset.Zero
                }

                val (newHeight, consumed) = collapsibleTopBarConsumed(
                    topBarHeight.value, delta, minHeightPx, effectiveMaxHeightPx
                )

                if (consumed.roundToInt() != 0) {
                    coroutineScope.launch {
                        topBarHeight.snapTo(newHeight)
                    }
                }

                val canConsumeScroll = !(isScrollingDown && newHeight == minHeightPx)
                return if (canConsumeScroll) Offset(0f, consumed) else Offset.Zero
            }
        }
    }

    LaunchedEffect(lazyListState, lazyListState.isScrollInProgress, minHeightPx, effectiveMaxHeightPx) {
        if (!lazyListState.isScrollInProgress) {
            val canExpand = lazyListState.firstVisibleItemIndex == 0 && lazyListState.firstVisibleItemScrollOffset == 0
            val targetValue = collapsibleTopBarSnapTarget(
                topBarHeight.value, minHeightPx, effectiveMaxHeightPx, canExpand
            )
            if (topBarHeight.value != targetValue) {
                topBarHeight.animateTo(targetValue, spring(stiffness = Spring.StiffnessMedium))
            }
        }
    }

    return remember(topBarHeight, minHeightPx, effectiveMaxHeightPx, nestedScrollConnection) {
        CollapsibleTopBarState(topBarHeight, minHeightPx, effectiveMaxHeightPx, nestedScrollConnection)
    }
}
