package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.producer
import kotlinx.coroutines.CoroutineScope

/** On or off. A click or a drag over its middle changes it. [size] keeps the proportions of 50 to 30. */
@Composable
fun Switch(
    isOn: Boolean,
    label: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    size: DpSize = DpSize(50.dp, 30.dp),
    isEnabled: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val contact = remember { Contact() }
    val knob = remember { SwitchKnob(isOn) }
    var isDragged by remember { mutableStateOf(false) }
    val isOnNow by rememberUpdatedState(isOn)
    val toggle by rememberUpdatedState(onToggle)
    val isMirrored = LocalLayoutDirection.current.isMirrored
    LaunchedEffect(isOn) { knob.goTo(scope, isOn) }
    LaunchedEffect(contact.isDown || isDragged) { knob.stretch(scope, contact.isDown || isDragged) }
    val track = fadingColor(if (isOn) ColorRole.Primary else ColorRole.Raised)
    val thumb = fadingColor(if (isOn) ColorRole.OnPrimary else ColorRole.Muted)
    val ink = ColorRole.Ink.producer()
    val primary = ColorRole.Primary.producer()
    Spacer(
        modifier
            .size(size)
            .control(onToggle, ink, label, role = Role.Switch, isEnabled = isEnabled, feedback = Feedback.None, contact = contact)
            .semantics { toggleableState = if (isOn) ToggleableState.On else ToggleableState.Off }
            .pointerInput(isEnabled, isMirrored) {
                if (!isEnabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                    isDragged = true
                    fun follow(x: Float) {
                        val share = x / this.size.width
                        knob.follow(((if (isMirrored) 1f - share else share) * 50f - 15f) / 20f)
                    }
                    follow(start.position.x)
                    val isReleased = horizontalDrag(start.id) { change ->
                        change.consume()
                        follow(change.position.x)
                    }
                    isDragged = false
                    val isBeyond = (knob.place > 0.5f) != isOnNow
                    if (isReleased && isBeyond) toggle() else knob.goTo(scope, isOnNow)
                }
            }
            .drawBehind {
                val round = CornerRadius(this.size.height / 2)
                drawRoundRect(track(), cornerRadius = round)
                drawRoundRect(ink(), cornerRadius = round, alpha = HOVER_ALPHA * contact.hover)
                drawRoundRect(Color.Black, cornerRadius = round, alpha = PRESS_ALPHA * contact.shade)
                with(knob) { draw(thumb(), primary()) }
                if (contact.ring > 0f) {
                    val inset = 1.dp.toPx()
                    drawRoundRect(
                        primary(),
                        Offset(-inset * 3, -inset * 3),
                        Size(this.size.width + inset * 6, this.size.height + inset * 6),
                        CornerRadius(round.x + inset * 3),
                        Stroke(inset * 2),
                        alpha = contact.ring,
                    )
                }
            },
    )
}

/** All sizes are those of a switch that is 50 wide. */
private class SwitchKnob(isOn: Boolean) {
    private val position = AnimatedFloat(if (isOn) 1f else 0f)
    private val width = AnimatedFloat(0f)
    private val check = AnimatedFloat(if (isOn) 1f else 0f)
    val place get() = position.value

    fun goTo(scope: CoroutineScope, isOn: Boolean) {
        val target = if (isOn) 1f else 0f
        position.animateTo(scope, target, Motion.travel)
        check.animateTo(scope, target, if (isOn) Motion.move(105) else Motion.exit(75))
    }

    fun stretch(scope: CoroutineScope, isDown: Boolean) =
        width.animateTo(scope, if (isDown) 1f else 0f, if (isDown) Motion.enter(65) else Motion.move(120))

    fun follow(fraction: Float) = position.snapTo(fraction.coerceIn(0f, 1f))

    fun DrawScope.draw(thumb: Color, mark: Color) {
        val unit = size.width / 50f
        val centre = 15f + 20f * position.value
        // Wider towards the other end.
        val left = (centre - 11f - 6f * width.value * position.value).coerceAtLeast(4f)
        val right = (centre + 11f + 6f * width.value * (1f - position.value)).coerceAtMost(46f)
        drawRoundRect(
            thumb,
            Offset(fromStart(left * unit, (right - left) * unit), 4f * unit),
            Size((right - left) * unit, 22f * unit),
            CornerRadius(11f * unit),
        )
        drawCheck(mark, 16f * unit, Offset(fromStart(((left + right) / 2 - 8f) * unit, 16f * unit), 7f * unit), check.value)
    }
}

/** The check in a square of [side], drawn from its start up to [fraction] of it. */
internal fun DrawScope.drawCheck(color: Color, side: Float, corner: Offset, fraction: Float) {
    if (fraction <= 0f) return
    val unit = side / 24f
    fun at(x: Float, y: Float) = corner + Offset(x * unit, y * unit)
    val start = at(4f, 12f)
    val turn = at(9.3f, 17.3f)
    val end = at(20f, 6.6f)
    val width = 2f * unit
    // The first stroke is a third of the way.
    val first = (fraction * 3f).coerceAtMost(1f)
    val second = ((fraction * 3f - 1f) / 2f).coerceIn(0f, 1f)
    drawLine(color, start, start + (turn - start) * first, width, StrokeCap.Round)
    if (second > 0f) drawLine(color, turn, turn + (end - turn) * second, width, StrokeCap.Round)
}
