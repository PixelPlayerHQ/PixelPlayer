package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.producer
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** How one of two contents comes or goes: [x] towards the end of a line and [y] down from its place, and clear. */
@Immutable
class Passage(val x: Dp = 0.dp, val y: Dp = 0.dp, val move: () -> FiniteAnimationSpec<Float>, val fade: () -> FiniteAnimationSpec<Float>)

/** How one content takes the place of another one. */
@Immutable
class SwapMotion(val leave: Passage, val come: Passage) {
    companion object {
        /** Between pages that stand side by side, such as Songs and Albums. */
        val Peer = SwapMotion(
            Passage(move = { Motion.exit(70) }, fade = { Motion.exit(70).orFade(70) }),
            Passage(y = 5.dp, move = { Motion.enter(110, after = 65) }, fade = { Motion.fade(110, after = 65) }),
        )

        /** To what is inside of the page before, and forward in the history. */
        val Deeper = history(1)
        val Back = history(-1)

        /** Around a cover that flies from the one to the other. */
        val Flight = SwapMotion(
            Passage(move = { Motion.fade(100) }, fade = { Motion.fade(100) }),
            Passage(move = { Motion.fade(160) }, fade = { Motion.fade(160, after = 65) }),
        )
        val FlightBack = SwapMotion(
            Passage(move = { Motion.fade(100) }, fade = { Motion.fade(100) }),
            Passage(move = { Motion.fade(130) }, fade = { Motion.fade(130, after = 55) }),
        )

        /** For a small thing that takes the place of another one. */
        val Dissolve = SwapMotion(
            Passage(move = { Motion.fade(75) }, fade = { Motion.fade(75) }),
            Passage(move = { Motion.fade(75) }, fade = { Motion.fade(75) }),
        )

        /** Other results for other words in the same place. */
        val Results = SwapMotion(
            Passage(move = { Motion.fade(55) }, fade = { Motion.fade(55) }),
            Passage(move = { Motion.fade(85) }, fade = { Motion.fade(85, after = 40) }),
        )

        private fun history(sign: Int) = SwapMotion(
            Passage(x = -10.dp * sign, move = { Motion.exit(105) }, fade = { Motion.exit(105).orFade(105) }),
            Passage(x = 22.dp * sign, move = { Motion.move(195) }, fade = { Motion.fade(140, after = 35) }),
        )

        /** Opacity still changes softly where everything else jumps. */
        private fun FiniteAnimationSpec<Float>.orFade(ms: Int) = if (Motion.isReduced) Motion.fade(ms) else this
    }
}

/**
 * Shows [target]. Another one comes in as [motion] says while the one before goes, drawn below it and
 * out of reach. Both are measured once, in their place. What [content] shows has to come from its
 * parameter, as it is called for both. What it remembers is kept under [keyOf] while it is shown.
 * Anything large needs the plain [ground] that it lies on, see [veiled].
 */
@Composable
fun <T> Swap(
    target: T,
    motion: (from: T, to: T) -> SwapMotion,
    modifier: Modifier = Modifier,
    keyOf: (T) -> Any? = { it },
    ground: ColorRole? = null,
    content: @Composable (T) -> Unit,
) {
    val color = ground?.producer()
    SwapParts(target, motion, modifier, keyOf) { value, light, lightAlone ->
        Box(if (color == null) Modifier.graphicsLayer { alpha = light() } else Modifier.veiled(color, light = lightAlone)) { content(value) }
    }
}

/**
 * A [Swap] whose [content] fades its parts by itself, with its light: that of an opacity, and the one
 * for [veiled], where only the brighter one of both contents can be seen.
 */
@Composable
internal fun <T> SwapParts(
    target: T,
    motion: (from: T, to: T) -> SwapMotion,
    modifier: Modifier = Modifier,
    keyOf: (T) -> Any? = { it },
    content: @Composable (value: T, light: () -> Float, lightAlone: () -> Float) -> Unit,
) {
    val state = remember { SwapState(target, keyOf(target)) }
    state.show(target, keyOf(target), motion)
    LaunchedEffect(state.current) { state.run() }
    Layout(
        content = {
            for (one in listOfNotNull(state.leaving, state.current)) key(one.key) {
                val isLeaving = one !== state.current
                Box((if (isLeaving) Modifier.clearAndSetSemantics {} else Modifier).passing(one, isLeaving)) {
                    content(one.value, { one.light.value }, { state.lightAlone(one) })
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        // What is beside it gets its place for the new one at once.
        val placeables = measurables.map { it.measure(constraints) }
        val current = placeables.last()
        layout(current.width, current.height) { placeables.forEach { it.placeRelative(0, 0) } }
    }
}

@Stable
private class SwapState<T>(target: T, key: Any?) {
    var current: Passenger<T> by mutableStateOf(Passenger(key, target, 1f))
        private set
    var leaving: Passenger<T>? by mutableStateOf(null)
        private set
    private var motion: SwapMotion? = null

    fun show(target: T, key: Any?, motionOf: (T, T) -> SwapMotion) {
        if (key == current.key) {
            current.value = target
            return
        }
        val motion = motionOf(current.value, target)
        val before = leaving
        leaving = current
        // One that is still on its way out turns round.
        current = if (before?.key == key) before!!.also { it.value = target } else Passenger(key, target, 0f).also { it.away.snapTo(1f) }
        current.passage = motion.come
        this.motion = motion
    }

    fun lightAlone(one: Passenger<T>): Float {
        val other = (if (one === current) leaving else current) ?: return one.light.value
        val isBrighter = if (one === current) one.light.value > other.light.value else one.light.value >= other.light.value
        return if (isBrighter) one.light.value else 0f
    }

    suspend fun run() {
        val motion = motion ?: return
        coroutineScope {
            leaving?.let { old ->
                old.passage = motion.leave
                launch { old.away.animateTo(1f, motion.leave.move()) }
                launch {
                    old.light.animateTo(0f, motion.leave.fade())
                    leaving = null
                }
            }
            launch { current.away.animateTo(0f, motion.come.move()) }
            launch { current.light.animateTo(1f, motion.come.fade()) }
        }
    }
}

@Stable
private class Passenger<T>(val key: Any?, value: T, light: Float) {
    var value: T by mutableStateOf(value)
    var passage: Passage? by mutableStateOf(null)

    /** 0 in its place, 1 as far from it as [passage] says. */
    val away = AnimatedFloat(0f)
    val light = AnimatedFloat(light)

    fun finish() {
        away.snapTo(0f)
        light.snapTo(1f)
    }
}

private fun Modifier.passing(passenger: Passenger<*>, isLeaving: Boolean) = this then PassingElement(passenger, isLeaving)

private data class PassingElement(val passenger: Passenger<*>, val isLeaving: Boolean) : ModifierNodeElement<PassingNode>() {
    override fun create() = PassingNode(passenger, isLeaving)
    override fun update(node: PassingNode) {
        node.passenger = passenger
        node.isLeaving = isLeaving
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "passing"
    }
}

/** A layer only on the way, and no way for the pointer into what is leaving. */
private class PassingNode(var passenger: Passenger<*>, var isLeaving: Boolean) : Modifier.Node(), LayoutModifierNode, PointerInputModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        val forward = layoutDirection.forward
        return layout(placeable.width, placeable.height) {
            val passenger = passenger
            if (passenger.away.value == 0f) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    val passage = passenger.passage
                    translationX = (passage?.x ?: 0.dp).toPx() * passenger.away.value * forward
                    translationY = (passage?.y ?: 0.dp).toPx() * passenger.away.value
                }
            }
        }
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Initial) return
        when {
            isLeaving -> pointerEvent.changes.forEach { it.consume() }
            // Whoever uses it already gets it in its place at once.
            pointerEvent.type == PointerEventType.Press || pointerEvent.type == PointerEventType.Scroll -> passenger.finish()
        }
    }

    override fun onCancelPointerInput() = Unit
}
