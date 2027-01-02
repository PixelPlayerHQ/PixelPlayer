package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** The one tooltip of the window. */
@Stable
class Tooltips {
    internal var current: Tooltip? by mutableStateOf(null)
        private set

    /** Where it is, in root coordinates. */
    internal var bounds: Rect by mutableStateOf(Rect.Zero)

    fun covers(place: Rect): Boolean = current != null && bounds.overlaps(place)

    /** What no tooltip may cover. */
    internal val obstacles = ArrayList<Anchor>()

    /** Shows [text] for [owner]. [isName] says that it is a name from the library in full. */
    fun show(owner: Any, text: String, anchor: Rect, isName: Boolean = false) {
        current = Tooltip(owner, text, anchor, isName)
    }

    /** Hides the tooltip if it is still the one of [owner]. */
    fun hide(owner: Any) {
        if (current?.owner === owner) current = null
    }

    /** When what it belongs to goes away below a pointer that stands still. */
    fun hide() {
        current = null
    }

    internal class Tooltip(val owner: Any, val text: String, val anchor: Rect, val isName: Boolean)

    companion object {
        const val DELAY_MS = 400L
    }
}

val LocalTooltips = staticCompositionLocalOf { Tooltips() }

/** Its modifier goes to controls that lie close under others, so that the tooltips of those keep clear of them. */
@Composable
fun rememberTooltipObstacle(): Anchor {
    val tooltips = LocalTooltips.current
    val anchor = rememberAnchor()
    DisposableEffect(tooltips, anchor) {
        tooltips.obstacles += anchor
        onDispose { tooltips.obstacles -= anchor }
    }
    return anchor
}

/**
 * Shows the name that [text] gives after the pointer rested here. Null shows nothing. With
 * [followsFocus] the keyboard on a control that comes later in the chain brings it up too.
 */
fun Modifier.tooltip(followsFocus: Boolean = false, text: () -> String?): Modifier =
    this then if (followsFocus) FocusTooltipElement(text) else TooltipElement(text)

private data class TooltipElement(val text: () -> String?) : ModifierNodeElement<TooltipNode>() {
    override fun create() = TooltipNode(text)
    override fun update(node: TooltipNode) = node.update(text)
    override fun InspectorInfo.inspectableProperties() {
        name = "tooltip"
    }
}

private data class FocusTooltipElement(val text: () -> String?) : ModifierNodeElement<FocusTooltipNode>() {
    override fun create() = FocusTooltipNode(text)
    override fun update(node: FocusTooltipNode) = node.update(text)
    override fun InspectorInfo.inspectableProperties() {
        name = "tooltip"
    }
}

private open class TooltipNode(private var text: () -> String?) :
    Modifier.Node(),
    PointerInputModifierNode,
    CompositionLocalConsumerModifierNode {
    private var job: Job? = null

    fun update(text: () -> String?) {
        this.text = text
        hide()
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Main) return
        when (pointerEvent.type) {
            PointerEventType.Enter -> showSoon()
            PointerEventType.Exit, PointerEventType.Press, PointerEventType.Scroll -> hide()
        }
    }

    override fun onCancelPointerInput() = hide()
    override fun onDetach() = hide()

    protected fun showSoon() {
        val name = text() ?: return
        job?.cancel()
        job = coroutineScope.launch {
            delay(Tooltips.DELAY_MS)
            currentValueOf(LocalTooltips).show(this@TooltipNode, name, requireLayoutCoordinates().boundsInRoot(), isName = true)
        }
    }

    protected fun hide() {
        job?.cancel()
        job = null
        if (isAttached) currentValueOf(LocalTooltips).hide(this)
    }
}

private class FocusTooltipNode(text: () -> String?) : TooltipNode(text), FocusEventModifierNode {
    private var isFocused = false

    override fun onFocusEvent(focusState: FocusState) {
        if (isFocused == focusState.isFocused) return
        isFocused = focusState.isFocused
        when {
            !isFocused -> hide()
            currentValueOf(LocalInputModeManager).inputMode == InputMode.Keyboard -> showSoon()
        }
    }
}

/** Draws the tooltip over everything. Goes last into the root box of the window. */
@Composable
fun TooltipHost(tooltips: Tooltips) {
    val floating = rememberFloating(tooltips.current, FloatingMotion.Tip) ?: return
    val tooltip = floating.value
    val palette = LocalPalette.current
    Box(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val margin = 8.dp.roundToPx()
                val gap = 6.dp.roundToPx()
                val anchor = tooltip.anchor
                val last = (constraints.maxWidth - placeable.width - margin).coerceAtLeast(margin)
                val x = (anchor.center.x - placeable.width / 2f).roundToInt().coerceIn(margin, last)
                val below = anchor.bottom.roundToInt() + gap
                val isBelow = below + placeable.height + margin <= constraints.maxHeight
                val y = if (isBelow) below else anchor.top.roundToInt() - placeable.height - gap
                val size = IntSize(placeable.width, placeable.height)
                val place = tooltips.clearOfObstacles(IntRect(IntOffset(x, y), size), anchor, gap, margin..last)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(place)
                    tooltips.bounds = Rect(Offset(place.x.toFloat(), place.y.toFloat()), Size(placeable.width.toFloat(), placeable.height.toFloat()))
                }
            }
            .then(floating.modifier())
            .widthIn(max = 340.dp)
            .drawBehind {
                val radius = CornerRadius(8.dp.toPx())
                drawRoundRect(palette[ColorRole.Popup], cornerRadius = radius)
                drawRoundRect(palette[ColorRole.Line], cornerRadius = radius, style = Stroke(1.dp.toPx()))
            }
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Label(tooltip.text, if (tooltip.isName) Type.Note else Type.MenuHint, ColorRole.Ink, maxLines = 6)
    }
}

/**
 * Where to put a tooltip that would be at [wanted]. It goes sideways past what is in its way as long
 * as some of it stays under its [anchor], and up over the edge of the anchor otherwise.
 */
private fun Tooltips.clearOfObstacles(wanted: IntRect, anchor: Rect, gap: Int, lefts: IntRange): IntOffset {
    val besides = obstacles.map { it.bounds }
        .filter { it.top - gap < wanted.bottom && it.bottom + gap > wanted.top && !it.overlaps(anchor) }
    fun isFree(left: Int) = besides.none { left < it.right + gap && left + wanted.width > it.left - gap }
    if (isFree(wanted.left)) return wanted.topLeft
    val left = besides.flatMap { listOf(ceil(it.right).toInt() + gap, floor(it.left).toInt() - gap - wanted.width) }
        .filter { it in lefts && it < anchor.right && it + wanted.width > anchor.left && isFree(it) }
        .minByOrNull { abs(it - wanted.left) }
    if (left != null) return IntOffset(left, wanted.top)
    return IntOffset(wanted.left, floor(besides.minOf { it.top }).toInt() - gap - wanted.height)
}
