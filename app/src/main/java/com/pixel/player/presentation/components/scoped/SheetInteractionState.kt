package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import kotlinx.coroutines.CoroutineScope
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

@Stable
internal data class SheetInteractionState(
    val playerCardShape: Shape,
    /** For the card's shadow, see [CardShadowShape]. */
    val playerShadowShape: Shape,
    /** Clip the card with this and [playerTopClipShape]; together they equal [playerCardShape]. */
    val playerBottomClipShape: Shape,
    val playerTopClipShape: Shape,
    val sheetVerticalDragGestureHandler: SheetVerticalDragGestureHandler,
    val canDragSheet: Boolean
)

@Composable
internal fun rememberSheetInteractionState(
    scope: CoroutineScope,
    velocityTracker: VelocityTracker,
    sheetMotionController: SheetMotionController,
    playerContentExpansionFraction: Animatable<Float, AnimationVector1D>,
    currentSheetTranslationY: Animatable<Float, AnimationVector1D>,
    visualOvershootScaleY: Animatable<Float, AnimationVector1D>,
    sheetCollapsedTargetY: Float,
    sheetExpandedTargetY: Float,
    miniPlayerContentHeightPx: Float,
    currentSheetContentState: PlayerSheetState,
    showPlayerContentArea: Boolean,
    overallSheetTopCornerRadiusProvider: () -> Dp,
    playerContentActualBottomRadiusProvider: () -> Dp,
    useSmoothCorners: Boolean,
    isDragging: Boolean,
    collapsedDismissOffsetY: Animatable<Float, AnimationVector1D>,
    collapsedDismissEnabled: Boolean,
    collapsedDismissTravelPx: Float,
    onAnimateSheet: suspend (
        targetExpanded: Boolean,
        animationSpec: AnimationSpec<Float>?,
        initialVelocity: Float
    ) -> Unit,
    onExpandSheetState: () -> Unit,
    onCollapseSheetState: () -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    onDraggingPlayerAreaChange: (Boolean) -> Unit,
    onCollapsedDismissStarted: () -> Unit,
    onCollapsedDismissCommitted: () -> Unit
): SheetInteractionState {
    val useSmoothCornersState = rememberUpdatedState(useSmoothCorners)
    val isDraggingState = rememberUpdatedState(isDragging)
    val playerCardShape = remember(
        overallSheetTopCornerRadiusProvider,
        playerContentActualBottomRadiusProvider,
        playerContentExpansionFraction
    ) {
        PlayerSheetDynamicShape(
            topRadiusProvider = overallSheetTopCornerRadiusProvider,
            bottomRadiusProvider = playerContentActualBottomRadiusProvider,
            useSmoothShapeProvider = {
                useSmoothCornersState.value &&
                    !isDraggingState.value &&
                    !playerContentExpansionFraction.isRunning
            }
        )
    }
    val playerShadowShape = remember(
        overallSheetTopCornerRadiusProvider,
        playerContentActualBottomRadiusProvider
    ) {
        CardShadowShape(overallSheetTopCornerRadiusProvider, playerContentActualBottomRadiusProvider)
    }
    val playerBottomClipShape = remember(playerCardShape) {
        PlayerCardClipShape(playerCardShape, PlayerCardCorners.Bottom)
    }
    val playerTopClipShape = remember(playerCardShape) {
        PlayerCardClipShape(playerCardShape, PlayerCardCorners.Top)
    }

    val collapsedYState = rememberUpdatedState(sheetCollapsedTargetY)
    val expandedYState = rememberUpdatedState(sheetExpandedTargetY)
    val miniHeightState = rememberUpdatedState(miniPlayerContentHeightPx)
    val densityState = rememberUpdatedState(LocalDensity.current)
    val currentSheetState = rememberUpdatedState(currentSheetContentState)
    val onAnimateSheetState = rememberUpdatedState(onAnimateSheet)
    val onExpandSheetStateState = rememberUpdatedState(onExpandSheetState)
    val onCollapseSheetStateState = rememberUpdatedState(onCollapseSheetState)
    val onDraggingChangeState = rememberUpdatedState(onDraggingChange)
    val onDraggingPlayerAreaChangeState = rememberUpdatedState(onDraggingPlayerAreaChange)
    val collapsedDismissEnabledState = rememberUpdatedState(collapsedDismissEnabled)
    val collapsedDismissTravelPxState = rememberUpdatedState(collapsedDismissTravelPx)
    val onCollapsedDismissStartedState = rememberUpdatedState(onCollapsedDismissStarted)
    val onCollapsedDismissCommittedState = rememberUpdatedState(onCollapsedDismissCommitted)

    val sheetVerticalDragGestureHandler = remember(
        scope,
        velocityTracker,
        sheetMotionController,
        playerContentExpansionFraction,
        currentSheetTranslationY,
        visualOvershootScaleY,
        collapsedDismissOffsetY
    ) {
        SheetVerticalDragGestureHandler(
            scope = scope,
            velocityTracker = velocityTracker,
            densityProvider = { densityState.value },
            sheetMotionController = sheetMotionController,
            playerContentExpansionFraction = playerContentExpansionFraction,
            currentSheetTranslationY = currentSheetTranslationY,
            expandedYProvider = { expandedYState.value },
            collapsedYProvider = { collapsedYState.value },
            miniHeightPxProvider = { miniHeightState.value },
            currentSheetStateProvider = { currentSheetState.value },
            visualOvershootScaleY = visualOvershootScaleY,
            onDraggingChange = { onDraggingChangeState.value(it) },
            onDraggingPlayerAreaChange = { onDraggingPlayerAreaChangeState.value(it) },
            onAnimateSheet = { targetExpanded, animationSpec, initialVelocity ->
                onAnimateSheetState.value(targetExpanded, animationSpec, initialVelocity)
            },
            onExpandSheetState = { onExpandSheetStateState.value() },
            onCollapseSheetState = { onCollapseSheetStateState.value() },
            dismissOffsetY = collapsedDismissOffsetY,
            collapsedDismissEnabledProvider = { collapsedDismissEnabledState.value },
            collapsedDismissTravelPxProvider = { collapsedDismissTravelPxState.value },
            onCollapsedDismissStarted = { onCollapsedDismissStartedState.value() },
            onCollapsedDismissCommitted = { onCollapsedDismissCommittedState.value() }
        )
    }

    return SheetInteractionState(
        playerCardShape = playerCardShape,
        playerShadowShape = playerShadowShape,
        playerBottomClipShape = playerBottomClipShape,
        playerTopClipShape = playerTopClipShape,
        sheetVerticalDragGestureHandler = sheetVerticalDragGestureHandler,
        canDragSheet = showPlayerContentArea
    )
}

private class PlayerSheetDynamicShape(
    private val topRadiusProvider: () -> Dp,
    private val bottomRadiusProvider: () -> Dp,
    private val useSmoothShapeProvider: () -> Boolean
) : Shape {
    // UnifiedPlayerSheetV2 draws the card's background with this Shape and both
    // PlayerCardClipShapes derive from it. Caching the last Outline builds it once per frame.
    private var cachedWidth = Float.NaN
    private var cachedHeight = Float.NaN
    private var cachedTopRadiusPx = Float.NaN
    private var cachedBottomRadiusPx = Float.NaN
    private var cachedSmooth = false
    private var cachedLayoutDirection: LayoutDirection? = null
    private var cachedOutline: Outline? = null

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val topRadius = topRadiusProvider().nonNegative()
        val bottomRadius = bottomRadiusProvider().nonNegative()
        val topRadiusPx = with(density) { topRadius.toPx() }
        val bottomRadiusPx = with(density) { bottomRadius.toPx() }
        val useSmooth = topRadius > 1.dp && bottomRadius > 1.dp && useSmoothShapeProvider()

        val existing = cachedOutline
        if (existing != null &&
            cachedWidth == size.width &&
            cachedHeight == size.height &&
            cachedTopRadiusPx == topRadiusPx &&
            cachedBottomRadiusPx == bottomRadiusPx &&
            cachedSmooth == useSmooth &&
            cachedLayoutDirection == layoutDirection
        ) {
            return existing
        }

        val outline = if (!useSmooth) {
            Outline.Rounded(
                RoundRect(
                    rect = Rect(0f, 0f, size.width, size.height),
                    topLeft = CornerRadius(topRadiusPx, topRadiusPx),
                    topRight = CornerRadius(topRadiusPx, topRadiusPx),
                    bottomRight = CornerRadius(bottomRadiusPx, bottomRadiusPx),
                    bottomLeft = CornerRadius(bottomRadiusPx, bottomRadiusPx)
                )
            )
        } else {
            val shape = AbsoluteSmoothCornerShape(
                cornerRadiusTL = topRadius,
                smoothnessAsPercentBL = 60,
                cornerRadiusTR = topRadius,
                smoothnessAsPercentBR = 60,
                cornerRadiusBR = bottomRadius,
                smoothnessAsPercentTL = 60,
                cornerRadiusBL = bottomRadius,
                smoothnessAsPercentTR = 60
            )
            shape.createOutline(size, layoutDirection, density)
        }

        cachedWidth = size.width
        cachedHeight = size.height
        cachedTopRadiusPx = topRadiusPx
        cachedBottomRadiusPx = bottomRadiusPx
        cachedSmooth = useSmooth
        cachedLayoutDirection = layoutDirection
        cachedOutline = outline
        return outline
    }
}

private fun Dp.nonNegative(): Dp = takeIf { it.value.isFinite() && it.value > 0f } ?: 0.dp
