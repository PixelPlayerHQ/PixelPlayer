package com.pixel.player.desktop.ui.lyrics

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.control
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One line of the lyrics, wrapped into rows of about the same length. It turns into the current
 * one as a fade between two weights, and only its height is laid out again, if the heavier text
 * needs another row.
 */
@Composable
internal fun LyricLine(text: String, isCurrent: Boolean, style: LyricsStyle, modifier: Modifier, onClick: (() -> Unit)?) {
    Spacer(
        modifier
            .then(if (onClick != null) Modifier.control(onClick, NoColor, corners = LineCorners, hasSurface = false) else Modifier)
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
            weight = if (next.isCurrent) 1f else 0f
        } else if (old.isCurrent != next.isCurrent) {
            weightJob?.cancel()
            weightJob = coroutineScope.launch {
                animate(weight, if (next.isCurrent) 1f else 0f, animationSpec = tween(Motion.LYRIC, easing = Motion.Easing)) { now, _ -> weight = now }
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
        }
        val resting = resting ?: balanced(params.style.line, width).also { resting = it }
        val current = if (params.isCurrent || current != null) {
            current ?: balanced(params.style.current, width).also { current = it }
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

    /** The narrowest text with as few rows as the full [width] gives, like `text-wrap: balance`. */
    private fun MeasureScope.balanced(style: TextStyle, width: Int): Paragraph {
        val intrinsics = ParagraphIntrinsics(
            text = params.text,
            style = resolveDefaults(style, layoutDirection),
            annotations = emptyList(),
            density = this,
            fontFamilyResolver = currentValueOf(LocalFontFamilyResolver),
        )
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
        val resting = resting ?: return
        val weight = weight
        val x = if (layoutDirection == LayoutDirection.Ltr) params.style.inset.toPx() else size.width - params.style.inset.toPx() - resting.width
        translate(x, params.style.linePadding.toPx()) {
            drawIntoCanvas { canvas ->
                if (weight < 1f) {
                    val quiet = palette[ColorRole.StageSub]
                        .copy(alpha = if (palette.colors.isDark) RESTING_DARK else RESTING_LIGHT)
                        .compositeOver(palette[ColorRole.Stage])
                    val color = palette[ColorRole.StageText].let { it.copy(alpha = it.alpha * hover) }.compositeOver(quiet)
                    // Full below the heavier text for the first half, so that the line never turns pale.
                    resting.paint(canvas, color.copy(alpha = (2f - 2f * weight).coerceAtMost(1f)))
                }
                if (weight > 0f) current?.paint(canvas, palette[ColorRole.StageAlt].let { it.copy(alpha = it.alpha * weight) })
            }
        }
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
            animate(hover, target, animationSpec = tween(Motion.STATE, easing = Motion.Easing)) { now, _ -> hover = now }
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        text = AnnotatedString(params.text)
    }
}

private val LineCorners = Corners(8.dp)
private val NoColor = ColorProducer { Color.Transparent }
private const val MAX_BALANCED_ROWS = 6
private const val RESTING_DARK = 0.7f
private const val RESTING_LIGHT = 0.82f
