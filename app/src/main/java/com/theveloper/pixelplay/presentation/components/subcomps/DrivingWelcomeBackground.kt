package com.theveloper.pixelplay.presentation.components.subcomps

import android.content.res.Configuration
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Aspect-ratio-invariant "playing while driving" welcome artwork tailored for
 * wide automotive displays. All circular radii, stroke widths, equalizer bar
 * dimensions, perspective road proportions, and musical notes scale from
 * `minOf(width, height)` so nothing stretches regardless of display ratio.
 */
@Composable
fun DrivingWelcomeBackground(
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val colorScheme = MaterialTheme.colorScheme

    val animProgress = if (animate) {
        val transition = rememberInfiniteTransition(label = "DrivingWelcomeAnim")
        val progress by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "DrivingPhase"
        )
        progress
    } else {
        0f
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if ((w <= 0f) || (h <= 0f)) return@Canvas

        // Uniform visual scale unit ensures zero distortion across ultra-wide car screens.
        val unit = minOf(w, h)
        val centerX = w * 0.5f
        val horizonY = h * 0.57f
        val sunCenter = Offset(centerX, horizonY - unit * 0.05f)

        // 1. Atmospheric sky gradient
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to colorScheme.surfaceContainerLowest,
                    0.42f to colorScheme.surfaceContainerLow,
                    0.72f to colorScheme.primaryContainer.copy(alpha = 0.72f),
                    1.0f to colorScheme.surfaceContainer
                )
            ),
            size = size
        )

        // 2. Ambient sky stars / bokeh circles (true circles using `unit`)
        val skyDots = listOf(
            Triple(0.10f, 0.22f, 0.011f),
            Triple(0.19f, 0.14f, 0.008f),
            Triple(0.28f, 0.30f, 0.013f),
            Triple(0.39f, 0.16f, 0.009f),
            Triple(0.62f, 0.15f, 0.010f),
            Triple(0.73f, 0.28f, 0.014f),
            Triple(0.83f, 0.16f, 0.009f),
            Triple(0.91f, 0.26f, 0.012f),
        )
        skyDots.forEachIndexed { idx, (nx, ny, nr) ->
            val dotColor = if (idx % 2 == 0) colorScheme.primary else colorScheme.tertiary
            drawCircle(
                color = dotColor.copy(alpha = 0.28f),
                radius = unit * nr,
                center = Offset(w * nx, h * ny)
            )
        }

        // 3. Soft horizon glow + concentric circular soundwave ripples
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    colorScheme.tertiary.copy(alpha = 0.34f),
                    colorScheme.primaryContainer.copy(alpha = 0.22f),
                    Color.Transparent
                ),
                center = sunCenter,
                radius = unit * 0.72f
            ),
            radius = unit * 0.72f,
            center = sunCenter
        )

        val ringRadii = listOf(0.26f, 0.39f, 0.52f)
        ringRadii.forEachIndexed { idx, factor ->
            val pulse = if (animate) {
                0.015f * sin(animProgress * 2f * PI.toFloat() + idx * 1.1f)
            } else {
                0f
            }
            drawCircle(
                color = colorScheme.primary.copy(alpha = 0.22f - idx * 0.05f),
                radius = unit * (factor + pulse),
                center = sunCenter,
                style = Stroke(width = unit * 0.009f)
            )
        }

        // Horizon sun / audio beacon disc (strictly circular)
        drawCircle(
            brush = Brush.verticalGradient(
                colors = listOf(
                    colorScheme.tertiary.copy(alpha = 0.92f),
                    colorScheme.primary.copy(alpha = 0.85f)
                ),
                startY = sunCenter.y - unit * 0.17f,
                endY = sunCenter.y + unit * 0.17f
            ),
            radius = unit * 0.165f,
            center = sunCenter
        )

        // 4. Horizon audio equalizer skyline bars (uniform bar width & gap from `unit`)
        val barWidth = unit * 0.026f
        val barGap = unit * 0.022f
        val barStep = barWidth + barGap
        val maxSpan = w * 0.86f
        val barCount = (maxSpan / barStep).toInt().coerceAtLeast(11)
        val totalBarsWidth = barCount * barWidth + (barCount - 1) * barGap
        val barsStartX = (w - totalBarsWidth) * 0.5f

        for (i in 0 until barCount) {
            val barCenterX = barsStartX + i * barStep + barWidth * 0.5f
            val distNorm = abs(barCenterX - centerX) / (totalBarsWidth * 0.5f).coerceAtLeast(1f)
            // Keep center gap gentle around sun, rising smoothly along shoulders, tapering at edges
            val envelope = (0.35f + 0.65f * sin(distNorm * PI.toFloat()).coerceAtLeast(0f)) *
                (1f - 0.55f * distNorm * distNorm)
            val ripple = 0.5f + 0.5f * sin(i * 0.95f + animProgress * 2f * PI.toFloat())
            val barHeight = unit * (0.06f + 0.19f * envelope * (0.55f + 0.45f * ripple))
            val barColor = if (i % 3 == 0) {
                colorScheme.tertiary.copy(alpha = 0.34f)
            } else {
                colorScheme.primary.copy(alpha = 0.28f)
            }
            drawRoundRect(
                color = barColor,
                topLeft = Offset(barCenterX - barWidth * 0.5f, horizonY - barHeight),
                size = Size(barWidth, barHeight + unit * 0.04f),
                cornerRadius = CornerRadius(barWidth * 0.5f, barWidth * 0.5f)
            )
        }

        // 5. Distant layered rolling hills framing the highway
        val farHillPath = Path().apply {
            moveTo(0f, horizonY - unit * 0.03f)
            cubicTo(
                w * 0.18f, horizonY - unit * 0.22f,
                w * 0.34f, horizonY - unit * 0.04f,
                centerX, horizonY - unit * 0.01f
            )
            cubicTo(
                w * 0.66f, horizonY - unit * 0.05f,
                w * 0.82f, horizonY - unit * 0.24f,
                w, horizonY - unit * 0.04f
            )
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = farHillPath,
            color = colorScheme.secondaryContainer.copy(alpha = 0.78f)
        )

        val nearHillPath = Path().apply {
            moveTo(0f, horizonY + unit * 0.04f)
            cubicTo(
                w * 0.14f, horizonY - unit * 0.06f,
                w * 0.32f, horizonY + unit * 0.07f,
                centerX, horizonY + unit * 0.01f
            )
            cubicTo(
                w * 0.68f, horizonY + unit * 0.07f,
                w * 0.86f, horizonY - unit * 0.07f,
                w, horizonY + unit * 0.04f
            )
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(
            path = nearHillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    colorScheme.surfaceContainerHigh,
                    colorScheme.surfaceContainer
                ),
                startY = horizonY,
                endY = h
            )
        )

        // 6. Perspective open highway ("Driving")
        // Cap road half-width using `unit` so ultra-wide car displays preserve natural perspective.
        val roadTopY = horizonY + unit * 0.01f
        val roadTopHalf = unit * 0.045f
        val roadBottomHalf = minOf(w * 0.36f, unit * 1.45f)

        val roadPath = Path().apply {
            moveTo(centerX - roadTopHalf, roadTopY)
            lineTo(centerX + roadTopHalf, roadTopY)
            lineTo(centerX + roadBottomHalf, h)
            lineTo(centerX - roadBottomHalf, h)
            close()
        }
        drawPath(
            path = roadPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    colorScheme.surfaceContainerHighest,
                    colorScheme.surfaceContainerLow
                ),
                startY = roadTopY,
                endY = h
            )
        )

        // Soft glowing highway shoulder lines
        val leftEdgeStart = Offset(centerX - roadTopHalf, roadTopY)
        val leftEdgeEnd = Offset(centerX - roadBottomHalf, h)
        val rightEdgeStart = Offset(centerX + roadTopHalf, roadTopY)
        val rightEdgeEnd = Offset(centerX + roadBottomHalf, h)

        drawLine(
            color = colorScheme.primary.copy(alpha = 0.22f),
            start = leftEdgeStart,
            end = leftEdgeEnd,
            strokeWidth = unit * 0.042f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = colorScheme.primary.copy(alpha = 0.22f),
            start = rightEdgeStart,
            end = rightEdgeEnd,
            strokeWidth = unit * 0.042f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = colorScheme.primary.copy(alpha = 0.85f),
            start = leftEdgeStart,
            end = leftEdgeEnd,
            strokeWidth = unit * 0.014f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = colorScheme.primary.copy(alpha = 0.85f),
            start = rightEdgeStart,
            end = rightEdgeEnd,
            strokeWidth = unit * 0.014f,
            cap = StrokeCap.Round
        )

        // Perspective-foreshortened animated center lane dashes
        val dashSlots = 6
        val roadSpanY = h - roadTopY
        for (slot in 0 until dashSlots) {
            val tBase = ((slot + animProgress) / dashSlots)
            val tStart = tBase * tBase
            val tEnd = ((tBase + 0.085f).coerceAtMost(1f)).let { it * it }
            if (tEnd <= tStart) continue

            val y1 = roadTopY + roadSpanY * tStart
            val y2 = roadTopY + roadSpanY * tEnd
            val strokeW = unit * (0.008f + 0.020f * tBase)
            val alpha = (0.25f + 0.65f * tBase) * (1f - (tStart - 0.88f).coerceAtLeast(0f) / 0.12f)
            drawLine(
                color = colorScheme.tertiary.copy(alpha = alpha.coerceIn(0f, 1f)),
                start = Offset(centerX, y1),
                end = Offset(centerX, y2),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }

        // 7. Crisp aspect-locked floating musical notes (never stretched)
        val noteSpread = minOf(w * 0.31f, unit * 1.45f)
        val floatOffset = if (animate) {
            unit * 0.025f * sin(animProgress * 2f * PI.toFloat())
        } else {
            0f
        }

        drawSingleNote(
            center = Offset(centerX - noteSpread, h * 0.30f + floatOffset),
            unit = unit * 0.95f,
            color = colorScheme.primary.copy(alpha = 0.88f)
        )

        drawBeamedNotes(
            center = Offset(centerX + noteSpread, h * 0.27f - floatOffset),
            unit = unit * 1.0f,
            color = colorScheme.tertiary.copy(alpha = 0.92f)
        )

        drawSingleNote(
            center = Offset(centerX + noteSpread * 0.56f, h * 0.42f + floatOffset * 0.6f),
            unit = unit * 0.62f,
            color = colorScheme.secondary.copy(alpha = 0.70f)
        )
    }
}

private fun DrawScope.drawSingleNote(
    center: Offset,
    unit: Float,
    color: Color
) {
    val headRx = unit * 0.050f
    val headRy = unit * 0.038f
    val strokeW = unit * 0.017f
    val stemHeight = unit * 0.145f

    rotate(degrees = -18f, pivot = center) {
        drawOval(
            color = color,
            topLeft = Offset(center.x - headRx, center.y - headRy),
            size = Size(headRx * 2f, headRy * 2f)
        )
    }

    val stemX = center.x + headRx * 0.78f
    val stemTopY = center.y - stemHeight
    drawLine(
        color = color,
        start = Offset(stemX, center.y - headRy * 0.2f),
        end = Offset(stemX, stemTopY),
        strokeWidth = strokeW,
        cap = StrokeCap.Round
    )

    val flagPath = Path().apply {
        moveTo(stemX, stemTopY)
        cubicTo(
            stemX + unit * 0.055f, stemTopY + unit * 0.02f,
            stemX + unit * 0.070f, stemTopY + unit * 0.07f,
            stemX + unit * 0.032f, stemTopY + unit * 0.10f
        )
    }
    drawPath(
        path = flagPath,
        color = color,
        style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawBeamedNotes(
    center: Offset,
    unit: Float,
    color: Color
) {
    val headRx = unit * 0.044f
    val headRy = unit * 0.033f
    val strokeW = unit * 0.016f
    val stemHeight = unit * 0.14f
    val dx = unit * 0.115f

    val leftHead = Offset(center.x - dx * 0.5f, center.y + unit * 0.018f)
    val rightHead = Offset(center.x + dx * 0.5f, center.y - unit * 0.012f)

    listOf(leftHead, rightHead).forEach { head ->
        rotate(degrees = -18f, pivot = head) {
            drawOval(
                color = color,
                topLeft = Offset(head.x - headRx, head.y - headRy),
                size = Size(headRx * 2f, headRy * 2f)
            )
        }
    }

    val leftStemX = leftHead.x + headRx * 0.78f
    val rightStemX = rightHead.x + headRx * 0.78f
    val leftTopY = leftHead.y - stemHeight
    val rightTopY = rightHead.y - stemHeight

    drawLine(
        color = color,
        start = Offset(leftStemX, leftHead.y - headRy * 0.2f),
        end = Offset(leftStemX, leftTopY),
        strokeWidth = strokeW,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = Offset(rightStemX, rightHead.y - headRy * 0.2f),
        end = Offset(rightStemX, rightTopY),
        strokeWidth = strokeW,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = Offset(leftStemX, leftTopY),
        end = Offset(rightStemX, rightTopY),
        strokeWidth = strokeW * 1.45f,
        cap = StrokeCap.Round
    )
}

@Preview(
    name = "Automotive Dark",
    widthDp = 960,
    heightDp = 240,
    uiMode = Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun DrivingWelcomeBackgroundDarkPreview() {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFAB47BC),
            primaryContainer = Color(0xFF3E245E),
            secondary = Color(0xFFF06292),
            secondaryContainer = Color(0xFF352652),
            tertiary = Color(0xFFFF8A65),
            surfaceContainerLowest = Color(0xFF140B24),
            surfaceContainerLow = Color(0xFF1E1234),
            surfaceContainer = Color(0xFF2A1F40),
            surfaceContainerHigh = Color(0xFF34274E),
            surfaceContainerHighest = Color(0xFF40315E)
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            DrivingWelcomeBackground(
                modifier = Modifier.fillMaxSize(),
                animate = false
            )
        }
    }
}

@Preview(
    name = "Automotive Light",
    widthDp = 960,
    heightDp = 240,
    uiMode = Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_NO
)
@Composable
private fun DrivingWelcomeBackgroundLightPreview() {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF6C4FF5),
            primaryContainer = Color(0xFFE3DBFF),
            secondary = Color(0xFFF06292),
            secondaryContainer = Color(0xFFF3D9EA),
            tertiary = Color(0xFFFF8A65),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF7F2FF),
            surfaceContainer = Color(0xFFF1EAFB),
            surfaceContainerHigh = Color(0xFFE8DEF9),
            surfaceContainerHighest = Color(0xFFDDD1F5)
        )
    ) {
        Box(modifier = Modifier.width(960.dp).height(240.dp)) {
            DrivingWelcomeBackground(
                modifier = Modifier.fillMaxSize(),
                animate = false
            )
        }
    }
}
