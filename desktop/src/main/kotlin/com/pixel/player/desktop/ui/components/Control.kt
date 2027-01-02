package com.pixel.player.desktop.ui.components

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
import androidx.compose.ui.graphics.drawscope.scale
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
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Everything a button of this app does, in one node: fill, hover, press, keyboard focus, click,
 * accessibility, the tooltip, and the paleness of one that is disabled. At rest it holds no
 * animation and no coroutine.
 *
 * A click never moves the keyboard focus here, as in other Mac apps: Space keeps playing and
 * pausing after a button was clicked. Tab reaches every control.
 *
 * @param label name of a control that has no text. Also its tooltip.
 * @param foreground colour of its content. Hover lays 9 % of it over [fill].
 * @param feedback how hover and press look.
 * @param contact shows hover, press and focus outside of this control, or to its content.
 * @param isRevealed while it says false, the control is only visible with the keyboard on it. It
 *   stays clickable. Read when it draws.
 * @param onContextMenu gets the position of a secondary click in root coordinates.
 */
fun Modifier.control(
    onClick: () -> Unit,
    foreground: ColorProducer,
    label: String? = null,
    fill: ColorProducer? = null,
    corners: Corners = Corners.Pill,
    isEnabled: Boolean = true,
    isSelected: Boolean? = null,
    role: Role = Role.Button,
    isRevealed: (() -> Boolean)? = null,
    onContextMenu: ((position: Offset) -> Unit)? = null,
    feedback: Feedback = Feedback.Pill,
    contact: Contact? = null,
): Modifier = this.dimmed(!isEnabled) then
    ControlElement(onClick, foreground, label, fill, corners, isEnabled, isSelected, role, isRevealed, onContextMenu, feedback, contact)

private data class ControlElement(
    val onClick: () -> Unit,
    val foreground: ColorProducer,
    val label: String?,
    val fill: ColorProducer?,
    val corners: Corners,
    val isEnabled: Boolean,
    val isSelected: Boolean?,
    val role: Role,
    val isRevealed: (() -> Boolean)?,
    val onContextMenu: ((position: Offset) -> Unit)?,
    val feedback: Feedback,
    val contact: Contact?,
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

    private val focus = delegate(FocusTargetModifierNode(focusability(), onFocusChange = { _, _ -> onFocusChange() }))
    private val shape = CornersCache()
    private var tooltipJob: Job? = null
    private var isHovered = false

    /** Null until something happens to the control, as most of those in a list never have one. */
    private var ownContact: Contact? = null
    private val shown: Contact? get() = params.contact ?: ownContact
    private val contact: Contact
        get() = shown ?: Contact().also {
            ownContact = it
            invalidateDraw()
        }

    /** The pointer or a key went down here and is still down. */
    private var isHeld = false
    private var hadRing = false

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
        shown?.reset()
        hadRing = false
    }

    private fun release() {
        setHovered(false)
        hold(false)
    }

    private fun hold(isHeld: Boolean) {
        if (this.isHeld == isHeld) return
        this.isHeld = isHeld
        press(isHeld)
    }

    private fun press(isDown: Boolean) {
        if (isAttached) contact.press(coroutineScope, isDown)
    }

    private fun onFocusChange() {
        invalidateDraw()
        if (hasRing() == hadRing) return
        hadRing = !hadRing
        contact.ring(coroutineScope, hadRing)
    }

    private fun hasRing() = isAttached && focus.focusState.isFocused && currentValueOf(LocalInputModeManager).inputMode == InputMode.Keyboard

    private fun setHovered(value: Boolean) {
        if (isHovered == value) return
        isHovered = value
        hideTooltip()
        if (!isAttached) return
        contact.hover(coroutineScope, value)
        val label = params.label
        if (value && label != null) {
            tooltipJob = coroutineScope.launch {
                delay(Tooltips.DELAY_MS)
                currentValueOf(LocalTooltips).show(this@ControlNode, label, requireLayoutCoordinates().boundsInRoot())
            }
        }
    }

    private fun hideTooltip() {
        tooltipJob?.cancel()
        tooltipJob = null
        if (isAttached) currentValueOf(LocalTooltips).hide(this)
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Main || !params.isEnabled) return
        val change = pointerEvent.changes.first()
        val isInside = change.position.x >= 0 && change.position.y >= 0 &&
            change.position.x < bounds.width && change.position.y < bounds.height
        when (pointerEvent.type) {
            PointerEventType.Enter, PointerEventType.Move -> {
                // Whoever consumes the move, such as a drag of the whole row, takes the press over.
                if (change.isConsumed) hold(false)
                setHovered(isInside)
                if (isHeld) press(isInside)
            }
            PointerEventType.Exit -> {
                setHovered(false)
                if (isHeld) press(false)
            }
            PointerEventType.Press -> if (!change.isConsumed) {
                val onContextMenu = params.onContextMenu
                hideTooltip()
                if (onContextMenu != null && pointerEvent.opensMenu) {
                    change.consume()
                    onContextMenu(requireLayoutCoordinates().localToRoot(change.position))
                } else if (pointerEvent.buttons.isPrimaryPressed) {
                    change.consume()
                    hold(true)
                }
            }
            PointerEventType.Release -> if (isHeld) {
                hold(false)
                if (isInside && !change.isConsumed) click()
                change.consume()
            }
        }
    }

    override fun onCancelPointerInput() = release()

    private fun click() {
        shown?.let { it.clicks++ }
        params.onClick()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!params.isEnabled || !focus.focusState.isFocused) return false
        if (event.key != Key.Spacebar && event.key != Key.Enter && event.key != Key.NumPadEnter) return false
        if (event.isMetaPressed || event.isCtrlPressed || event.isAltPressed) return false
        when (event.type) {
            KeyEventType.KeyDown -> hold(true)
            KeyEventType.KeyUp -> if (isHeld) {
                hold(false)
                click()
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
                contact.tap(coroutineScope)
                click()
                true
            }
        } else {
            disabled()
        }
    }

    override fun ContentDrawScope.draw() {
        val isVisible = params.isRevealed?.invoke() ?: true
        if (!isVisible && !isHovered && !focus.focusState.isFocused) return
        val shown = shown
        val press = shown?.press ?: 0f
        val feedback = params.feedback
        params.fill?.let { drawShape(it(), press) }
        if (shown != null) {
            val hover = if (feedback == Feedback.Row) ROW_HOVER_ALPHA else HOVER_ALPHA
            if (feedback != Feedback.Art && feedback != Feedback.None) drawShape(params.foreground().faded(hover * shown.hover), press)
            if (feedback == Feedback.Row) drawShape(params.foreground().faded(ROW_PRESS_ALPHA * shown.shade), press)
        }
        val small = when (feedback) {
            Feedback.Pill -> 0.03f
            Feedback.Icon -> 0.08f
            Feedback.Art -> 0.02f
            Feedback.Row, Feedback.None -> 0f
        } * press
        if (small == 0f) drawContent() else scale(1f - small) { this@draw.drawContent() }
        if (shown != null && (feedback == Feedback.Pill || feedback == Feedback.Icon)) {
            drawShape(Color.Black.copy(alpha = PRESS_ALPHA * shown.shade), press)
        }
        if (params.contact != null && feedback == Feedback.None) return
        // The first key that is pressed turns the focus that a click left into a visible one.
        val ring = if (hasRing()) 1f else shown?.ring ?: 0f
        if (ring == 1f) hadRing = true
        drawShape(currentValueOf(LocalPalette)[ColorRole.Primary].copy(alpha = ring), press, isRing = true)
    }

    private fun Color.faded(by: Float) = copy(alpha = alpha * by)

    /** The corners that [press] has them at: a button that is held has almost square ones. */
    private fun DrawScope.drawShape(color: Color, press: Float, isRing: Boolean = false) {
        if (color.alpha == 0f) return
        val corners = params.corners
        if (!corners.isUniform) {
            if (isRing) {
                drawPath(shape.ring(this, corners, size), color, style = Stroke(2.dp.toPx()))
            } else {
                drawPath(shape.fill(this, corners, size), color)
            }
            return
        }
        val side = size.minDimension
        val rest = corners.topStart.toPx().coerceAtMost(side / 2)
        val held = when (params.feedback) {
            Feedback.Pill -> side * 0.28f
            Feedback.Icon -> side * 0.3f
            else -> rest
        }
        val radius = (rest + (held - rest) * press).coerceIn(0f, side / 2)
        if (isRing) {
            val inset = 1.dp.toPx()
            drawRoundRect(
                color,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
                style = Stroke(2.dp.toPx()),
            )
        } else {
            drawRoundRect(color, cornerRadius = CornerRadius(radius))
        }
    }
}

/** Pale while it can't be used. Needs no layer otherwise. */
fun Modifier.dimmed(isDimmed: Boolean): Modifier = this then DimElement(isDimmed)

private data class DimElement(val isDimmed: Boolean) : ModifierNodeElement<DimNode>() {
    override fun create() = DimNode(isDimmed)
    override fun update(node: DimNode) = node.update(isDimmed)
    override fun InspectorInfo.inspectableProperties() {
        name = "dimmed"
    }
}

private class DimNode(private var isDimmed: Boolean) : Modifier.Node(), LayoutModifierNode {
    private val light = AnimatedFloat(if (isDimmed) 0f else 1f)

    fun update(isDimmed: Boolean) {
        if (this.isDimmed == isDimmed) return
        this.isDimmed = isDimmed
        light.animateTo(coroutineScope, if (isDimmed) 0f else 1f, Motion.tint)
    }

    override fun onReset() = light.snapTo(if (isDimmed) 0f else 1f)

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (light.value == 1f) placeable.place(0, 0) else placeable.placeWithLayer(0, 0) { alpha = DISABLED_ALPHA + (1f - DISABLED_ALPHA) * light.value }
        }
    }
}

/** A secondary click, or Control and a click as on every Mac. */
val PointerEvent.opensMenu: Boolean
    get() = buttons.isSecondaryPressed || buttons.isPrimaryPressed && keyboardModifiers.isCtrlPressed

internal const val HOVER_ALPHA = 0.09f
internal const val PRESS_ALPHA = 0.09f
private const val ROW_PRESS_ALPHA = 0.12f
private const val DISABLED_ALPHA = 0.4f
