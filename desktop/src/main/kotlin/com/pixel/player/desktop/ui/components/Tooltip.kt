package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The one tooltip of the window. */
@Stable
class Tooltips {
    internal var current: Tooltip? by mutableStateOf(null)
        private set

    fun show(text: String, anchor: Rect) {
        current = Tooltip(text, anchor)
    }

    /** Hides [text] if it is still the one on screen. */
    fun hide(text: String) {
        if (current?.text == text) current = null
    }

    internal class Tooltip(val text: String, val anchor: Rect)

    companion object {
        const val DELAY_MS = 600L
    }
}

val LocalTooltips = staticCompositionLocalOf { Tooltips() }

/** Shows [text] after the pointer rested here, if [isNeeded] then. */
fun Modifier.tooltip(text: String, isNeeded: () -> Boolean): Modifier = this then TooltipElement(text, isNeeded)

private class TooltipElement(val text: String, val isNeeded: () -> Boolean) : ModifierNodeElement<TooltipNode>() {
    override fun create() = TooltipNode(text, isNeeded)
    override fun update(node: TooltipNode) = node.update(text, isNeeded)
    override fun equals(other: Any?) = other is TooltipElement && text == other.text && isNeeded == other.isNeeded
    override fun hashCode() = text.hashCode()
    override fun InspectorInfo.inspectableProperties() {
        name = "tooltip"
    }
}

private class TooltipNode(private var text: String, private var isNeeded: () -> Boolean) :
    Modifier.Node(),
    PointerInputModifierNode,
    CompositionLocalConsumerModifierNode {
    private var job: Job? = null

    fun update(text: String, isNeeded: () -> Boolean) {
        if (this.text != text) hide()
        this.text = text
        this.isNeeded = isNeeded
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Main) return
        when (pointerEvent.type) {
            PointerEventType.Enter -> if (isNeeded()) {
                job = coroutineScope.launch {
                    delay(Tooltips.DELAY_MS)
                    currentValueOf(LocalTooltips).show(text, requireLayoutCoordinates().boundsInRoot())
                }
            }
            PointerEventType.Exit, PointerEventType.Press, PointerEventType.Scroll -> hide()
        }
    }

    override fun onCancelPointerInput() = hide()
    override fun onDetach() = hide()

    private fun hide() {
        job?.cancel()
        job = null
        if (isAttached) currentValueOf(LocalTooltips).hide(text)
    }
}

/** Draws the tooltip over everything. Goes last into the root box of the window. */
@Composable
fun TooltipHost(tooltips: Tooltips) {
    val tooltip = tooltips.current ?: return
    val palette = LocalPalette.current
    Box(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val margin = 8.dp.roundToPx()
                val anchor = tooltip.anchor
                val x = (anchor.center.x - placeable.width / 2f).roundToInt()
                    .coerceIn(margin, (constraints.maxWidth - placeable.width - margin).coerceAtLeast(margin))
                val below = anchor.bottom.roundToInt() + 6.dp.roundToPx()
                val y = if (below + placeable.height + margin <= constraints.maxHeight) {
                    below
                } else {
                    anchor.top.roundToInt() - placeable.height - 6.dp.roundToPx()
                }
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(x, y) }
            }
            .widthIn(max = 420.dp)
            .drawBehind {
                val radius = CornerRadius(8.dp.toPx())
                drawRoundRect(palette[ColorRole.Popup], cornerRadius = radius)
                drawRoundRect(palette[ColorRole.Line], cornerRadius = radius, style = Stroke(1.dp.toPx()))
            }
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Label(tooltip.text, Type.MenuHint, ColorRole.Ink, maxLines = 3)
    }
}
