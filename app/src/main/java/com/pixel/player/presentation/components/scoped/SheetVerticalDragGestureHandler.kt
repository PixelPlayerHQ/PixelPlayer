package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Fraction of the off-screen travel the finger must cover to commit a downward dismiss. */
private const val COLLAPSED_DISMISS_COMMIT_FRACTION = 0.38f

/** Downward fling speed (px/s) that commits a dismiss on its own. */
private const val COLLAPSED_DISMISS_FLING_VELOCITY = 900f

/** Share of the mini player's height the card can be pulled past either end of its track. */
private const val OVERDRAG_FRACTION = 0.2f

/**
 * Moves the player sheet with a vertical drag and decides where it goes when the finger lifts.
 *
 * When [collapsedDismissEnabledProvider] reports true — the "swipe to change song" mode, where the
 * horizontal swipe is taken over by track skipping — a downward drag on the *collapsed* mini
 * player is rerouted to a dismiss instead of rubber-banding against the collapsed stop.
 */
internal class SheetVerticalDragGestureHandler(
    private val scope: CoroutineScope,
    private val densityProvider: () -> Density,
    private val sheetMotionController: SheetMotionController,
    private val miniHeightPxProvider: () -> Float,
    private val currentSheetStateProvider: () -> PlayerSheetState,
    private val onDraggingChange: (Boolean) -> Unit,
    private val onDraggingPlayerAreaChange: (Boolean) -> Unit,
    private val onExpandSheetState: () -> Unit,
    private val onCollapseSheetState: () -> Unit,
    private val dismissOffsetY: Animatable<Float, AnimationVector1D>,
    private val collapsedDismissEnabledProvider: () -> Boolean,
    private val collapsedDismissTravelPxProvider: () -> Float,
    private val onCollapsedDismissStarted: () -> Unit,
    private val onCollapsedDismissCommitted: () -> Unit
) {
    private val velocityTracker = VelocityTracker()

    /** False while no finger is down, and for a drag that began on a card already on its way out. */
    private var isDragging = false
    private var initialYOnDragStart = 0f
    private var accumulatedDragYSinceStart = 0f

    /** Where the finger wants the card. Kept here because a snap can be replaced before it ran. */
    private var dragY = 0f
    private var dragSnapJob: Job? = null

    /** Resolved once per gesture: whether a downward drag may turn into a dismiss. */
    private var collapsedDismissCandidate = false

    /** True once the gesture has actually moved downwards and taken over the card. */
    private var collapsedDismissActive = false
    private var dismissJob: Job? = null

    /** A committed dismiss owns the card until the queue is gone. */
    private var dismissInFlight = false

    fun onDragStart() {
        if (dismissInFlight) return
        isDragging = true
        dragSnapJob?.cancel()
        dragSnapJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            sheetMotionController.stop()
        }
        onDraggingChange(true)
        onDraggingPlayerAreaChange(true)
        velocityTracker.resetTracking()
        initialYOnDragStart = sheetMotionController.translationY
        dragY = initialYOnDragStart
        accumulatedDragYSinceStart = 0f
        collapsedDismissCandidate = collapsedDismissEnabledProvider() &&
            currentSheetStateProvider() == PlayerSheetState.COLLAPSED &&
            sheetMotionController.fraction < 0.01f
        collapsedDismissActive = false
        if (collapsedDismissCandidate) {
            dismissJob?.cancel()
            dismissJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                dismissOffsetY.stop()
            }
        }
    }

    fun onVerticalDrag(
        uptimeMillis: Long,
        dragAmount: Float
    ) {
        if (!isDragging) return
        accumulatedDragYSinceStart += dragAmount
        // The card follows the finger, so the pointer's position on it barely changes. The
        // accumulated drag is what the finger really did.
        velocityTracker.addPosition(uptimeMillis, Offset(0f, accumulatedDragYSinceStart))

        if (collapsedDismissCandidate) {
            onCollapsedCandidateDrag()
        } else {
            moveCardTo(dragY + dragAmount)
        }
    }

    private fun moveCardTo(y: Float) {
        val overdrag = miniHeightPxProvider() * OVERDRAG_FRACTION
        dragY = y.coerceIn(-overdrag, sheetMotionController.collapsedY + overdrag)
        dragSnapJob?.cancel()
        dragSnapJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            sheetMotionController.snapToY(dragY)
        }
    }

    /**
     * Drag frame for a collapsed mini player that may be dismissed downwards.
     *
     * Downward drags translate the card and leave the sheet parked at its collapsed stop; upward
     * drags fall back to the normal expand track. Both branches are resolved from the *absolute*
     * accumulated drag rather than the per-frame delta, so crossing back and forth over the start
     * point stays exact instead of drifting by the frames spent on the other branch.
     */
    private fun onCollapsedCandidateDrag() {
        val accumulated = accumulatedDragYSinceStart

        if (accumulated > 0f) {
            if (!collapsedDismissActive) {
                collapsedDismissActive = true
                moveCardTo(sheetMotionController.collapsedY)
            }
            val travel = collapsedDismissTravelPxProvider()
            dismissJob?.cancel()
            dismissJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                dismissOffsetY.snapTo(accumulated.coerceAtMost(travel))
            }
        } else {
            if (collapsedDismissActive) {
                collapsedDismissActive = false
                dismissJob?.cancel()
                dismissJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    dismissOffsetY.snapTo(0f)
                }
            }
            moveCardTo(initialYOnDragStart + accumulated)
        }
    }

    fun onDragEnd() = settleDrag(cancelled = false)

    fun onDragCancel() = settleDrag(cancelled = true)

    private fun settleDrag(cancelled: Boolean) {
        if (!isDragging) return
        isDragging = false
        val accumulatedDragY = accumulatedDragYSinceStart
        accumulatedDragYSinceStart = 0f
        val dismissWasActive = collapsedDismissActive
        collapsedDismissCandidate = false
        collapsedDismissActive = false

        dragSnapJob?.cancel()
        dragSnapJob = null
        onDraggingChange(false)
        onDraggingPlayerAreaChange(false)

        // A pointer stream that was taken away, by an edge swipe for example, is not intent.
        val verticalVelocity = if (cancelled) 0f else velocityTracker.calculateVelocity().y

        if (dismissWasActive) {
            finishCollapsedDismiss(accumulatedDragY, verticalVelocity, cancelled)
            return
        }

        val currentSheetState = currentSheetStateProvider()
        val targetState = if (cancelled) {
            currentSheetState
        } else {
            resolveVerticalSheetTargetState(
                currentSheetState = currentSheetState,
                dragY = accumulatedDragY,
                velocityY = verticalVelocity,
                flingVelocity = SHEET_FLING_VELOCITY_DP * densityProvider().density,
                expansionFraction = sheetMotionController.fraction
            )
        }
        val expanded = targetState == PlayerSheetState.EXPANDED

        // Under way before the state changes: the sheet's own reaction to the new state then joins
        // this animation, and the card keeps the finger's speed.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            sheetMotionController.animateTo(
                expanded = expanded,
                animationSpec = SheetReleaseSpec,
                velocityY = verticalVelocity
            )
        }
        if (expanded) onExpandSheetState() else onCollapseSheetState()
    }

    /**
     * Settles a downward mini-player drag: either it carries on off-screen and the queue is
     * dismissed, or it springs back. Mirrors the timing of the horizontal dismiss so both
     * gestures feel like the same object. A [cancelled] pointer stream is not intent, so it
     * always springs back.
     */
    private fun finishCollapsedDismiss(
        accumulatedDragY: Float,
        verticalVelocity: Float,
        cancelled: Boolean
    ) {
        val travel = collapsedDismissTravelPxProvider().coerceAtLeast(1f)
        val minFlingDistancePx = with(densityProvider()) { 12.dp.toPx() }
        val shouldDismiss = !cancelled &&
            (accumulatedDragY > travel * COLLAPSED_DISMISS_COMMIT_FRACTION ||
                (verticalVelocity > COLLAPSED_DISMISS_FLING_VELOCITY &&
                    accumulatedDragY > minFlingDistancePx))

        dismissJob?.cancel()
        if (!shouldDismiss) {
            dismissJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                dismissOffsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
            return
        }

        dismissInFlight = true
        onCollapsedDismissStarted()
        dismissJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                dismissOffsetY.animateTo(
                    targetValue = travel,
                    animationSpec = SwipeExitSpec,
                    initialVelocity = verticalVelocity.coerceAtLeast(0f)
                )
                onCollapsedDismissCommitted()
                dismissOffsetY.snapTo(0f)
            } finally {
                dismissInFlight = false
            }
        }
    }
}

internal fun Modifier.playerSheetVerticalDragGesture(
    enabled: Boolean,
    handler: SheetVerticalDragGestureHandler
): Modifier {
    if (!enabled) return this
    return this.pointerInput(enabled, handler) {
        detectVerticalDragGestures(
            onDragStart = { handler.onDragStart() },
            onVerticalDrag = { change, dragAmount ->
                change.consume()
                handler.onVerticalDrag(
                    uptimeMillis = change.uptimeMillis,
                    dragAmount = dragAmount
                )
            },
            onDragEnd = { handler.onDragEnd() },
            onDragCancel = { handler.onDragCancel() }
        )
    }
}
