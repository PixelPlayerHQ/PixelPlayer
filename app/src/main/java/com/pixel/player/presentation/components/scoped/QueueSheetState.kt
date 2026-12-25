package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first

@Stable
internal data class QueueSheetState(
    val showQueueSheet: Boolean,
    val allowQueueSheetInteraction: Boolean,
    val queueSheetOffset: Animatable<Float, AnimationVector1D>,
    val queueHiddenOffsetPx: Float,
    val queueSheetController: QueueSheetController
)

/**
 * The sheet fills its container, so [containerHeightPx] is also how far down it is while hidden.
 *
 * [isTwoPane] turns the sheet off: the queue then has a pane of its own beside the player.
 */
@Composable
internal fun rememberQueueSheetState(
    scope: CoroutineScope,
    containerHeightPx: Float,
    density: Density,
    showPlayerContentArea: Boolean,
    currentSheetContentState: PlayerSheetState,
    isTwoPane: Boolean
): QueueSheetState {
    var showQueueSheet by remember { mutableStateOf(false) }
    val allowQueueSheetInteraction = showPlayerContentArea &&
        currentSheetContentState == PlayerSheetState.EXPANDED &&
        !isTwoPane
    // One offset and one controller for every height: a resized window keeps an open queue open,
    // and nothing is left behind that could still show or hide the sheet.
    val queueSheetOffset = remember { Animatable(containerHeightPx) }
    val queueDragThresholdPx = with(density) {
        (containerHeightPx * 0.05f).coerceIn(14.dp.toPx(), 56.dp.toPx())
    }
    val queueMinFlingTravelPx = with(density) { 12.dp.toPx() }

    val queueHiddenOffsetPxState = rememberUpdatedState(containerHeightPx)
    val allowQueueSheetInteractionState = rememberUpdatedState(allowQueueSheetInteraction)
    val queueMinFlingTravelPxState = rememberUpdatedState(queueMinFlingTravelPx)
    val queueDragThresholdPxState = rememberUpdatedState(queueDragThresholdPx)
    val showQueueSheetState = rememberUpdatedState(showQueueSheet)
    val queueSheetController = remember(scope) {
        QueueSheetController(
            scope = scope,
            queueSheetOffset = queueSheetOffset,
            hiddenOffsetProvider = { queueHiddenOffsetPxState.value },
            allowInteractionProvider = { allowQueueSheetInteractionState.value },
            minFlingTravelPxProvider = { queueMinFlingTravelPxState.value },
            dragThresholdPxProvider = { queueDragThresholdPxState.value },
            showQueueSheetProvider = { showQueueSheetState.value },
            onShowQueueSheetChange = { showQueueSheet = it }
        )
    }

    return QueueSheetState(
        showQueueSheet = showQueueSheet,
        allowQueueSheetInteraction = allowQueueSheetInteraction,
        queueSheetOffset = queueSheetOffset,
        queueHiddenOffsetPx = containerHeightPx,
        queueSheetController = queueSheetController
    )
}

/**
 * Whether the closed queue sheet stays composed, so that it opens at once. Composing or dropping
 * it takes a few frames, so neither happens while the player moves: it comes once the player rests
 * open, and goes once the player is fully closed.
 */
@Composable
internal fun rememberKeepQueueSheetWarm(
    canOpenQueue: Boolean,
    isDragging: Boolean,
    expansionFraction: Animatable<Float, AnimationVector1D>
): Boolean {
    var keepWarm by remember { mutableStateOf(false) }
    LaunchedEffect(canOpenQueue, isDragging) {
        if (!canOpenQueue) {
            snapshotFlow { expansionFraction.value }.first { it <= 0f }
            keepWarm = false
        } else if (!isDragging) {
            snapshotFlow { expansionFraction.value >= 1f && !expansionFraction.isRunning }.first { it }
            keepWarm = true
        }
    }
    return keepWarm
}
