package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import com.lostf1sh.pixelplayeross.presentation.utils.LocalAppHapticsConfig
import com.lostf1sh.pixelplayeross.presentation.utils.performAppCompatHapticFeedback
import kotlin.math.*

/** Haptic resolution of [WavyArcSlider]: one tick per 1% of the value range. */
private const val HAPTIC_STEPS_PER_RANGE = 100f

/**
 * Maps [value] onto a 0..100 step index within [range] so haptics tick at most once per 1% of the
 * range, independent of how wide the range is (the EQ knobs span 0..1000).
 */
internal fun wavyArcHapticStep(value: Float, range: ClosedFloatingPointRange<Float>): Int {
    val span = range.endInclusive - range.start
    if (span <= 0f) return 0
    return (((value - range.start) / span) * HAPTIC_STEPS_PER_RANGE).roundToInt()
}

@Composable
fun WavyArcSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    activeTrackColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    trackThickness: Dp = 4.dp,
    thumbSize: Dp = 16.dp, 
    waveAmplitude: Dp = 2.dp,
    waveLength: Dp = 20.dp,
    startAngle: Float = 135f,
    sweepAngle: Float = 270f
) {
    val density = LocalDensity.current
    val view = LocalView.current
    // pointerInput below is not keyed on the config, so read the latest value inside the gesture.
    val appHapticsConfig by rememberUpdatedState(LocalAppHapticsConfig.current)
    
    val trackThicknessPx = with(density) { trackThickness.toPx() }
    val thumbSizePx = with(density) { thumbSize.toPx() }
    val waveAmplitudePx = with(density) { waveAmplitude.toPx() }
    val waveLengthPx = with(density) { waveLength.toPx() }
    val thumbRadius = thumbSizePx / 2
    
    val normalizedValue = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
    
    val phaseShift = 0f
    
    var isInteracting by remember { mutableStateOf(false) }
    val thumbScaleState = animateFloatAsState(
        targetValue = if (isInteracting) 1.2f else 1f,
        label = "ThumbScale"
    )
    val trackStroke = remember(trackThicknessPx) {
        Stroke(width = trackThicknessPx, cap = StrokeCap.Round)
    }
    val wavePath = remember { Path() }

    var lastHapticStep by remember(valueRange) { mutableIntStateOf(wavyArcHapticStep(value, valueRange)) }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val minDim = min(width, height)
        
        val arcDiameter = minDim - thumbSizePx * 2 - waveAmplitudePx * 2
        val arcRadius = arcDiameter / 2
        val arcCenter = Offset(width / 2, height / 2)

        fun mapTouchToValue(touchPoint: Offset): Float {
            val dx = touchPoint.x - arcCenter.x
            val dy = touchPoint.y - arcCenter.y
            var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
            if (angle < 0f) angle += 360f

            var relativeAngle = angle - startAngle
            if (relativeAngle < 0f) relativeAngle += 360f

            if (relativeAngle > sweepAngle) {
                val halfDeadZone = (360f - sweepAngle).coerceAtLeast(0f) / 2f
                relativeAngle = if (relativeAngle < sweepAngle + halfDeadZone) sweepAngle else 0f
            }

            val progress = if (sweepAngle == 0f) 0f else (relativeAngle / sweepAngle).coerceIn(0f, 1f)
            return valueRange.start + progress * (valueRange.endInclusive - valueRange.start)
        }
        
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(enabled, view, valueRange.start, valueRange.endInclusive, startAngle, sweepAngle, arcCenter) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                        isInteracting = true
                        down.consume()

                        fun dispatchValue(point: Offset, forceHaptic: Boolean = false) {
                            val newValue = mapTouchToValue(point)
                            onValueChange(newValue)
                            val newStep = wavyArcHapticStep(newValue, valueRange)
                            if (forceHaptic || newStep != lastHapticStep) {
                                performAppCompatHapticFeedback(
                                    view,
                                    appHapticsConfig,
                                    HapticFeedbackConstantsCompat.CLOCK_TICK
                                )
                                lastHapticStep = newStep
                            }
                        }

                        dispatchValue(down.position, forceHaptic = true)

                        var activePointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val pointerChange = event.changes.firstOrNull { it.id == activePointerId }
                                ?: event.changes.firstOrNull { it.pressed }?.also { activePointerId = it.id }
                                ?: break

                            if (!pointerChange.pressed) {
                                pointerChange.consume()
                                break
                            }

                            pointerChange.consume()
                            dispatchValue(pointerChange.position)
                        }

                        isInteracting = false
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
        ) {
            val activeSweep = sweepAngle * normalizedValue
            
            if (activeSweep < sweepAngle) {
                drawArc(
                    color = inactiveTrackColor,
                    startAngle = startAngle + activeSweep,
                    sweepAngle = sweepAngle - activeSweep,
                    useCenter = false,
                    style = trackStroke,
                    topLeft = Offset(arcCenter.x - arcRadius, arcCenter.y - arcRadius),
                    size = Size(arcDiameter, arcDiameter)
                )
            }
            
            if (activeSweep > 0) {
                wavePath.rewind()
                
                val steps = (activeSweep * 2).toInt().coerceAtLeast(10)
                val angleStep = activeSweep / steps
                
                var firstPointSet = false
                
                for (i in 0..steps) {
                    val currentAngleDeg = startAngle + (i * angleStep)
                    val currentAngleRad = Math.toRadians(currentAngleDeg.toDouble())
                    
                    val angleFromStartRad = Math.toRadians((i * angleStep).toDouble())
                    val distanceAlongArc = arcRadius * angleFromStartRad
                    
                    val k = (2 * PI) / waveLengthPx
                    val h = if (enabled) waveAmplitudePx * sin(k * distanceAlongArc + phaseShift) else 0.0
                    
                    val r = arcRadius + h
                    
                    val x = arcCenter.x + r * cos(currentAngleRad)
                    val y = arcCenter.y + r * sin(currentAngleRad)
                    
                    if (!firstPointSet) {
                        wavePath.moveTo(x.toFloat(), y.toFloat())
                        firstPointSet = true
                    } else {
                        wavePath.lineTo(x.toFloat(), y.toFloat())
                    }
                }
                
                drawPath(
                    path = wavePath,
                    color = activeTrackColor,
                    style = trackStroke
                )
            }
            
            val thumbAngleDeg = startAngle + activeSweep
            val thumbAngleRad = Math.toRadians(thumbAngleDeg.toDouble())
            val thumbX = arcCenter.x + arcRadius * cos(thumbAngleRad)
            val thumbY = arcCenter.y + arcRadius * sin(thumbAngleRad)
            
            drawCircle(
                color = thumbColor,
                radius = thumbRadius * thumbScaleState.value,
                center = Offset(thumbX.toFloat(), thumbY.toFloat())
            )
        }
    }
}
