package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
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
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.PlaybackClock
import com.pixel.player.desktop.ui.Strings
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
    /** Stretches the wave and its line vertically. */
    val waveScale: Float = 1f,
)

/** The wavy progress bar. The wave moves only while [isPlaying]; paused, the played part is straight. */
@Composable
fun SeekBar(
    clock: PlaybackClock,
    durationMs: Long,
    isPlaying: Boolean,
    color: ColorProducer,
    modifier: Modifier = Modifier,
    size: SeekBarSize = SeekBarSize(),
) {
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val isFocused by interactions.collectIsFocusedAsState()
    val inputMode = LocalInputModeManager.current
    var isDragged by remember { mutableStateOf(false) }
    val pointerX = remember { mutableFloatStateOf(0f) }
    val thumb = animateDpAsState(
        if (isHovered || isDragged) size.hoveredThumb else size.thumb,
        Motion.tween(Motion.THUMB),
    )
    Spacer(
        modifier
            .height(size.height)
            .semantics {
                contentDescription = Strings.Seek
                // Read without observing: the position changes with every frame.
                val position = Snapshot.withoutReadObservation { clock.positionMs }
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
                if (event.isMetaPressed) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) clock.seekBy(delta)
                true
            }
            .then(if (isHovered || isDragged) Modifier.seekTime(pointerX, durationMs, size.hoveredThumb) else Modifier)
            .ownLayer(horizontal = size.hoveredThumb / 2 + FOCUS_ROOM, vertical = FOCUS_ROOM)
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
                    isDragged = true
                    clock.scrubTo(positionAt(down.position.x))
                    val isReleased = drag(down.id) { change ->
                        change.consume()
                        clock.scrubTo(positionAt(change.position.x))
                    }
                    isDragged = false
                    if (isReleased) clock.seekTo(clock.positionMs) else clock.cancelScrub()
                }
            }
            .drawWithCache {
                val wavelength = WAVELENGTH.toPx()
                // As odd or even as the element, so that the picture lies on whole pixels in its middle.
                val waveHeight = (((WAVE_HEIGHT + WAVE_STROKE).toPx() * size.waveScale).roundToInt() + 2)
                    .let { if ((this.size.height.roundToInt() - it) % 2 == 0) it else it + 1 }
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
                onDrawBehind {
                    val tint = color()
                    val played = if (durationMs > 0) end * (clock.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    val remaining = (played + gap).coerceAtMost(end)
                    drawRoundRect(
                        tint,
                        topLeft = Offset(remaining, trackTop),
                        size = Size(end - remaining, trackHeight),
                        cornerRadius = trackRadius,
                        alpha = REMAINING_ALPHA,
                    )
                    drawCircle(tint, dot, Offset(end - 1.dp.toPx() - dot, middle))
                    if (isPlaying) {
                        if (waveTint != tint) {
                            waveTint = tint
                            waveFilter = ColorFilter.tint(tint)
                        }
                        val shift = clock.wave * wavelength
                        translate(-shift, middle - waveHeight / 2f) {
                            drawRect(wave, Offset(shift, 0f), Size(played, waveHeight.toFloat()), colorFilter = waveFilter)
                        }
                    } else {
                        drawRoundRect(tint, Offset(0f, trackTop), Size(played, trackHeight), trackRadius)
                    }
                    val radius = thumb.value.toPx() / 2
                    drawCircle(tint, radius, Offset(played, middle))
                    if (isFocused && inputMode.inputMode == InputMode.Keyboard) {
                        drawCircle(tint, radius + FOCUS_GAP.toPx() + 1.dp.toPx(), Offset(played, middle), style = Stroke(2.dp.toPx()))
                    }
                }
            },
    )
}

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
            drawPath(wavePath(width.toFloat()), Color.White, style = Stroke(stroke))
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

/** Half waves of a quarter of their length in height, from before the start to after the end of one wavelength. */
private fun wavePath(wavelength: Float) = Path().apply {
    val half = wavelength / 2
    var direction = 1f
    moveTo(-half, 0f)
    repeat(4) {
        // A quadratic curve reaches half the height of its control point.
        relativeQuadraticTo(half / 2, direction * half * 6f / 13f, half, 0f)
        direction = -direction
    }
}

const val SEEK_STEP_MS = 5_000L
private const val REMAINING_ALPHA = 0.26f
private val WAVELENGTH = 26.dp
private val WAVE_STROKE = 4.dp
private val WAVE_HEIGHT = 6.dp
private val TRACK_GAP = 10.dp
private val END_DOT = 3.dp
internal val FOCUS_GAP = 3.dp

/** The focus ring around the thumb: gap, line and a little for its smooth edge. */
private val FOCUS_ROOM = 6.dp
