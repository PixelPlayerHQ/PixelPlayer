package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/**
 * Controls queue sheet visibility, drag and snapping decisions.
 * Behavior mirrors the previous inline logic in UnifiedPlayerSheet.
 */
@Stable
internal class QueueSheetController(
    private val scope: CoroutineScope,
    private val queueSheetOffset: Animatable<Float, AnimationVector1D>,
    private val hiddenOffsetProvider: () -> Float,
    private val allowInteractionProvider: () -> Boolean,
    private val minFlingTravelPxProvider: () -> Float,
    private val dragThresholdPxProvider: () -> Float,
    private val showQueueSheetProvider: () -> Boolean,
    private val onShowQueueSheetChange: (Boolean) -> Unit
) {
    private var dragOffsetCache: Float? = null
    private var pendingDragTarget: Float? = null
    private var dragSnapJob: Job? = null
    private var animationJob: Job? = null

    // Bumped by every animation request and drag start, so a superseded animation's
    // cleanup cannot overwrite the visibility chosen by the newer operation.
    private var operationToken = 0

    /** The operation whose animation is moving the sheet, if one is. */
    private var animatingToken: Int? = null

    private fun nextOperationToken(): Int {
        operationToken += 1
        return operationToken
    }

    private fun resetDragPipeline() {
        dragOffsetCache = null
        pendingDragTarget = null
        dragSnapJob?.cancel()
        dragSnapJob = null
    }

    private fun launchDragSnapLoopIfNeeded() {
        if (dragSnapJob?.isActive == true) return

        dragSnapJob = scope.launch {
            while (isActive) {
                val target = pendingDragTarget ?: break
                pendingDragTarget = null
                queueSheetOffset.snapTo(target)

                if (coroutineContext[MonotonicFrameClock] != null) {
                    withFrameNanos { }
                } else {
                    yield()
                }
            }
        }
    }

    /**
     * Puts the sheet where it belongs after its height changed. A running animation goes on: an
     * opening sheet ends at the top at any height, and a closing one is moved once it is hidden.
     */
    suspend fun syncOffsetToVisibility() {
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset <= 0f || animatingToken != null) return
        val targetOffset = when {
            !showQueueSheetProvider() -> hiddenOffset
            dragOffsetCache != null -> queueSheetOffset.value.coerceIn(0f, hiddenOffset)
            else -> 0f
        }
        queueSheetOffset.snapTo(targetOffset)
    }

    suspend fun syncCollapsedWhenHidden() {
        val hiddenOffset = hiddenOffsetProvider()
        if (!showQueueSheetProvider() && hiddenOffset > 0f && queueSheetOffset.value != hiddenOffset) {
            queueSheetOffset.snapTo(hiddenOffset)
        }
    }

    suspend fun forceCollapseIfInteractionDisabled() {
        if (allowInteractionProvider()) return
        // Also stops an opening animation, which would show the sheet again when it ends.
        nextOperationToken()
        animationJob?.cancel()
        animationJob = null
        resetDragPipeline()
        onShowQueueSheetChange(false)
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset > 0f) {
            queueSheetOffset.snapTo(hiddenOffset)
        }
    }

    suspend fun animateTo(targetExpanded: Boolean) {
        val token = nextOperationToken()
        animationJob?.cancel()
        animationJob = null
        animateTo(targetExpanded, token)
    }

    private suspend fun animateTo(targetExpanded: Boolean, token: Int) {
        resetDragPipeline()
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset == 0f) {
            if (token == operationToken) {
                onShowQueueSheetChange(targetExpanded)
            }
            return
        }
        val target = if (targetExpanded) 0f else hiddenOffset
        val shouldPrewarmFirstFrame = targetExpanded && !showQueueSheetProvider()
        animatingToken = token
        try {
            onShowQueueSheetChange(true)
            if (shouldPrewarmFirstFrame) {
                queueSheetOffset.snapTo(hiddenOffset)
                if (coroutineContext[MonotonicFrameClock] != null) {
                    withFrameNanos { }
                } else {
                    yield()
                }
            }
            val travelFraction = if (hiddenOffset > 0f) {
                (abs(queueSheetOffset.value - target) / hiddenOffset).coerceIn(0f, 1f)
            } else {
                1f
            }
            val durationMillis = if (targetExpanded) {
                (220f + (120f * travelFraction)).toInt()
            } else {
                (190f + (110f * travelFraction)).toInt()
            }
            queueSheetOffset.animateTo(
                targetValue = target,
                animationSpec = tween(
                    durationMillis = durationMillis,
                    easing = FastOutSlowInEasing
                )
            )
        } finally {
            if (animatingToken == token) animatingToken = null
            if (token == operationToken) {
                onShowQueueSheetChange(targetExpanded)
            }
        }
    }

    fun animate(targetExpanded: Boolean) {
        if (!allowInteractionProvider() && targetExpanded) return
        val token = nextOperationToken()
        animationJob?.cancel()
        animationJob = scope.launch {
            try {
                animateTo(targetExpanded && allowInteractionProvider(), token)
            } finally {
                if (token == operationToken) {
                    animationJob = null
                }
            }
        }
    }

    fun beginDrag() {
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset == 0f || !allowInteractionProvider()) return
        nextOperationToken()
        animationJob?.cancel()
        animationJob = null
        resetDragPipeline()
        dragOffsetCache = queueSheetOffset.value
        onShowQueueSheetChange(true)
        scope.launch { queueSheetOffset.stop() }
    }

    fun dragBy(dragAmount: Float) {
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset == 0f || !allowInteractionProvider()) return
        val baseOffset = dragOffsetCache ?: queueSheetOffset.value
        val newOffset = (baseOffset + dragAmount).coerceIn(0f, hiddenOffset)
        dragOffsetCache = newOffset
        pendingDragTarget = newOffset
        launchDragSnapLoopIfNeeded()
    }

    fun endDrag(totalDrag: Float, velocity: Float) {
        val hiddenOffset = hiddenOffsetProvider()
        if (hiddenOffset == 0f || !allowInteractionProvider()) return

        val settledOffset = pendingDragTarget ?: dragOffsetCache ?: queueSheetOffset.value
        resetDragPipeline()

        val isFastUpward = velocity < -520f
        val isFastDownward = velocity > 450f
        val minFlingTravelPx = minFlingTravelPxProvider()
        val quickFlingTravelPx = minFlingTravelPx * 0.35f
        val shouldExpandFromQuickFling = isFastUpward && totalDrag < -quickFlingTravelPx
        val shouldCollapseFromQuickFling = isFastDownward && totalDrag > quickFlingTravelPx
        val dragThresholdPx = dragThresholdPxProvider()

        val hasCommittedDownwardDrag = totalDrag > dragThresholdPx
        val hasCommittedUpwardDrag = totalDrag < -dragThresholdPx

        val shouldExpand = when {
            shouldExpandFromQuickFling -> true
            shouldCollapseFromQuickFling -> false
            hasCommittedDownwardDrag -> false
            hasCommittedUpwardDrag -> true
            else -> settledOffset < hiddenOffset * 0.5f
        }

        animate(shouldExpand)
    }
}
