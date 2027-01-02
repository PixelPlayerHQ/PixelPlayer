package com.pixel.player.desktop.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Palette

/** The state of one row of a list. Its members are read when the row draws, so they compose nothing. */
interface RowState {
    /** How much of the light of the pointer and of the selection is on it, 0..1. */
    val hover: Float
    val selection: Float get() = 0f
    /** The keyboard lead. Only shown on a selected row. */
    val isLead: Boolean get() = false
    /** Selected neighbours join: the corners between them nearly close. */
    val joinsAbove: Boolean get() = false
    val joinsBelow: Boolean get() = false
}

/** Background of a list row: hover, selection that joins with its neighbours, and the keyboard lead. */
fun Modifier.rowSurface(state: RowState, palette: Palette, radius: Dp = 9.dp): Modifier =
    this then RowSurfaceElement(state, palette, radius)

private data class RowSurfaceElement(val state: RowState, val palette: Palette, val radius: Dp) :
    ModifierNodeElement<RowSurfaceNode>() {
    override fun create() = RowSurfaceNode(state, palette, radius)
    override fun update(node: RowSurfaceNode) {
        node.state = state
        node.palette = palette
        node.radius = radius
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "rowSurface"
    }
}

private class RowSurfaceNode(var state: RowState, var palette: Palette, var radius: Dp) :
    Modifier.Node(),
    DrawModifierNode {
    /** Only selected rows need a path, for corners that differ. */
    private var path: Path? = null

    override fun ContentDrawScope.draw() {
        val selection = state.selection
        val hover = state.hover
        val outer = radius.toPx()
        if (selection > 0f) {
            val top = if (state.joinsAbove) JOINED.toPx() else outer
            val bottom = if (state.joinsBelow) JOINED.toPx() else outer
            drawCorners(ColorRole.Select, top, bottom, inset = 0f, isOutline = false, alpha = selection)
            if (hover > 0f) {
                drawCorners(ColorRole.Ink, top, bottom, inset = 0f, isOutline = false, alpha = ROW_HOVER_ALPHA * hover)
            }
            if (!palette.colors.isDark) drawBar(selection)
            if (state.isLead) {
                drawCorners(ColorRole.Primary, top, bottom, inset = LEAD.toPx() / 2, isOutline = true)
            }
        } else if (hover > 0f) {
            drawRoundRect(palette[ColorRole.Ink], cornerRadius = CornerRadius(outer), alpha = ROW_HOVER_ALPHA * hover)
        }
        drawContent()
    }

    /** The light fill is hardly more than that of a hover, so a bar along its start says the rest. */
    private fun ContentDrawScope.drawBar(alpha: Float) {
        val width = BAR.toPx()
        val round = width / 2
        // Between neighbours it goes on over the edge, which hides its round end.
        val top = if (state.joinsAbove) -round else BAR_INSET.toPx()
        val bottom = if (state.joinsBelow) -round else BAR_INSET.toPx()
        drawRoundRect(
            palette[ColorRole.Primary],
            Offset(fromStart(BAR_START.toPx(), width), top),
            Size(width, size.height - top - bottom),
            CornerRadius(round),
            alpha = alpha,
        )
    }

    private fun ContentDrawScope.drawCorners(
        role: ColorRole,
        top: Float,
        bottom: Float,
        inset: Float,
        isOutline: Boolean,
        alpha: Float = 1f,
    ) {
        val style = if (isOutline) Stroke(LEAD.toPx()) else Fill
        if (top == bottom) {
            drawRoundRect(
                palette[role],
                Offset(inset, inset),
                Size(size.width - inset * 2, size.height - inset * 2),
                CornerRadius((top - inset).coerceAtLeast(0f)),
                style,
                alpha,
            )
            return
        }
        val path = path ?: Path().also { path = it }
        path.rewind()
        val upper = CornerRadius((top - inset).coerceAtLeast(0f))
        val lower = CornerRadius((bottom - inset).coerceAtLeast(0f))
        path.addRoundRect(
            RoundRect(inset, inset, size.width - inset, size.height - inset, upper, upper, lower, lower),
        )
        drawPath(path, palette[role], alpha, style)
    }
}

const val ROW_HOVER_ALPHA = 0.08f
private val JOINED = 3.dp
private val LEAD = 1.5.dp
private val BAR = 3.dp
private val BAR_START = 4.dp
private val BAR_INSET = 8.dp
