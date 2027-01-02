package com.pixel.player.desktop.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a control looks like under the pointer and while it is held down. */
enum class Feedback {
    /** A button with words: its ends close in, and its content gets a little smaller. */
    Pill,

    /** A button that is only an icon: its circle turns into a soft square. */
    Icon,

    /** A line of a list or a menu: only its fill changes. */
    Row,

    /** A cover: all of it gets a little smaller. Hover is up to the content. */
    Art,

    /** The content shows all of it, by the [Contact] that it shares with the control. */
    None,
}

/**
 * How far a control is hovered, pressed and focused, for whoever draws it. Read it in draw lambdas.
 * Give one to a control to draw its shape somewhere else, as a group of buttons does.
 */
@Stable
class Contact {
    private val over = AnimatedFloat(0f)
    private val pressed = AnimatedFloat(0f)
    private val shaded = AnimatedFloat(0f)
    private val ringed = AnimatedFloat(0f)

    /** The lighter fill, from 0 to 1. [shade] takes its place. */
    val hover: Float get() = over.value * (1f - shaded.value)

    /** The shape, from 0 at rest to 1. Goes a little below 0 on the way back. */
    val press: Float get() = pressed.value

    /** The darker fill, from 0 to 1. */
    val shade: Float get() = shaded.value

    /** The focus ring, from 0 to 1. */
    val ring: Float get() = ringed.value

    var isDown: Boolean by mutableStateOf(false)
        private set

    /** How often the control was used. Tells one that changed by itself from one that was clicked. */
    internal var clicks = 0

    internal fun hover(scope: CoroutineScope, isOver: Boolean) =
        over.animateTo(scope, if (isOver) 1f else 0f, if (isOver) Motion.react else Motion.fade(HOVER_OUT))

    internal fun press(scope: CoroutineScope, isDown: Boolean) {
        if (this.isDown == isDown) return
        this.isDown = isDown
        pressed.animateTo(scope, if (isDown) 1f else 0f, if (isDown) Motion.enter(PRESS) else Motion.shapeBack)
        if (isDown) shaded.snapTo(1f) else shaded.animateTo(scope, 0f, Motion.react)
    }

    /** For a click without a press, such as one by a screen reader: seen, but not waited for. */
    internal fun tap(scope: CoroutineScope) {
        press(scope, true)
        scope.launch {
            delay(TAP)
            press(scope, false)
        }
    }

    internal fun ring(scope: CoroutineScope, isFocused: Boolean) {
        ringed.snapTo(1f)
        if (!isFocused) ringed.animateTo(scope, 0f, Motion.fade(RING_OUT))
    }

    /** At rest at once, for a control that is taken away. */
    internal fun reset() {
        listOf(over, pressed, shaded, ringed).forEach { it.snapTo(0f) }
        isDown = false
    }

    private companion object {
        const val PRESS = 65
        const val HOVER_OUT = 90
        const val RING_OUT = 70
        const val TAP = 55L
    }
}
