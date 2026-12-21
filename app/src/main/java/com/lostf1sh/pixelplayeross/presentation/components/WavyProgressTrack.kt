package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.fastCoerceIn
import com.lostf1sh.pixelplayeross.presentation.utils.rememberLoopingPhase
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val AmplitudeDurationMillis = 500
private val WaveGrowSpec =
    tween<Float>(AmplitudeDurationMillis, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
private val WaveFlattenSpec =
    tween<Float>(AmplitudeDurationMillis, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))

/**
 * Looks and moves like Material's determinate `LinearWavyProgressIndicator` (material3
 * 1.5.0-beta02) for a round-capped [stroke] in a left-to-right layout, except that the wave
 * travels on decorative frames. Material moves its wave on every vsync, with no way to slow the
 * updates down, which kept the player drawing at the display's full refresh rate.
 *
 * Only the wave's travel is paced: [progress], [gapSize] and the wave growing or flattening are
 * drawn as often as they change. Once the wave is flat nothing here runs.
 *
 * @param isWaving whether the bar waves; it still lies flat while [progress] is 0.
 * @param gapSize space between the bar and the track, not counting their caps.
 */
@Composable
internal fun WavyProgressTrack(
    progress: () -> Float,
    isWaving: Boolean,
    gapSize: () -> Dp,
    color: Color,
    trackColor: Color,
    stroke: Stroke,
    stopSize: Dp,
    wavelength: Dp,
    waveSpeed: Dp,
    modifier: Modifier = Modifier,
) {
    val latestProgress by rememberUpdatedState(progress)
    val latestIsWaving by rememberUpdatedState(isWaving)
    val amplitudeTarget = remember {
        derivedStateOf { if (latestIsWaving && latestProgress() > 0f) 1f else 0f }
    }
    val amplitude = remember { Animatable(amplitudeTarget.value) }
    LaunchedEffect(amplitude) {
        // Not collectLatest: Material lets a running change finish before it starts the next one.
        snapshotFlow { amplitudeTarget.value }.collect { target ->
            if (target != amplitude.targetValue) {
                amplitude.animateTo(target, if (target > amplitude.value) WaveGrowSpec else WaveFlattenSpec)
            }
        }
    }

    val hasWave by remember { derivedStateOf { amplitude.value > 0f } }
    val phase = rememberLoopingPhase(
        running = hasWave,
        periodMillis = (wavelength / waveSpeed * 1000f).roundToInt(),
    )

    // Read while drawing, so that the player's colour transitions don't rebuild the wave below.
    val latestColor by rememberUpdatedState(color)
    val latestTrackColor by rememberUpdatedState(trackColor)

    Spacer(
        modifier
            .height(WavyProgressIndicatorDefaults.LinearContainerHeight)
            .clipToBounds()
            .drawWithCache {
                val centerY = size.height / 2f
                val capWidth = stroke.width / 2f
                val wavelengthPx = wavelength.toPx()
                val maxDotSize = min(stroke.width, stopSize.toPx())
                val dotInset = if (maxDotSize == stroke.width) 0f else stroke.width / 4f

                val fullWave = fullWavePath(size, wavelengthPx, stroke.width)
                val waveMeasure = PathMeasure().apply { setPath(fullWave, forceClosed = false) }
                // The measure works in distance along the wave, everything else in x.
                val waveLengthPerPx = waveMeasure.length / fullWave.getBounds().width
                val barPath = Path()
                val barMatrix = Matrix()

                onDrawBehind {
                    val barProgress = progress().fastCoerceIn(0f, 1f)
                    val barEnd = barProgress * size.width
                    // Keeps the caps inside the bounds.
                    val barHead = barEnd.fastCoerceIn(capWidth, size.width - capWidth)

                    // The gap opens only as the bar grows out of the start of the track.
                    val trackOffset =
                        if (barEnd < capWidth) 0f else min(barEnd - capWidth, gapSize().toPx()) + capWidth * 2f
                    val trackStart = barHead + trackOffset
                    val trackEnd = size.width - capWidth
                    if (trackEnd > trackStart) {
                        drawLine(
                            color = latestTrackColor,
                            start = Offset(trackStart, centerY),
                            end = Offset(trackEnd, centerY),
                            strokeWidth = stroke.width,
                            cap = stroke.cap,
                        )
                    }

                    // Up to its first cap the bar has no length. Material draws nothing then, while
                    // a zero-length line would leave its round caps behind as a dot.
                    if (barHead > capWidth) {
                        val waveAmplitude = amplitude.value
                        barPath.rewind()
                        if (waveAmplitude == 0f) {
                            barPath.moveTo(capWidth, centerY)
                            barPath.lineTo(barHead, centerY)
                        } else {
                            // Cut the bar out of the full wave further along as the phase advances,
                            // then slide it back into place and squash it to the amplitude.
                            val shift = phase.floatValue * wavelengthPx
                            waveMeasure.getSegment(
                                startDistance = (capWidth + shift) * waveLengthPerPx,
                                stopDistance = (barHead + shift) * waveLengthPerPx,
                                destination = barPath,
                            )
                            barMatrix.reset()
                            barMatrix.translate(x = -shift, y = (1f - waveAmplitude) * centerY)
                            barMatrix.scale(y = waveAmplitude)
                            barPath.transform(barMatrix)
                        }
                        drawPath(path = barPath, color = latestColor, style = stroke)
                    }

                    // The dot at the end of the track shrinks away as the bar reaches it.
                    var dotSize = maxDotSize
                    var dotX = size.width - maxDotSize - dotInset
                    val barCapEnd = barEnd + capWidth
                    if (dotX <= barCapEnd) {
                        dotSize = max(0f, maxDotSize - (barCapEnd - dotX))
                        dotX = barCapEnd
                    }
                    if (dotSize > 0f) {
                        drawCircle(
                            color = latestColor,
                            radius = dotSize / 2f,
                            center = Offset(dotX + dotSize / 2f, centerY),
                        )
                    }
                }
            }
    )
}

/**
 * A wave at full amplitude across [size] and at least one more wavelength, so that a bar of any
 * length can be cut out of it at any phase.
 */
private fun fullWavePath(size: Size, wavelength: Float, strokeWidth: Float): Path {
    val centerY = size.height / 2f
    val halfWavelength = wavelength / 2f
    // A quadratic curve peaks at half the height of its control point, so the stroke's edge just
    // touches the bounds.
    var controlHeight = size.height - strokeWidth
    val path = Path()
    path.moveTo(0f, centerY)
    var x = halfWavelength
    while (x <= size.width + wavelength * 2f) {
        path.quadraticTo(x - halfWavelength / 2f, centerY + controlHeight, x, centerY)
        x += halfWavelength
        controlHeight = -controlHeight
    }
    return path
}
