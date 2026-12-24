package com.pixel.player.presentation.components.player.seekbar

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** How far one press of an arrow key moves the bar. */
private const val KEY_STEP = 0.02f

/**
 * Normalized seek bar progress. Non-finite input reads as 0 so one bad value can't poison drawing.
 */
internal fun normalizedSeekValue(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

/**
 * Touch, keyboard and accessibility handling shared by the seek bars: a press or drag anywhere on
 * the bar seeks, and so do the left and right keys while it has the focus. [onValueChange] follows
 * the finger or the held key. Every gesture then ends with either [onValueCommit] or, when the
 * system or a new layout takes it away, [onValueCancel], so callers never stay latched in a
 * "scrubbing" state. [onInteractionChange] reports whether a gesture is running. The track spans
 * the full width minus [edgePaddingPx] on each side; it is never mirrored.
 */
@Composable
internal fun Modifier.seekbarInput(
    value: () -> Float,
    enabled: Boolean,
    edgePaddingPx: Float,
    semanticsLabel: String?,
    focusColor: Color,
    onValueChange: (Float) -> Unit,
    onValueCommit: (Float) -> Unit,
    onValueCancel: () -> Unit,
    onInteractionChange: (Boolean) -> Unit
): Modifier {
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueCommit by rememberUpdatedState(onValueCommit)
    val latestOnValueCancel by rememberUpdatedState(onValueCancel)
    val latestOnInteractionChange by rememberUpdatedState(onInteractionChange)
    // Semantics only need percent steps; reading the raw value would invalidate them every sample.
    val semanticValue: State<Float> = remember {
        derivedStateOf { (normalizedSeekValue(latestValue()) * 100f).roundToInt() / 100f }
    }
    val inputModeManager = LocalInputModeManager.current
    var isFocused by remember { mutableStateOf(false) }
    val keySeek = remember {
        KeySeek(
            value = { normalizedSeekValue(latestValue()) },
            onMove = {
                latestOnInteractionChange(true)
                latestOnValueChange(it)
            },
            onEnd = { released ->
                latestOnInteractionChange(false)
                if (released != null) latestOnValueCommit(released) else latestOnValueCancel()
            }
        )
    }
    DisposableEffect(keySeek) { onDispose { keySeek.cancel() } }

    return this
        .onFocusChanged {
            isFocused = it.isFocused
            if (!it.isFocused) keySeek.cancel()
        }
        .onKeyEvent { enabled && keySeek.onKeyEvent(it) }
        // A touch must not leave the focus ring behind.
        .focusProperties { canFocus = inputModeManager.inputMode != InputMode.Touch }
        .focusable(enabled)
        .drawWithContent {
            drawContent()
            if (isFocused) drawFocusRing(focusColor)
        }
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
                val down = awaitFirstDown(requireUnconsumed = false)
                var isReleased = false
                try {
                    latestOnInteractionChange(true)
                    down.consume()
                    var current = valueForX(down.position.x)
                    latestOnValueChange(current)

                    var pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                            ?: event.changes.firstOrNull { it.pressed }
                            ?: break
                        pointerId = change.id
                        if (!change.pressed) {
                            // When the system takes the touch over, as for a back gesture from the
                            // edge, the release arrives consumed.
                            isReleased = !change.isConsumed
                            change.consume()
                            break
                        }
                        change.consume()
                        if (change.position != change.previousPosition) {
                            current = valueForX(change.position.x)
                            latestOnValueChange(current)
                        }
                    }
                    if (isReleased) latestOnValueCommit(current)
                } finally {
                    latestOnInteractionChange(false)
                    if (!isReleased) latestOnValueCancel()
                }
            }
        }
}

/**
 * Seeking with the arrow keys. A held key repeats, so the bar moves with every press and playback
 * follows once, when the key is let go.
 */
private class KeySeek(
    private val value: () -> Float,
    private val onMove: (Float) -> Unit,
    /** Gets the place to seek to, or null when the key wasn't let go on the bar. */
    private val onEnd: (Float?) -> Unit
) {
    private var target: Float? = null

    fun onKeyEvent(event: KeyEvent): Boolean {
        val step = when (event.key) {
            Key.DirectionRight -> KEY_STEP
            Key.DirectionLeft -> -KEY_STEP
            else -> return false
        }
        when (event.type) {
            KeyEventType.KeyDown -> {
                if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
                val next = ((target ?: value()) + step).coerceIn(0f, 1f)
                target = next
                onMove(next)
            }
            KeyEventType.KeyUp -> end(released = true)
        }
        return true
    }

    fun cancel() = end(released = false)

    private fun end(released: Boolean) {
        val reached = target ?: return
        target = null
        onEnd(reached.takeIf { released })
    }
}

private fun ContentDrawScope.drawFocusRing(color: Color) {
    val outset = 4.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(-outset, -outset),
        size = Size(size.width + 2 * outset, size.height + 2 * outset),
        cornerRadius = CornerRadius(8.dp.toPx()),
        style = Stroke(2.dp.toPx())
    )
}
