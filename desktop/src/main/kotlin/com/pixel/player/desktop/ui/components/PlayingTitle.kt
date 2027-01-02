package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.PlaybackClock
import kotlin.math.ceil
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** One playing title on screen. A new song, another text or another size starts a new one. */
@Stable
internal class TitleState(val rank: Int) {
    var isCut by mutableStateOf(false)
    var isHovered by mutableStateOf(false)
    var isDone by mutableStateOf(false)

    /** Runs under the pointer, because that asked for it. */
    var isAsked by mutableStateOf(false)
    val isHeld: Boolean get() = isHovered && !isAsked
}

/**
 * The title of the song that plays. One that doesn't fit scrolls past once, and again
 * whenever the pointer comes to it after that. The window server moves it, so that the window draws
 * nothing; without layers of the system it stays still.
 *
 * @param songKey the entry of the queue, so that the same song again starts anew.
 * @param rank of two copies on screen that are both cut, only the higher one scrolls.
 */
@Composable
fun PlayingTitle(
    text: String,
    songKey: Long?,
    clock: PlaybackClock,
    style: TextStyle,
    color: ColorProducer,
    modifier: Modifier = Modifier,
    rank: Int = 0,
) {
    val layers = LocalSystemLayers.current
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val windowStyle = style.forWindow()
    // From its own start, whichever way the window runs: that is where it begins to move.
    val textStyle = remember(windowStyle) { windowStyle.copy(textDirection = TextDirection.Content, textAlign = TextAlign.Start) }
    val title = remember(songKey, text, textStyle, rank) { TitleState(rank) }
    val cut = remember { CutNames() }
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    LaunchedEffect(title, isHovered) {
        title.isHovered = isHovered
        if (isHovered && title.isDone) {
            title.isAsked = true
            title.isDone = false
        }
    }
    if (layers != null && title.isCut) {
        DisposableEffect(layers, title) {
            layers.titles += title
            onDispose { layers.titles -= title }
        }
    }
    val handover = rememberHandover(
        clock,
        look = {
            val isFirst = layers?.titles?.none { it !== title && it.rank > rank } == true
            if (title.isCut && !title.isDone && clock.isRunning && !Motion.isReduced && isFirst) TitleLook(text, textStyle, color(), title) else null
        },
        settleMs = HOLD_MS,
        isClocked = false,
    ) { look -> scroll(look, measurer) }
    BasicText(
        text,
        modifier.hoverable(interactions).tooltip { cut.text }.then(handover.modifier(outset = 0)),
        textStyle,
        onTextLayout = {
            title.isCut = it.hasVisualOverflow
            cut[0] = if (it.hasVisualOverflow) text else null
        },
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        color = { if (handover.isOver) Color.Transparent else color() },
    )
}

private data class TitleLook(val text: String, val style: TextStyle, val color: Color, val title: TitleState) : Look

/** The whole title and a copy of its start behind it, which ends up where the title began. */
private suspend fun LayerScope.scroll(look: TitleLook, measurer: TextMeasurer) {
    val title = look.title
    val line = measurer.measure(look.text, look.style, softWrap = false, maxLines = 1)
    val isMirrored = line.getParagraphDirection(0) == ResolvedTextDirection.Rtl
    val slot = size.width
    val height = ceil(size.height).toInt()
    val way = line.size.width + GAP.toPx()
    val tape = ceil(way + slot).toInt()
    val speed = SPEED.toPx()
    val edge = minOf(EDGE.toPx(), slot / 5)
    val clip = child(0, clips = true)
    val text = child(1, parent = 0)
    LayerBridge.place(clip, 0f, 0f, slot, size.height, 0f, slot, 0.0, 0.0, false)
    image(text, tape, height) {
        fun draw(line: TextLayoutResult, from: Float) =
            drawText(line, look.color, Offset(if (isMirrored) size.width - from - line.size.width else from, 0f))
        draw(line, 0f)
        draw(line, way)
    }

    fun show(from: Float, to: Float) = LayerBridge.update {
        fun place(passed: Float) = if (isMirrored) slot - tape + passed else -passed
        val seconds = (to - from) / speed.toDouble()
        LayerBridge.place(text, place(from), 0f, tape.toFloat(), height.toFloat(), place(to), tape.toFloat(), seconds, 0.0, false)
        // Soft at the start only while something of the title is hidden there, and not in the gap behind it.
        val turns = floatArrayOf(from, edge, way - GAP.toPx() * 0.75f, way - GAP.toPx() * 0.5f, to).filter { it in from..to }.distinct().ifEmpty { listOf(from) }
        val alphas = turns.map { x ->
            when {
                x < edge -> 1f - x / edge
                x <= way - GAP.toPx() * 0.75f -> 0f
                else -> ((x - way) / (GAP.toPx() * 0.25f) + 3f).coerceIn(0f, 1f)
            }
        }
        val times = turns.map { if (to > from) (it - from) / (to - from) else 0f }
        LayerBridge.fadeEdges(clip, edge / slot, isMirrored, times.toFloatArray(), alphas.toFloatArray(), seconds)
    }

    var passed = 0f
    while (passed < way) {
        if (title.isHeld) {
            show(passed, passed)
            do {
                snapshotFlow { title.isHeld }.first { !it }
                delay(RESUME_MS)
            } while (title.isHeld)
        }
        show(passed, way)
        val startedAt = System.nanoTime()
        withTimeoutOrNull(((way - passed) / speed * 1000).toLong()) { snapshotFlow { title.isHeld }.first { it } }
        passed = if (title.isHeld) minOf(way, passed + (System.nanoTime() - startedAt) / 1e9f * speed) else way
    }
    title.isAsked = false
    title.isDone = true
}

private const val HOLD_MS = 1_600L
private const val RESUME_MS = 600L
private val GAP = 40.dp
private val EDGE = 14.dp

/** In a second. */
private val SPEED = 32.dp
