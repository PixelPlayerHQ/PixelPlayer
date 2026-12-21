package com.lostf1sh.pixelplayeross.presentation.components.player.seekbar

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.lostf1sh.pixelplayeross.presentation.utils.rememberSystemAnimationsEnabled

private val FlatContainerHeight = 24.dp
private val FlatIdleThickness = 4.dp
private val FlatDraggingThickness = 12.dp
private val FlatCornerRadius = 2.dp

/**
 * A plain, boxy progress bar without a handle (YouTube Music style). It thickens while a finger is
 * on it so the position under the finger stays visible. Progress is read only while drawing.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FlatSeekbar(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueCommit: (Float) -> Unit,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    isVisible: Boolean,
    trackEdgePadding: Dp,
    semanticsLabel: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val density = LocalDensity.current
    val edgePaddingPx = with(density) { trackEdgePadding.coerceAtLeast(0.dp).toPx() }
    val idleThicknessPx = with(density) { FlatIdleThickness.toPx() }
    val draggingThicknessPx = with(density) { FlatDraggingThickness.toPx() }
    val cornerRadiusPx = with(density) { FlatCornerRadius.toPx() }

    val animationsEnabled = rememberSystemAnimationsEnabled()
    val thicknessSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    var isInteracting by remember { mutableStateOf(false) }
    val dragFraction = remember { Animatable(0f) }
    LaunchedEffect(isInteracting, animationsEnabled) {
        val target = if (isInteracting) 1f else 0f
        if (animationsEnabled) dragFraction.animateTo(target, thicknessSpec) else dragFraction.snapTo(target)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(FlatContainerHeight)
            .then(
                seekbarInputModifier(
                    value = value,
                    enabled = enabled,
                    edgePaddingPx = edgePaddingPx,
                    semanticsLabel = semanticsLabel,
                    onValueChange = onValueChange,
                    onValueCommit = onValueCommit,
                    onInteractionChange = { isInteracting = it }
                )
            )
            .drawBehind {
                if (!isVisible) return@drawBehind
                val start = edgePaddingPx.coerceIn(0f, size.width / 2f)
                val width = (size.width - 2f * start).coerceAtLeast(0f)
                val thickness = lerp(idleThicknessPx, draggingThicknessPx, dragFraction.value)
                val top = (size.height - thickness) / 2f
                val corner = CornerRadius(cornerRadiusPx.coerceAtMost(thickness / 2f))
                drawRoundRect(
                    color = inactiveTrackColor,
                    topLeft = Offset(start, top),
                    size = Size(width, thickness),
                    cornerRadius = corner
                )
                val playedWidth = width * normalizedSeekValue(value())
                if (playedWidth > 0f) {
                    drawRoundRect(
                        color = activeTrackColor,
                        topLeft = Offset(start, top),
                        size = Size(playedWidth, thickness),
                        cornerRadius = corner
                    )
                }
            }
    )
}
