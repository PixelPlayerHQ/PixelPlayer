package com.pixel.player.presentation.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import com.pixel.player.presentation.utils.rememberLoopingPhase

private const val ShimmerPeriodMillis = 1200

/** The part of a period in which the band rests before it crosses the box again. */
private const val ShimmerRest = 1f / 6f

private class Shimmer(val phase: FloatState, val boxCount: MutableIntState)

private val LocalShimmer = staticCompositionLocalOf {
    Shimmer(phase = mutableFloatStateOf(0f), boxCount = mutableIntStateOf(0))
}

/** Moves every [ShimmerBox] in [content] with one loop, which only runs while there is a box. */
@Composable
internal fun ShimmerHost(content: @Composable () -> Unit) {
    val boxCount = remember { mutableIntStateOf(0) }
    val hasBoxes by remember { derivedStateOf { boxCount.intValue > 0 } }
    val phase = rememberLoopingPhase(running = hasBoxes, periodMillis = ShimmerPeriodMillis)
    val shimmer = remember(phase) { Shimmer(phase, boxCount) }
    CompositionLocalProvider(LocalShimmer provides shimmer, content = content)
}

/** A grey stand-in for something that loads. It only shimmers inside a [ShimmerHost]. */
@Composable
fun ShimmerBox(modifier: Modifier = Modifier) {
    val baseColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlightColor = MaterialTheme.colorScheme.surfaceContainerHighest

    val shimmer = LocalShimmer.current
    DisposableEffect(shimmer) {
        shimmer.boxCount.intValue++
        onDispose { shimmer.boxCount.intValue-- }
    }

    Box(
        modifier = modifier.drawWithCache {
            val bandWidth = (size.width.coerceAtLeast(size.height) * 1.5f).coerceAtLeast(300f)
            val brush = Brush.linearGradient(
                colors = listOf(baseColor, highlightColor, baseColor),
                start = Offset(-bandWidth, -bandWidth),
                end = Offset(0f, 0f),
                tileMode = TileMode.Clamp
            )
            onDrawBehind {
                val crossed = ((shimmer.phase.floatValue - ShimmerRest) / (1f - ShimmerRest)).coerceAtLeast(0f)
                val shift = FastOutSlowInEasing.transform(crossed) * (size.width + bandWidth * 2f)
                translate(left = shift, top = shift * 0.4f) {
                    drawRect(
                        brush = brush,
                        topLeft = Offset(-shift, -shift * 0.4f),
                        size = size
                    )
                }
            }
        }
    )
}