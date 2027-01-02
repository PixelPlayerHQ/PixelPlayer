package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * How something over the window comes, [from] a part of its size and [fromY] below its place, and how
 * it goes. Times are milliseconds: first those of the movement, then those of the opacity.
 */
@Immutable
internal class FloatingMotion(
    val from: Float,
    val fromY: Dp,
    val come: Int,
    val light: Int,
    val to: Float,
    val go: Int,
    val dark: () -> FiniteAnimationSpec<Float>,
    /** What is below goes dark with it. */
    val hasShade: Boolean = false,
) {
    companion object {
        val Menu = FloatingMotion(0.96f, 0.dp, 135, 90, 0.98f, 85, { Motion.exit(85).orFade(85) })
        val Tip = FloatingMotion(1f, 2.dp, 80, 80, 1f, 55, { Motion.fade(55) })
        val Popover = FloatingMotion(0.94f, 0.dp, 145, 145, 0.98f, 90, { Motion.exit(90).orFade(90) })
        val Dialog = FloatingMotion(0.965f, 8.dp, 175, 115, 0.98f, 105, { Motion.exit(105).orFade(105) }, hasShade = true)
        val Notice = FloatingMotion(1f, 8.dp, 140, 95, 1f, 95, { Motion.fade(95) })

        /** What a drag picks up. */
        val Tag = FloatingMotion(0.982f, 3.dp, 95, 70, 1f, 75, { Motion.fade(75) })

        /** Opacity still changes softly where everything else jumps. */
        private fun FiniteAnimationSpec<Float>.orFade(ms: Int) = if (Motion.isReduced) Motion.fade(ms) else this
    }
}

/** One thing over the window, from when it opens until it is gone. */
@Stable
internal class Floating<out T>(val value: T, private val motion: FloatingMotion) {
    /** It is closed and only still to be seen. */
    var isLeaving by mutableStateOf(false)
    var hasFocus = false

    /** The point of it that stays where it is: the one next to what it belongs to. */
    var pivot by mutableStateOf(TransformOrigin.Center)

    private val scale = AnimatedFloat(if (Motion.isReduced) 1f else motion.from)
    private val y = AnimatedFloat(if (Motion.isReduced) 0f else motion.fromY.value)
    private val light = AnimatedFloat(0f)

    /** How dark what is below has become. */
    val shade = AnimatedFloat(0f)

    suspend fun move() = coroutineScope {
        val goal = if (isLeaving) 0f else 1f
        if (motion.hasShade) launch { shade.animateTo(goal, Motion.fade(if (isLeaving) 120 else 130)) }
        launch { light.animateTo(goal, if (isLeaving) motion.dark() else Motion.fade(motion.light)) }
        if (isLeaving) {
            if (!Motion.isReduced) launch { scale.animateTo(motion.to, Motion.exit(motion.go)) }
        } else {
            launch { scale.animateTo(1f, Motion.enter(motion.come)) }
            launch { y.animateTo(0f, Motion.enter(motion.come)) }
        }
    }

    /** Goes on the surface, after what puts it into its place. With [isUnrolled] its far edge comes last. */
    fun modifier(isUnrolled: Boolean = false): Modifier = Modifier
        .onFocusChanged { hasFocus = it.hasFocus }
        .inert(isLeaving)
        .graphicsLayer {
            alpha = light.value
            scaleX = scale.value
            scaleY = scale.value
            translationY = y.value.dp.toPx()
            transformOrigin = pivot
        }
        .then(if (isUnrolled) Modifier.unrolled() else Modifier)

    private fun Modifier.unrolled() = drawWithContent {
        val hidden = if (isLeaving) 0f else (1f - scale.value) / (1f - motion.from) * UNROLLED * size.height
        if (hidden <= 0f) return@drawWithContent drawContent()
        val room = ShadowRoom.toPx()
        val isUp = pivot.pivotFractionY > 0.5f
        clipRect(-room, if (isUp) hidden else -room, size.width + room, if (isUp) size.height + room else size.height - hidden) {
            this@drawWithContent.drawContent()
        }
    }

    /** [target] is the middle of what it belongs to, and [place] where it is itself. */
    fun growFrom(target: Offset, place: IntRect) {
        pivot = TransformOrigin(
            ((target.x - place.left) / place.width).coerceIn(0f, 1f),
            ((target.y - place.top) / place.height).coerceIn(0f, 1f),
        )
    }

    private companion object {
        /** How much of it isn't there at first. */
        const val UNROLLED = 0.2f
        val ShadowRoom = 44.dp
    }
}

/**
 * What to show for [target], null while there is nothing. Something that was closed stays until it is
 * out of sight. Another target takes the place of the one before at once.
 */
@Composable
internal fun <T : Any> rememberFloating(target: T?, motion: FloatingMotion): Floating<T>? {
    val shown = remember { mutableStateOf<Floating<T>?>(null) }
    val before = shown.value
    val current = when {
        target == null -> before?.also { it.isLeaving = true }
        before?.value == target -> before.also { it.isLeaving = false }
        else -> Floating(target, motion).also { shown.value = it }
    }
    if (current == null) return null
    val focus = LocalFocusManager.current
    LaunchedEffect(current, current.isLeaving) {
        if (current.isLeaving && current.hasFocus) focus.clearFocus()
        current.move()
        if (current.isLeaving) shown.value = null
    }
    return current
}

/** Takes the pointer from something that is on its way out. */
internal fun Modifier.inert(isInert: Boolean): Modifier = if (!isInert) {
    this
} else {
    clearAndSetSemantics {}.pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    }
}
