package com.lostf1sh.pixelplayeross.presentation.components.player.seekbar

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import kotlin.math.roundToInt

/**
 * Normalized seek bar progress. Non-finite input reads as 0 so one bad value can't poison drawing.
 */
internal fun normalizedSeekValue(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

/**
 * Touch and accessibility handling shared by the bar-style seek bars: a press or drag anywhere on
 * the bar seeks, [onValueChange] follows the finger and [onValueCommit] fires once per gesture,
 * also when the gesture is torn down without an up event, so callers never stay latched in a
 * "scrubbing" state. [onInteractionChange] reports whether a finger is down. The track spans the
 * full width minus [edgePaddingPx] on each side; it is never mirrored.
 */
@Composable
internal fun seekbarInputModifier(
    value: () -> Float,
    enabled: Boolean,
    edgePaddingPx: Float,
    semanticsLabel: String?,
    onValueChange: (Float) -> Unit,
    onValueCommit: (Float) -> Unit,
    onInteractionChange: (Boolean) -> Unit
): Modifier {
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueCommit by rememberUpdatedState(onValueCommit)
    val latestOnInteractionChange by rememberUpdatedState(onInteractionChange)
    // Semantics only need percent steps; reading the raw value would invalidate them every sample.
    val semanticValue: State<Float> = remember {
        derivedStateOf { (normalizedSeekValue(latestValue()) * 100f).roundToInt() / 100f }
    }

    return Modifier
        .clearAndSetSemantics {
            if (!semanticsLabel.isNullOrBlank()) contentDescription = semanticsLabel
            progressBarRangeInfo = ProgressBarRangeInfo(current = semanticValue.value, range = 0f..1f, steps = 0)
            if (enabled) {
                setProgress { requested ->
                    val coerced = requested.coerceIn(0f, 1f)
                    latestOnValueChange(coerced)
                    latestOnValueCommit(coerced)
                    true
                }
            }
        }
        .pointerInput(enabled, edgePaddingPx) {
            if (!enabled) return@pointerInput

            fun valueForX(x: Float): Float {
                val padding = edgePaddingPx.coerceIn(0f, size.width / 2f)
                val width = (size.width - 2f * padding).coerceAtLeast(1f)
                return ((x - padding) / width).coerceIn(0f, 1f)
            }

            awaitEachGesture {
                var pendingValue: Float? = null
                var committed = false
                try {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    latestOnInteractionChange(true)
                    down.consume()
                    var current = valueForX(down.position.x)
                    pendingValue = current
                    latestOnValueChange(current)

                    var pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                            ?: event.changes.firstOrNull { it.pressed }
                            ?: break
                        pointerId = change.id
                        change.consume()
                        if (!change.pressed) break
                        if (change.position != change.previousPosition) {
                            current = valueForX(change.position.x)
                            pendingValue = current
                            latestOnValueChange(current)
                        }
                    }
                    committed = true
                    latestOnValueCommit(current)
                } finally {
                    latestOnInteractionChange(false)
                    if (!committed) pendingValue?.let { latestOnValueCommit(it) }
                }
            }
        }
}
