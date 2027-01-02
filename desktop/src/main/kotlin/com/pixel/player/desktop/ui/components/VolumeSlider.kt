package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.isCommandPressed

/** A straight slider for [volume], 0..1, or for anything else with a [label] of its own. The caller gives the width. */
@Composable
fun VolumeSlider(
    volume: Float,
    onChange: (Float) -> Unit,
    color: ColorProducer,
    modifier: Modifier = Modifier,
    label: String = Strings.Volume,
    keyStep: Float = 0.05f,
) {
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val isHovered by interactions.collectIsHoveredAsState()
    var isHeld by remember { mutableStateOf(false) }
    val thumbSize = animateFloatAsState(
        (if (isHeld) HELD_THUMB else if (isHovered) HOVERED_THUMB else THUMB).value,
        if (isHovered || isHeld) Motion.react else Motion.travel,
    )
    // A click or a key sends it there, a drag takes it along.
    val shown = remember { AnimatedFloat(volume) }
    var isDragged by remember { mutableStateOf(false) }
    LaunchedEffect(volume) { if (isDragged) shown.snapTo(volume) else shown.animateTo(volume, Motion.move(105)) }
    val inputMode = LocalInputModeManager.current
    val isMirrored = LocalLayoutDirection.current.isMirrored
    val change by rememberUpdatedState(onChange)
    Spacer(
        modifier
            .height(24.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(volume, 0f..1f)
                setProgress {
                    change(it)
                    true
                }
            }
            .onKeyEvent { event ->
                val delta = when (event.key) {
                    Key.DirectionDown -> -keyStep
                    Key.DirectionUp -> keyStep
                    Key.DirectionLeft -> if (isMirrored) keyStep else -keyStep
                    Key.DirectionRight -> if (isMirrored) -keyStep else keyStep
                    else -> return@onKeyEvent false
                }
                if (event.isCommandPressed) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) change((volume + delta).coerceIn(0f, 1f))
                true
            }
            .hoverable(interactions)
            .focusable(interactionSource = interactions)
            .pointerInput(isMirrored) {
                val inset = THUMB.toPx() / 2
                fun volumeAt(x: Float) = (((if (isMirrored) size.width - x else x) - inset) / (size.width - inset * 2)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    isHeld = true
                    change(volumeAt(down.position.x))
                    drag(down.id) {
                        it.consume()
                        isDragged = true
                        change(volumeAt(it.position.x))
                    }
                    isHeld = false
                    isDragged = false
                }
            }
            .drawBehind {
                val tint = color()
                val height = 5.dp.toPx()
                val top = (size.height - height) / 2
                val inset = THUMB.toPx() / 2
                val filled = inset + shown.value * (size.width - inset * 2)
                val thumb = fromStart(filled, 0f)
                val radius = thumbSize.value.dp.toPx() / 2
                val corner = CornerRadius(height / 2)
                drawRoundRect(tint, Offset(0f, top), Size(size.width, height), corner, alpha = 0.23f)
                drawRoundRect(tint, Offset(fromStart(0f, filled), top), Size(filled, height), corner)
                drawCircle(tint, radius, Offset(thumb, size.height / 2))
                if (isFocused && inputMode.inputMode == InputMode.Keyboard) {
                    drawCircle(
                        tint,
                        radius + FOCUS_GAP.toPx() + 1.dp.toPx(),
                        Offset(thumb, size.height / 2),
                        style = Stroke(2.dp.toPx()),
                    )
                }
            },
    )
}

private val THUMB = 11.dp
private val HOVERED_THUMB = 13.dp
private val HELD_THUMB = 15.dp
