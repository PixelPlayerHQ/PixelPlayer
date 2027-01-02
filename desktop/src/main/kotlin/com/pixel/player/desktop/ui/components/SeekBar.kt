package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.PlaybackClock
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.isCommandPressed
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode

/** Sizes of a seek bar. The full window player draws it larger than the footer. */
@Immutable
data class SeekBarSize(
    val height: Dp = 22.dp,
    val track: Dp = 4.dp,
    val thumb: Dp = 12.dp,
    val hoveredThumb: Dp = 15.dp,
    val heldThumb: Dp = 17.dp,
    /** Stretches the wave and its line vertically. */
    val waveScale: Float = 1f,
)

/**
 * The wavy progress bar. The wave moves only while [isPlaying]; paused, it lies down and the played
 * part is straight. A click sends the thumb there, a drag holds it.
 * [background] is the plain colour behind it.
 */
@Composable
fun SeekBar(
    clock: PlaybackClock,
    durationMs: Long,
    isPlaying: Boolean,
    color: ColorProducer,
    background: ColorProducer,
    modifier: Modifier = Modifier,
    size: SeekBarSize = SeekBarSize(),
) {
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val isFocused by interactions.collectIsFocusedAsState()
    val inputMode = LocalInputModeManager.current
    var isHeld by remember { mutableStateOf(false) }
    val pointerX = remember { mutableFloatStateOf(0f) }
    val thumb = animateFloatAsState(
        (if (isHeld) size.heldThumb else if (isHovered) size.hoveredThumb else size.thumb).value,
        if (isHovered || isHeld) Motion.react else Motion.travel,
    )
    // The height of the wave, from none to all of it.
    val swing = remember { AnimatedFloat(if (isPlaying) 1f else 0f) }
    LaunchedEffect(isPlaying) { swing.animateTo(if (isPlaying) 1f else 0f, Motion.move(if (isPlaying) 150 else 115)) }
    val outset = with(LocalDensity.current) { ceil(size.hoveredThumb.toPx() / 2).toInt() }
    val handover = rememberHandover(
        clock,
        look = {
            // Also under a pointer that stands still, as it may do for hours.
            val rest = if (isHovered) size.hoveredThumb else size.thumb
            val isAtRest = !isHeld && thumb.value == rest.value && swing.value == 1f && !clock.isGliding &&
                !(isFocused && inputMode.inputMode == InputMode.Keyboard)
            if (isPlaying && clock.isRunning && durationMs > 0 && isAtRest) SteadyLook(background(), color(), BarLook(durationMs, rest)) else null
        },
    ) { look -> showPlaying(clock, size, look, outset) }
    Spacer(
        modifier
            .height(size.height)
            .semantics {
                contentDescription = Strings.Seek
                // Read without observing: the position changes with every frame.
                val position = Snapshot.withoutReadObservation { clock.now() }
                stateDescription = Strings.position(position, durationMs)
                progressBarRangeInfo = ProgressBarRangeInfo(
                    position.toFloat().coerceAtMost(durationMs.toFloat()),
                    0f..durationMs.coerceAtLeast(1).toFloat(),
                )
                setProgress {
                    clock.seekTo(it.toLong())
                    true
                }
            }
            .onKeyEvent { event ->
                val delta = when (event.key) {
                    Key.DirectionLeft -> -SEEK_STEP_MS
                    Key.DirectionRight -> SEEK_STEP_MS
                    else -> return@onKeyEvent false
                }
                if (event.isCommandPressed) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) clock.seekBy(delta)
                true
            }
            .then(if (isHovered || isHeld) Modifier.seekTime(pointerX, durationMs, size.hoveredThumb) else Modifier)
            .ownLayer(horizontal = size.heldThumb / 2 + FOCUS_ROOM, vertical = FOCUS_ROOM)
            .then(handover.modifier(outset))
            .hoverable(interactions)
            .focusable(interactionSource = interactions)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) pointerX.floatValue = awaitPointerEvent(PointerEventPass.Initial).changes.first().position.x
                }
            }
            .pointerInput(clock, durationMs) {
                if (durationMs <= 0) return@pointerInput
                fun positionAt(x: Float) = (x / this.size.width * durationMs).toLong().coerceIn(0, durationMs)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    isHeld = true
                    var x = down.position.x
                    var isDragged = false
                    val isReleased = drag(down.id) { change ->
                        change.consume()
                        x = change.position.x
                        isDragged = isDragged || abs(x - down.position.x) >= DRAG_SLOP.toPx()
                        if (isDragged) clock.scrubTo(positionAt(x))
                    }
                    isHeld = false
                    if (isReleased) clock.seekTo(positionAt(x)) else if (isDragged) clock.cancelScrub()
                }
            }
            .drawWithCache {
                val wavelength = WAVELENGTH.toPx()
                val waveHeight = waveHeight(this.size.height, size.waveScale)
                val wave = waveBrush(wavelength, waveHeight, WAVE_STROKE.toPx(), size.waveScale)
                var waveTint = color()
                var waveFilter = ColorFilter.tint(waveTint)
                val trackHeight = size.track.toPx()
                val trackTop = (this.size.height - trackHeight) / 2
                val trackRadius = CornerRadius(trackHeight / 2)
                val middle = this.size.height / 2
                val end = this.size.width
                val gap = TRACK_GAP.toPx()
                val dot = END_DOT.toPx() / 2
                val path = Path()
                val stroke = Stroke(WAVE_STROKE.toPx() * size.waveScale)
                onDrawBehind {
                    val tint = color()
                    val position = if (handover.isOver) Snapshot.withoutReadObservation { clock.now() } else clock.positionMs
                    val played = if (durationMs > 0) end * (position.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    val remaining = (played + gap).coerceAtMost(end)
                    drawRoundRect(
                        tint,
                        topLeft = Offset(remaining, trackTop),
                        size = Size(end - remaining, trackHeight),
                        cornerRadius = trackRadius,
                        alpha = REMAINING_ALPHA,
                    )
                    drawCircle(tint, dot, Offset(end - 1.dp.toPx() - dot, middle))
                    val swing = swing.value
                    if (swing > 0f && swing < 1f) {
                        val shift = (if (handover.isOver) Snapshot.withoutReadObservation { clock.waveNow() } else clock.wave) * wavelength
                        path.rewind()
                        path.addWave(wavelength, played + shift, WAVE_SWING * size.waveScale * swing)
                        clipRect(0f, 0f, played, this.size.height) { translate(-shift, middle) { drawPath(path, tint, style = stroke) } }
                    } else if (swing >= 1f) {
                        if (waveTint != tint) {
                            waveTint = tint
                            waveFilter = ColorFilter.tint(tint)
                        }
                        val shift = (if (handover.isOver) Snapshot.withoutReadObservation { clock.waveNow() } else clock.wave) * wavelength
                        translate(-shift, middle - waveHeight / 2f) {
                            drawRect(wave, Offset(shift, 0f), Size(played, waveHeight.toFloat()), colorFilter = waveFilter)
                        }
                    } else {
                        drawRoundRect(tint, Offset(0f, trackTop), Size(played, trackHeight), trackRadius)
                    }
                    val radius = thumb.value.dp.toPx() / 2
                    drawCircle(tint, radius, Offset(played, middle))
                    if (isFocused && inputMode.inputMode == InputMode.Keyboard) {
                        drawCircle(tint, radius + FOCUS_GAP.toPx() + 1.dp.toPx(), Offset(played, middle), style = Stroke(2.dp.toPx()))
                    }
                }
            },
    )
}

/** What of the bar doesn't change with its colours. */
private data class BarLook(val durationMs: Long, val thumb: Dp)

/** The same picture as above in layers, which the window server moves to the end of the song by itself. */
private suspend fun LayerScope.showPlaying(clock: PlaybackClock, sizes: SeekBarSize, look: SteadyLook, outset: Int) {
    val (durationMs, thumbSize) = look.content as BarLook
    val end = size.width - outset * 2
    val middle = size.height / 2
    val dot = END_DOT.toPx() / 2
    base(look.background) { drawCircle(look.color, dot, Offset(outset + end - 1.dp.toPx() - dot, middle)) }

    val remaining = child(0)
    val trackHeight = sizes.track.toPx()
    val cap = ceil(trackHeight / 2).toInt()
    image(remaining, cap * 2 + 1, trackHeight.roundToInt(), cap) {
        drawRoundRect(look.color, cornerRadius = CornerRadius(trackHeight / 2), alpha = REMAINING_ALPHA)
    }

    val played = child(1, clips = true)
    val wave = child(2, parent = 1)
    val wavelength = WAVELENGTH.toPx()
    val waveHeight = waveHeight(size.height, sizes.waveScale)
    val waveWidth = ceil(end + wavelength).toInt()
    image(wave, waveWidth, waveHeight) {
        drawRect(waveBrush(wavelength, waveHeight, WAVE_STROKE.toPx(), sizes.waveScale), colorFilter = ColorFilter.tint(look.color))
    }

    val thumb = child(3)
    val radius = thumbSize.toPx() / 2
    val thumbSide = ceil(radius).toInt() * 2 + 2
    image(thumb, thumbSide, thumbSide) { drawCircle(look.color, radius) }

    while (true) {
        val position = clock.now()
        val startedAt = System.nanoTime()
        fun expected() = position + (System.nanoTime() - startedAt) / 1_000_000
        LayerBridge.update {
            val x = end * (position.toFloat() / durationMs).coerceIn(0f, 1f)
            val seconds = (durationMs - position) / 1000.0
            val shift = clock.waveNow()
            val rest = (x + TRACK_GAP.toPx()).coerceAtMost(end)
            // It ends where the gap before it reaches the end of the bar.
            val restSeconds = seconds * (end - rest) / (end - x).coerceAtLeast(1f)
            LayerBridge.place(
                remaining, outset + rest, middle - trackHeight / 2, end - rest, trackHeight, outset + end, 0f, restSeconds, 0.0, false,
            )
            LayerBridge.place(
                played, outset.toFloat(), middle - waveHeight / 2f, x, waveHeight.toFloat(), outset.toFloat(), end, seconds, 0.0, false,
            )
            val waveSeconds = if (Motion.isReduced) 0.0 else Motion.WAVE / 1000.0
            val from = if (Motion.isReduced) -shift * wavelength else 0f
            val to = if (Motion.isReduced) from else -wavelength
            LayerBridge.place(
                wave, from, 0f, waveWidth.toFloat(), waveHeight.toFloat(), to, waveWidth.toFloat(), waveSeconds, shift * waveSeconds, true,
            )
            LayerBridge.place(
                thumb, outset + x - thumbSide / 2f, middle - thumbSide / 2f, thumbSide.toFloat(), thumbSide.toFloat(),
                outset + end - thumbSide / 2f, thumbSide.toFloat(), seconds, 0.0, false,
            )
        }
        // The song may also jump from outside, or wait for a slow drive.
        do clock.awaitSeek(CHECK_MS) while (abs(clock.now() - expected()) < MAX_DRIFT_MS)
    }
}

/** As odd or even as the element, so that the picture lies on whole pixels in its middle. */
private fun Density.waveHeight(elementHeight: Float, scale: Float): Int =
    (((WAVE_HEIGHT + WAVE_STROKE).toPx() * scale).roundToInt() + 2)
        .let { if ((elementHeight.roundToInt() - it) % 2 == 0) it else it + 1 }

/**
 * A clipped layer that is this much larger than the element. The window repaints only the layers
 * that changed, so what moves all the time must not share one with what stands still.
 */
internal fun Modifier.ownLayer(horizontal: Dp = 0.dp, vertical: Dp = 0.dp): Modifier = this
    .layout { measurable, constraints ->
        val x = horizontal.roundToPx()
        val y = vertical.roundToPx()
        val placeable = measurable.measure(constraints.offset(x * 2, y * 2))
        layout(placeable.width - x * 2, placeable.height - y * 2) { placeable.place(-x, -y) }
    }
    .clipToBounds()
    .padding(horizontal, vertical)

/**
 * One wavelength as a picture that repeats. A path that moves by less than a pixel in every frame
 * is turned into pixels anew each time, and the graphics memory keeps those of the last seconds.
 */
private fun Density.waveBrush(wavelength: Float, height: Int, stroke: Float, scaleY: Float): ShaderBrush {
    val width = wavelength.roundToInt().coerceAtLeast(1)
    val tile = ImageBitmap(width, height)
    CanvasDrawScope().draw(this, LayoutDirection.Ltr, Canvas(tile), Size(width.toFloat(), height.toFloat())) {
        withTransform({
            translate(0f, height / 2f)
            scale(1f, scaleY, Offset.Zero)
        }) {
            drawPath(Path().apply { addWave(width.toFloat(), width.toFloat(), WAVE_SWING) }, Color.White, style = Stroke(stroke))
        }
    }
    val shader = tile.asSkiaBitmap().setImmutable().makeShader(
        FilterTileMode.REPEAT,
        FilterTileMode.CLAMP,
        FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE),
        Matrix33.makeScale(wavelength / width, 1f),
    )
    return ShaderBrush(shader.asComposeShader())
}

/** Half waves as high as [swing] of their length, from before the start to after [end]. */
private fun Path.addWave(wavelength: Float, end: Float, swing: Float) {
    val half = wavelength / 2
    var direction = 1f
    var x = -half
    moveTo(x, 0f)
    while (x < end + half) {
        // A quadratic curve reaches half the height of its control point.
        relativeQuadraticTo(half / 2, direction * half * swing, half, 0f)
        direction = -direction
        x += half
    }
}

const val SEEK_STEP_MS = 5_000L

/** Of half a wave, twice as high as the wave gets. */
private const val WAVE_SWING = 6f / 13f
private val DRAG_SLOP = 3.dp
private const val CHECK_MS = 1_000L
private const val MAX_DRIFT_MS = 150L
private const val REMAINING_ALPHA = 0.26f
private val WAVELENGTH = 26.dp
private val WAVE_STROKE = 4.dp
private val WAVE_HEIGHT = 6.dp
private val TRACK_GAP = 10.dp
private val END_DOT = 3.dp
internal val FOCUS_GAP = 3.dp

/** The focus ring around the thumb: gap, line and a little for its smooth edge. */
private val FOCUS_ROOM = 6.dp
