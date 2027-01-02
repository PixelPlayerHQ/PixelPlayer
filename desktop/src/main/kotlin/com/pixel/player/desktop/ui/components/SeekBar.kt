package com.pixel.player.desktop.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.PlaybackClock
import com.pixel.player.desktop.ui.Strings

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
    val thumb = animateDpAsState(
        if (isHovered || isDragged) size.hoveredThumb else size.thumb,
        tween(Motion.THUMB, easing = Motion.Easing),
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
            .ownLayer(horizontal = size.hoveredThumb / 2 + FOCUS_ROOM, vertical = FOCUS_ROOM)
            .hoverable(interactions)
            .focusable(interactionSource = interactions)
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
                val wave = wavePath(this.size.width, wavelength)
                val stroke = Stroke(WAVE_STROKE.toPx())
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
                        clipRect(right = played) {
                            withTransform({
                                translate(-clock.wave * wavelength, middle)
                                scale(1f, size.waveScale, Offset.Zero)
                            }) {
                                drawPath(wave, tint, style = stroke)
                            }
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

/** Half waves of a quarter of their length in height, from one wavelength before the start to the end. */
private fun wavePath(width: Float, wavelength: Float) = Path().apply {
    val half = wavelength / 2
    var direction = 1f
    var x = -half
    moveTo(x, 0f)
    while (x < width + wavelength) {
        // A quadratic curve reaches half the height of its control point.
        relativeQuadraticTo(half / 2, direction * half * 6f / 13f, half, 0f)
        direction = -direction
        x += half
    }
}

const val SEEK_STEP_MS = 5_000L
private const val REMAINING_ALPHA = 0.26f
private val WAVELENGTH = 26.dp
private val WAVE_STROKE = 4.dp
private val TRACK_GAP = 10.dp
private val END_DOT = 3.dp
internal val FOCUS_GAP = 3.dp

/** The focus ring around the thumb: gap, line and a little for its smooth edge. */
private val FOCUS_ROOM = 6.dp
