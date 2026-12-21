package com.lostf1sh.pixelplayeross.presentation.components.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.lostf1sh.pixelplayeross.presentation.utils.rememberSystemAnimationsEnabled
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.isActive

/**
 * Equalizer bars for the row that is playing. While [isPlaying] the bars dance from one
 * phase animation read in the draw phase only; paused, the phase simply stops, so the bars
 * freeze where they were instead of disappearing. Only the current row composes this, so a
 * list never runs more than one of these animations.
 */
@Composable
fun NowPlayingBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    bars: Int = 3,
) {
    val animationsEnabled = rememberSystemAnimationsEnabled()
    val phase = remember { Animatable(0f) }
    LaunchedEffect(isPlaying, animationsEnabled) {
        if (!isPlaying || !animationsEnabled) return@LaunchedEffect
        while (isActive) {
            val start = phase.value % FullTurn
            phase.snapTo(start)
            phase.animateTo(start + FullTurn, tween(PhaseDurationMillis, easing = LinearEasing))
        }
    }
    Canvas(modifier) {
        val gapFraction = 0.45f
        val barWidth = size.width / (bars + (bars - 1) * gapFraction)
        val gap = barWidth * gapFraction
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val t = phase.value
        repeat(bars) { i ->
            val heightFraction = barHeightFraction(t, i)
            val barHeight = (size.height * heightFraction).coerceAtLeast(barWidth)
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barWidth + gap), size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = corner
            )
        }
    }
}

/**
 * Height of bar [index] at [phase], between 0.3 and 1 of the glyph; each bar has its own
 * rhythm. Whole-number frequencies keep it 2π-periodic, so wrapping the phase never jumps.
 */
internal fun barHeightFraction(phase: Float, index: Int): Float {
    val wave = sin(phase * (index + 2) + index * 1.7f) * 0.5f + 0.5f
    val wobble = sin(phase * (index + 1) + index) * 0.5f + 0.5f
    return 0.3f + 0.7f * (0.75f * wave + 0.25f * wobble)
}

private const val FullTurn = (2 * PI).toFloat()
private const val PhaseDurationMillis = 2_400
