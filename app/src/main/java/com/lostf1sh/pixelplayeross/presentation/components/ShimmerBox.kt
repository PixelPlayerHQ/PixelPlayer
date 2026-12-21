package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate

@Composable
fun ShimmerBox(modifier: Modifier = Modifier) {
    val baseColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlightColor = MaterialTheme.colorScheme.surfaceContainerHighest

    val transition = rememberInfiniteTransition(label = "shimmer")
    val translateAnim = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, delayMillis = 200),
        ),
        label = "shimmerTranslate"
    )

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
                val shift = (translateAnim.value / 1000f) * (size.width + bandWidth * 2f)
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