package com.pixel.player.desktop.ui.lyrics

import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Paragraph
import androidx.compose.ui.text.ParagraphIntrinsics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.resolveDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.isMirrored
import com.pixel.player.desktop.ui.components.mirrored
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One line of the lyrics, wrapped into rows of about the same length. It grows heavier on its way
 * to the current one, with the rows that it ends up with. Nothing around it is laid out again
 * unless the heavier text needs another row.
 */
@Composable
internal fun LyricLine(text: String, isCurrent: Boolean, style: LyricsStyle, modifier: Modifier, onClick: (() -> Unit)?) {
    Spacer(
        modifier
            .then(if (onClick != null) Modifier.control(onClick, NoColor, corners = LineCorners, feedback = Feedback.None) else Modifier)
            .then(LyricLineElement(text, isCurrent, style, isInteractive = onClick != null)),
    )
}

private data class LyricLineElement(
    val text: String,
    val isCurrent: Boolean,
    val style: LyricsStyle,
    val isInteractive: Boolean,
) : ModifierNodeElement<LyricLineNode>() {
    override fun create() = LyricLineNode(this)
    override fun update(node: LyricLineNode) = node.update(this)
    override fun InspectorInfo.inspectableProperties() {
        name = "lyricLine"
    }
}

private class LyricLineNode(private var params: LyricLineElement) :
    Modifier.Node(),
    LayoutModifierNode,
    DrawModifierNode,
    PointerInputModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {

    private var weight by mutableFloatStateOf(if (params.isCurrent) 1f else 0f)
    private var weightJob: Job? = null
    private var hover by mutableFloatStateOf(0f)
    private var hoverJob: Job? = null

    /** The text at a weight between the two others, only during the change. */
    private var passing: Paragraph? = null
    private var passingStep = 0
    private var resting: Paragraph? = null
    private var current: Paragraph? = null
    private var measuredWidth = -1
    private var measuredDensity = 0f

    fun update(next: LyricLineElement) {
        val old = params
        params = next
        if (old.text != next.text || old.style != next.style) {
            resting = null
            current = null
            invalidateMeasurement()
            invalidateSemantics()
        }
        if (old.text != next.text) {
            weightJob?.cancel()
            passing = null
            weight = if (next.isCurrent) 1f else 0f
        } else if (old.isCurrent != next.isCurrent) {
            weightJob?.cancel()
            weightJob = coroutineScope.launch {
                animate(weight, if (next.isCurrent) 1f else 0f, animationSpec = Motion.fade(135)) { now, _ ->
                    passing = paragraphAt(now)
                    weight = now
                }
            }
            invalidateMeasurement()
        }
    }

    override fun onReset() {
        hover = 0f
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val inset = params.style.inset.roundToPx()
        val width = constraints.maxWidth - inset * 2
        if (width != measuredWidth || density != measuredDensity) {
            measuredWidth = width
            measuredDensity = density
            resting = null
            current = null
            passing = null
        }
        val resting = resting ?: balanced(params.style.weights.first(), width).also { resting = it }
        val current = if (params.isCurrent || current != null) {
            current ?: balanced(params.style.weights.last(), width).also { current = it }
        } else {
            null
        }
        val height = when {
            current == null || current.height == resting.height -> resting.height
            else -> resting.height + (current.height - resting.height) * weight
        }
        val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, (height + params.style.linePadding.toPx() * 2).roundToInt()))
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    /** The text on its way at [weight], in the rows of where it goes. Null at both ends. */
    private fun paragraphAt(weight: Float): Paragraph? {
        val step = (weight * LyricsStyle.WEIGHT_STEPS).roundToInt()
        if (step == 0 || step == LyricsStyle.WEIGHT_STEPS) return null
        passing?.let { if (passingStep == step) return it }
        val rows = (if (params.isCurrent) current else resting) ?: return null
        passingStep = step
        val text = List(rows.lineCount) { params.text.substring(rows.getLineStart(it), rows.getLineEnd(it)).trimEnd() }.joinToString("\n")
        val intrinsics = intrinsics(text, params.style.weights[step], requireDensity(), requireLayoutDirection())
        // Wide enough for every row whatever its weight, since the rows are given.
        return Paragraph(intrinsics, Constraints(maxWidth = ceil(intrinsics.maxIntrinsicWidth).toInt()), overflow = TextOverflow.Clip)
    }

    private fun intrinsics(text: String, style: TextStyle, density: Density, direction: LayoutDirection) = ParagraphIntrinsics(
        text = text,
        style = resolveDefaults(if (direction.isMirrored) style.mirrored() else style, direction),
        annotations = emptyList(),
        density = density,
        fontFamilyResolver = currentValueOf(LocalFontFamilyResolver),
    )

    /** The narrowest text with as few rows as the full [width] gives, like `text-wrap: balance`. */
    private fun MeasureScope.balanced(style: TextStyle, width: Int): Paragraph {
        val intrinsics = intrinsics(params.text, style, this, layoutDirection)
        fun wrapped(width: Int) = Paragraph(intrinsics, Constraints(maxWidth = width), overflow = TextOverflow.Clip)
        val loose = wrapped(width)
        val rows = loose.lineCount
        if (rows == 1 || rows > MAX_BALANCED_ROWS) return loose
        var tooNarrow = max(width / rows, ceil(intrinsics.minIntrinsicWidth).toInt()) - 1
        var fits = width
        while (fits - tooNarrow > 1) {
            val middle = (fits + tooNarrow) / 2
            if (wrapped(middle).lineCount > rows) tooNarrow = middle else fits = middle
        }
        return wrapped(fits)
    }

    override fun ContentDrawScope.draw() {
        val palette = currentValueOf(LocalPalette)
        val weight = weight
        val text = passing ?: (if (weight > 0.5f) current else resting) ?: return
        val quiet = palette[ColorRole.StageSub]
            .copy(alpha = if (palette.colors.isDark) RESTING_DARK else RESTING_LIGHT)
            .compositeOver(palette[ColorRole.Stage])
        val color = palette[ColorRole.StageAlt].copy(alpha = weight).compositeOver(quiet)
        val inset = params.style.inset.toPx()
        if (hover > 0f) {
            val outset = HoverOutset.toPx()
            val top = (params.style.linePadding.toPx() - 8.dp.toPx()).coerceAtLeast(0f)
            drawRoundRect(
                palette[ColorRole.StageText],
                Offset(inset - outset, top),
                Size(size.width - (inset - outset) * 2, size.height - top * 2),
                CornerRadius(10.dp.toPx()),
                alpha = HOVER_ALPHA * hover,
            )
        }
        val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - text.width
        translate(x, params.style.linePadding.toPx()) { drawIntoCanvas { text.paint(it, color) } }
        drawContent()
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Main || !params.isInteractive) return
        when (pointerEvent.type) {
            PointerEventType.Enter -> fadeHover(1f)
            PointerEventType.Exit -> fadeHover(0f)
        }
    }

    override fun onCancelPointerInput() = fadeHover(0f)

    private fun fadeHover(target: Float) {
        hoverJob?.cancel()
        if (!isAttached) return
        hoverJob = coroutineScope.launch {
            animate(hover, target, animationSpec = Motion.react) { now, _ -> hover = now }
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        text = AnnotatedString(params.text)
    }
}

/** How far the background of a line under the pointer goes beyond its text. */
internal val HoverOutset = 12.dp
private const val HOVER_ALPHA = 0.08f
private val LineCorners = Corners(10.dp)
private val NoColor = ColorProducer { Color.Transparent }
private const val MAX_BALANCED_ROWS = 6
private const val RESTING_DARK = 0.7f
private const val RESTING_LIGHT = 0.82f
