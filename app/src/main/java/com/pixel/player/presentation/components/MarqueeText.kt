package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.pixel.player.presentation.utils.LocalCoveredByPlayer
import com.pixel.player.presentation.utils.UnscaledMotion
import com.pixel.player.presentation.utils.advanceOnDecorativeFrames
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val NanosPerMilli = 1_000_000L
private const val NanosPerSecond = 1_000_000_000.0

/** How a marquee moves and what it looks like at rest. */
private data class MarqueeStyle(
    /** Distance per second. */
    val velocity: Dp,
    val initialDelayMillis: Int,
    val repeatDelayMillis: Int,
    val iterations: Int,
    /** Space before the text follows itself; a third of the width it is shown in if unspecified. */
    val gap: Dp,
    /** Over this distance the text fades at the edges it runs past; 0 cuts it off there. */
    val fadeWidth: Dp,
    /** Shows text that ends in an ellipsis while it does not scroll. */
    val endsInEllipsis: Boolean,
)

private val EndlessMarquee = MarqueeStyle(
    velocity = 25.dp,
    initialDelayMillis = 2_000,
    repeatDelayMillis = 1_200,
    iterations = Int.MAX_VALUE,
    gap = 30.dp,
    fadeWidth = 24.dp,
    endsInEllipsis = false,
)

private val TitleMarquee = MarqueeStyle(
    velocity = 36.dp,
    initialDelayMillis = 1_200,
    repeatDelayMillis = 1_200,
    iterations = 1,
    gap = Dp.Unspecified,
    fadeWidth = 0.dp,
    endsInEllipsis = true,
)

/**
 * Scrolls a title that does not fit once, and shows it as it is before and after that. [title] is
 * the text it is applied to, a single line that ends in an ellipsis when it is too long.
 */
internal fun Modifier.albumTitleMarquee(title: String, enabled: Boolean = true): Modifier =
    if (enabled) this then MarqueeElement(TitleMarquee, isRunning = true, text = title) else this

/** [AutoScrollingText] for the full player, which holds still until the player is open. */
@Composable
fun AutoScrollingTextOnDemand(
    text: String,
    style: TextStyle,
    gradientEdgeColor: Color,
    expansionFractionProvider: () -> Float,
    modifier: Modifier = Modifier,
    canScroll: Boolean = true
) {
    val isExpanded by remember(expansionFractionProvider) {
        derivedStateOf { expansionFractionProvider() > 0.99f }
    }
    AutoScrollingText(
        text = text,
        modifier = modifier,
        style = style,
        gradientEdgeColor = gradientEdgeColor,
        canScroll = canScroll && isExpanded
    )
}

/**
 * One line of text that fades out where it does not fit, and then scrolls round and round. It does
 * so in the direction it is read in, whatever the language of the interface. Text that fits stays
 * on the side where the interface has it.
 *
 * @param gradientEdgeColor the mask of that fade, so only its alpha shows.
 * @param canScroll while false the text stays where it is, and scrolls on from there afterwards.
 * @param color for a color that is animated; otherwise the text has the one of [style].
 */
@Composable
fun AutoScrollingText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle,
    textAlign: TextAlign? = null,
    gradientEdgeColor: Color,
    canScroll: Boolean = true,
    color: ColorProducer? = null
) {
    val styleColor = style.color.takeOrElse { LocalContentColor.current }
    val interfaceDirection = LocalLayoutDirection.current
    val textDirection = remember(text) { readingDirection(text) } ?: interfaceDirection
    Text(
        text = text,
        color = color ?: ColorProducer { styleColor },
        style = style.copy(
            textDirection = if (textDirection == LayoutDirection.Rtl) TextDirection.Rtl else TextDirection.Ltr
        ),
        textAlign = absoluteTextAlign(textAlign ?: style.textAlign, interfaceDirection),
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .fillMaxWidth()
            // The text is laid out at its full width, which would also be TalkBack's frame around it.
            .clipToBounds()
            .then(MarqueeElement(EndlessMarquee, isRunning = canScroll, text = text, edgeColor = gradientEdgeColor))
    )
}

/** The side that [align] stands for in the interface, whatever the direction of the text is. */
private fun absoluteTextAlign(align: TextAlign, interfaceDirection: LayoutDirection): TextAlign {
    val isRtl = interfaceDirection == LayoutDirection.Rtl
    return when (align) {
        TextAlign.Start, TextAlign.Unspecified -> if (isRtl) TextAlign.Right else TextAlign.Left
        TextAlign.End -> if (isRtl) TextAlign.Left else TextAlign.Right
        else -> align
    }
}

/**
 * Where a marquee is after it has run for some time. It rests, moves by [loopPx], which brings the
 * second copy of the text to where the first one was, and rests again.
 */
internal class MarqueeTimeline(
    private val loopPx: Int,
    pxPerSecond: Float,
    initialDelayMillis: Int,
    repeatDelayMillis: Int,
    private val iterations: Int,
) {
    private val initialDelayNanos = initialDelayMillis * NanosPerMilli
    private val scrollNanos = (loopPx / pxPerSecond * NanosPerSecond).toLong().coerceAtLeast(1L)
    private val roundNanos = scrollNanos + repeatDelayMillis * NanosPerMilli

    /** How far the text has moved from where it starts. */
    fun offsetPxAt(elapsedNanos: Long): Float {
        if (restNanosAt(elapsedNanos) > 0L) return 0f
        val inRoundNanos = (elapsedNanos - initialDelayNanos) % roundNanos
        return (loopPx * (inRoundNanos / scrollNanos.toDouble())).toFloat()
    }

    /** How long the text rests from then on: 0 while it moves, [Long.MAX_VALUE] after its last round. */
    fun restNanosAt(elapsedNanos: Long): Long {
        val scrollingNanos = elapsedNanos - initialDelayNanos
        if (scrollingNanos < 0L) return -scrollingNanos
        val round = scrollingNanos / roundNanos
        val inRoundNanos = scrollingNanos % roundNanos
        return when {
            round >= iterations -> Long.MAX_VALUE
            inRoundNanos < scrollNanos -> 0L
            round == iterations - 1L -> Long.MAX_VALUE
            else -> roundNanos - inRoundNanos
        }
    }
}

/**
 * The left edge of what is visible, on a strip with the text at 0 and again [gapPx] after its end.
 * Right to left, text starts at its right edge and is read by moving the view to the left.
 */
internal fun marqueeViewStart(
    offsetPx: Float,
    contentWidth: Int,
    containerWidth: Int,
    gapPx: Int,
    isRtl: Boolean,
): Float = if (isRtl) 2f * contentWidth + gapPx - containerWidth - offsetPx else offsetPx

/**
 * @param text what is shown. It gives the direction to scroll in, and starts the marquee over when
 * it changes; a change in width does so by itself.
 */
private data class MarqueeElement(
    private val style: MarqueeStyle,
    private val isRunning: Boolean,
    private val text: String,
    private val edgeColor: Color = Color.Black,
) : ModifierNodeElement<MarqueeNode>() {
    override fun create() = MarqueeNode(style, isRunning, text, edgeColor)

    override fun update(node: MarqueeNode) = node.update(style, isRunning, text, edgeColor)

    override fun InspectorInfo.inspectableProperties() {
        name = "marquee"
        properties["style"] = style
        properties["isRunning"] = isRunning
    }
}

/**
 * Does what `basicMarquee` does, on decorative frames: that one moves on every vsync, which keeps a
 * 120 Hz screen drawing at its full rate for as long as a title does not fit. Unlike it, this holds
 * its place while it isn't running. Like it, this also scrolls while the system's animations are
 * switched off, because the text could not be read otherwise.
 */
private class MarqueeNode(
    private var style: MarqueeStyle,
    isRunning: Boolean,
    private var text: String,
    private var edgeColor: Color,
) : Modifier.Node(), LayoutModifierNode, DrawModifierNode, CompositionLocalConsumerModifierNode {

    private var readingDirection = readingDirection(text)
    private var isRunning by mutableStateOf(isRunning)
    private var contentWidth by mutableIntStateOf(0)

    /** The width the text is shown in. While drawing, `size` is that of the text laid out at its full width. */
    private var containerWidth by mutableIntStateOf(0)

    /** How far one round moves the text; 0 while all of it fits. */
    private var loopPx by mutableIntStateOf(0)
    private var offsetPx by mutableFloatStateOf(0f)
    private var isMoving by mutableStateOf(false)

    /** What [loopPx] was last measured as. Measuring must not read the state that it writes. */
    private var measuredLoopPx = 0
    private var elapsedNanos = 0L

    private var motion: Job? = null
    private var textLayer: GraphicsLayer? = null
    private var fadedLayer: GraphicsLayer? = null
    private var fades: MarqueeFades? = null

    override fun onAttach() = startOver()

    override fun onDetach() {
        motion?.cancel()
        motion = null
        val graphics = requireGraphicsContext()
        textLayer?.let(graphics::releaseGraphicsLayer)
        fadedLayer?.let(graphics::releaseGraphicsLayer)
        textLayer = null
        fadedLayer = null
    }

    fun update(style: MarqueeStyle, isRunning: Boolean, text: String, edgeColor: Color) {
        this.isRunning = isRunning
        this.edgeColor = edgeColor
        if (this.style != style || this.text != text) {
            this.style = style
            this.text = text
            readingDirection = readingDirection(text)
            startOver()
        }
    }

    private fun startOver() {
        rewind()
        // A node that is about to be used again is updated before it is attached.
        if (!isAttached) return
        motion?.cancel()
        motion = coroutineScope.launch(UnscaledMotion) {
            snapshotFlow {
                if (!isAttached || !isRunning || currentValueOf(LocalCoveredByPlayer).value) 0 else loopPx
            }.collectLatest { loopPx -> if (loopPx > 0) scroll(loopPx) }
        }
    }

    private fun rewind() {
        elapsedNanos = 0L
        offsetPx = 0f
        isMoving = false
    }

    private suspend fun scroll(loopPx: Int) {
        val timeline = MarqueeTimeline(
            loopPx = loopPx,
            pxPerSecond = with(requireDensity()) { style.velocity.toPx() },
            initialDelayMillis = style.initialDelayMillis,
            repeatDelayMillis = style.repeatDelayMillis,
            iterations = style.iterations,
        )
        while (true) {
            val restNanos = timeline.restNanosAt(elapsedNanos)
            if (restNanos == Long.MAX_VALUE) return
            if (restNanos > 0L) {
                delay(restNanos / NanosPerMilli)
                elapsedNanos += restNanos
            }
            advanceOnDecorativeFrames { stepNanos ->
                elapsedNanos += stepNanos
                offsetPx = timeline.offsetPxAt(elapsedNanos)
                isMoving = timeline.restNanosAt(elapsedNanos) == 0L
                isMoving
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val unbounded = constraints.copy(maxWidth = Constraints.Infinity)
        if (!style.endsInEllipsis) {
            val placeable = measurable.measure(unbounded)
            val width = onMeasured(placeable.width, constraints)
            return layout(width, placeable.height) { placeable.placeWithLayer(0, 0) }
        }
        val width = onMeasured(measurable.maxIntrinsicWidth(constraints.maxHeight), constraints)
        val placeable = measurable.measure(if (isMoving) unbounded else constraints)
        return layout(width, placeable.height) { placeable.placeWithLayer(0, 0) }
    }

    /** Returns the width to show [contentWidth] in. */
    private fun MeasureScope.onMeasured(contentWidth: Int, constraints: Constraints): Int {
        val containerWidth = constraints.constrainWidth(contentWidth)
        this@MarqueeNode.contentWidth = contentWidth
        this@MarqueeNode.containerWidth = containerWidth
        val newLoopPx = if (contentWidth > containerWidth) contentWidth + gapPx(containerWidth) else 0
        if (newLoopPx != measuredLoopPx) {
            measuredLoopPx = newLoopPx
            loopPx = newLoopPx
            // Here and not when the new loop starts, or a frame would show the new text half way through.
            rewind()
        }
        return containerWidth
    }

    private fun MeasureScope.gapPx(containerWidth: Int): Int =
        if (style.gap.isSpecified) style.gap.roundToPx() else (containerWidth / 3f).roundToInt()

    // As in basicMarquee: the text has no minimum width, and its height is that of a single line.
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int = 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int =
        measurable.maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int =
        measurable.minIntrinsicHeight(Constraints.Infinity)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int): Int =
        measurable.maxIntrinsicHeight(Constraints.Infinity)

    override fun ContentDrawScope.draw() {
        if (loopPx == 0 || (style.endsInEllipsis && !isMoving)) {
            drawContent()
            return
        }
        val text = textLayer ?: requireGraphicsContext().createGraphicsLayer().also { textLayer = it }
        text.record(IntSize(contentWidth, size.height.roundToInt())) { this@draw.drawContent() }

        if (style.fadeWidth == 0.dp) {
            clipRect(right = containerWidth.toFloat()) { drawCopies(text) }
            return
        }
        val faded = fadedLayer ?: requireGraphicsContext().createGraphicsLayer().also {
            it.compositingStrategy = CompositingStrategy.Offscreen
            fadedLayer = it
        }
        // Inside record the scope is its own density, so reading density there never returns.
        val fadePx = style.fadeWidth.toPx()
        faded.record(IntSize(containerWidth, size.height.roundToInt())) {
            drawCopies(text)
            drawFades(fadePx)
        }
        drawLayer(faded)
    }

    private fun DrawScope.scrollDirection(): LayoutDirection = readingDirection ?: layoutDirection

    private fun DrawScope.drawCopies(text: GraphicsLayer) {
        val viewStart = marqueeViewStart(
            offsetPx = offsetPx,
            contentWidth = contentWidth,
            containerWidth = containerWidth,
            gapPx = loopPx - contentWidth,
            isRtl = scrollDirection() == LayoutDirection.Rtl,
        )
        if (viewStart < contentWidth) translate(left = -viewStart) { drawLayer(text) }
        if (viewStart + containerWidth > loopPx) translate(left = loopPx - viewStart) { drawLayer(text) }
    }

    /** The end always fades, because more follows there. The start does once text has left over it. */
    private fun DrawScope.drawFades(fadePx: Float) {
        val direction = scrollDirection()
        val current = fades?.takeIf { it.size == size && it.direction == direction && it.edgeColor == edgeColor }
            ?: MarqueeFades(size, direction, edgeColor, fadePx).also { fades = it }
        val fromRestPx = minOf(offsetPx, loopPx - offsetPx)
        val startAlpha = (fromRestPx / (fadePx / 2f)).coerceIn(0f, 1f)
        if (startAlpha > 0f) drawRect(current.start, alpha = startAlpha, blendMode = BlendMode.DstOut)
        drawRect(current.end, blendMode = BlendMode.DstIn)
    }
}

private class MarqueeFades(val size: Size, val direction: LayoutDirection, val edgeColor: Color, fadePx: Float) {
    private val startEdge = if (direction == LayoutDirection.Ltr) 0f else size.width
    private val endEdge = size.width - startEdge
    private val inwards = if (direction == LayoutDirection.Ltr) fadePx else -fadePx

    val start = Brush.horizontalGradient(
        colors = listOf(Color.Black, Color.Transparent),
        startX = startEdge,
        endX = startEdge + inwards,
    )
    val end = Brush.horizontalGradient(
        colors = listOf(edgeColor, Color.Transparent),
        startX = endEdge - inwards,
        endX = endEdge,
    )
}
