package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Everything a button of this app does, in one node: fill, hover, press, keyboard focus, click,
 * accessibility and the tooltip. At rest it holds no animation and no coroutine.
 *
 * A click never moves the keyboard focus here, as in other Mac apps: Space keeps playing and
 * pausing after a button was clicked. Tab reaches every control.
 *
 * @param label name of a control that has no text. Also its tooltip.
 * @param foreground colour of its content. Hover lays 9 % of it over [fill].
 * @param radius replaces [corners] while a shape changes. Read when it draws.
 * @param isRevealed while it says false, the control is only visible with the keyboard on it. It
 *   stays clickable. Read when it draws.
 * @param hasSurface false leaves hover and press to the content and draws only the focus ring.
 * @param onContextMenu gets the position of a secondary click in root coordinates.
 */
fun Modifier.control(
    onClick: () -> Unit,
    foreground: ColorProducer,
    label: String? = null,
    fill: ColorProducer? = null,
    corners: Corners = Corners.Pill,
    radius: (() -> Dp)? = null,
    isEnabled: Boolean = true,
    isSelected: Boolean? = null,
    role: Role = Role.Button,
    isRevealed: (() -> Boolean)? = null,
    onContextMenu: ((position: Offset) -> Unit)? = null,
    hasSurface: Boolean = true,
): Modifier = this then
    ControlElement(
        onClick, foreground, label, fill, corners, radius, isEnabled, isSelected, role, isRevealed, onContextMenu, hasSurface,
    )

private data class ControlElement(
    val onClick: () -> Unit,
    val foreground: ColorProducer,
    val label: String?,
    val fill: ColorProducer?,
    val corners: Corners,
    val radius: (() -> Dp)?,
    val isEnabled: Boolean,
    val isSelected: Boolean?,
    val role: Role,
    val isRevealed: (() -> Boolean)?,
    val onContextMenu: ((position: Offset) -> Unit)?,
    val hasSurface: Boolean,
) : ModifierNodeElement<ControlNode>() {
    override fun create() = ControlNode(this)
    override fun update(node: ControlNode) = node.update(this)
    override fun InspectorInfo.inspectableProperties() {
        name = "control"
    }
}

private class ControlNode(private var params: ControlElement) :
    DelegatingNode(),
    DrawModifierNode,
    PointerInputModifierNode,
    KeyInputModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {

    private val focus = delegate(FocusTargetModifierNode(focusability(), onFocusChange = { _, _ -> invalidateDraw() }))
    private val shape = CornersCache()
    private var hover by mutableFloatStateOf(0f)
    private var hoverJob: Job? = null
    private var tooltipJob: Job? = null
    private var isHovered = false
    private var isPressed = false
        set(value) {
            if (field == value) return
            field = value
            invalidateDraw()
        }

    fun update(next: ControlElement) {
        val old = params
        params = next
        if (old.isEnabled != next.isEnabled) {
            focus.focusability = focusability()
            if (!next.isEnabled) release()
        }
        if (old.label != next.label || old.isEnabled != next.isEnabled || old.isSelected != next.isSelected) {
            invalidateSemantics()
        }
        invalidateDraw()
    }

    private fun focusability() = if (params.isEnabled) Focusability.Always else Focusability.Never

    override fun onDetach() {
        release()
        hover = 0f
    }

    private fun release() {
        setHovered(false)
        isPressed = false
    }

    private fun setHovered(value: Boolean) {
        if (isHovered == value) return
        isHovered = value
        hoverJob?.cancel()
        hideTooltip()
        if (!isAttached) return
        hoverJob = coroutineScope.launch {
            animate(hover, if (value) 1f else 0f, animationSpec = tween(Motion.STATE, easing = Motion.Easing)) { now, _ ->
                hover = now
            }
        }
        val label = params.label
        if (value && label != null) {
            tooltipJob = coroutineScope.launch {
                delay(Tooltips.DELAY_MS)
                currentValueOf(LocalTooltips).show(label, requireLayoutCoordinates().boundsInRoot())
            }
        }
    }

    private fun hideTooltip() {
        tooltipJob?.cancel()
        tooltipJob = null
        if (isAttached) params.label?.let { currentValueOf(LocalTooltips).hide(it) }
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Main || !params.isEnabled) return
        val change = pointerEvent.changes.first()
        val isInside = change.position.x >= 0 && change.position.y >= 0 &&
            change.position.x < bounds.width && change.position.y < bounds.height
        when (pointerEvent.type) {
            PointerEventType.Enter, PointerEventType.Move -> {
                // Whoever consumes the move, such as a drag of the whole row, takes the press over.
                if (change.isConsumed) isPressed = false
                setHovered(isInside)
            }
            PointerEventType.Exit -> setHovered(false)
            PointerEventType.Press -> if (!change.isConsumed) {
                val onContextMenu = params.onContextMenu
                hideTooltip()
                if (onContextMenu != null && pointerEvent.opensMenu) {
                    change.consume()
                    onContextMenu(requireLayoutCoordinates().localToRoot(change.position))
                } else if (pointerEvent.buttons.isPrimaryPressed) {
                    change.consume()
                    isPressed = true
                }
            }
            PointerEventType.Release -> if (isPressed) {
                isPressed = false
                if (isInside && !change.isConsumed) params.onClick()
                change.consume()
            }
        }
    }

    override fun onCancelPointerInput() = release()

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!params.isEnabled || !focus.focusState.isFocused) return false
        if (event.key != Key.Spacebar && event.key != Key.Enter && event.key != Key.NumPadEnter) return false
        if (event.isMetaPressed || event.isCtrlPressed || event.isAltPressed) return false
        when (event.type) {
            KeyEventType.KeyDown -> isPressed = true
            KeyEventType.KeyUp -> if (isPressed) {
                isPressed = false
                params.onClick()
            }
        }
        return true
    }

    override fun onPreKeyEvent(event: KeyEvent) = false

    override val shouldMergeDescendantSemantics get() = true

    override fun SemanticsPropertyReceiver.applySemantics() {
        role = params.role
        params.label?.let { contentDescription = it }
        params.isSelected?.let { selected = it }
        if (params.isEnabled) {
            onClick {
                params.onClick()
                true
            }
        } else {
            disabled()
        }
    }

    override fun ContentDrawScope.draw() {
        val isVisible = params.isRevealed?.invoke() ?: true
        if (!isVisible && !isHovered && !focus.focusState.isFocused) return
        params.fill?.let { drawShape(it()) }
        if (params.hasSurface && hover > 0f) drawShape(params.foreground().let { it.copy(alpha = it.alpha * HOVER_ALPHA * hover) })
        drawContent()
        if (params.hasSurface && isPressed) drawShape(PressedShade)
        if (focus.focusState.isFocused && currentValueOf(LocalInputModeManager).inputMode == InputMode.Keyboard) {
            drawShape(currentValueOf(LocalPalette)[ColorRole.Primary], isRing = true)
        }
    }

    private fun DrawScope.drawShape(color: Color, isRing: Boolean = false) {
        if (color.alpha == 0f) return
        val corners = params.corners
        val radius = params.radius?.invoke() ?: corners.topStart
        if (params.radius == null && !corners.isUniform) {
            if (isRing) {
                drawPath(shape.ring(this, corners, size), color, style = Stroke(2.dp.toPx()))
            } else {
                drawPath(shape.fill(this, corners, size), color)
            }
            return
        }
        if (isRing) {
            val inset = 1.dp.toPx()
            drawRoundRect(
                color,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius((radius.toPx().coerceAtMost(size.minDimension / 2) - inset).coerceAtLeast(0f)),
                style = Stroke(2.dp.toPx()),
            )
        } else {
            drawRoundRect(color, cornerRadius = CornerRadius(radius.toPx().coerceAtMost(size.minDimension / 2)))
        }
    }
}

/** A secondary click, or Control and a click as on every Mac. */
val PointerEvent.opensMenu: Boolean
    get() = buttons.isSecondaryPressed || buttons.isPrimaryPressed && keyboardModifiers.isCtrlPressed

private const val HOVER_ALPHA = 0.09f
private val PressedShade = Color.Black.copy(alpha = 0.09f)
const val DISABLED_ALPHA = 0.4f
