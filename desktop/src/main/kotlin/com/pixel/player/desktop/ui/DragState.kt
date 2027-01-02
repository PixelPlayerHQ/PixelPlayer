package com.pixel.player.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.ui.components.FloatingMotion
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.isMirrored
import com.pixel.player.desktop.ui.components.rememberFloating
import com.pixel.player.desktop.ui.components.veiled
import com.pixel.player.desktop.ui.songs.SongTableState
import kotlin.math.roundToInt

/** What is being dragged inside the window. */
sealed interface Dragged {
    val text: String

    /** Songs from a table, in the order of the table, which [rows] of [table] they are, if it has any. */
    class Songs(val tracks: List<Track>, val table: SongTableState? = null, val rows: Set<Long> = emptySet()) : Dragged {
        override val text = tracks.singleOrNull()?.title ?: Strings.songs(tracks.size)
    }

    /** One entry of the queue, not every copy of its song. */
    class QueueEntry(val index: Int, val track: Track) : Dragged {
        override val text get() = track.title
    }
}

/** A place that takes what is dropped on it. */
interface DropTarget {
    /** Called with every move, in root coordinates. False when [position] is not over this place. */
    fun dragOver(dragged: Dragged, position: Offset): Boolean
    fun dragLeave()
    fun drop(dragged: Dragged)

    /**
     * Where the label of the drag ends, halfway down, in root coordinates, so that it covers nothing
     * here. In a mirrored window that is its left edge. Read when the label is placed. Null leaves it at the pointer.
     */
    fun labelEdge(density: Density, isMirrored: Boolean): Offset? = null
}

/** The one drag of the window. Escape and a drop outside of every target cancel it. */
@Stable
class DragState {
    var dragged: Dragged? by mutableStateOf(null)
        private set

    /** In root coordinates. Changes with every move: read it in layout or draw lambdas. */
    var position: Offset by mutableStateOf(Offset.Unspecified)
        private set

    private val targets = ArrayList<DropTarget>()
    private var target: DropTarget? by mutableStateOf(null)

    private val lift = AnimatedFloat(0f)

    /** For the rows that are being dragged, which stay where they are until the drop. */
    fun source(ground: ColorProducer): Modifier = Modifier.veiled(ground) { 1f - (1f - DRAGGED_ALPHA) * lift.value }

    internal suspend fun lift() {
        lift.snapTo(0f)
        if (dragged != null) lift.animateTo(1f, Motion.fade(70))
    }

    internal fun labelEdge(density: Density, isMirrored: Boolean): Offset? = target?.labelEdge(density, isMirrored)

    fun register(target: DropTarget) {
        targets += target
    }

    fun unregister(target: DropTarget) {
        targets -= target
        if (this.target === target) this.target = null
    }

    fun start(dragged: Dragged, position: Offset) {
        this.dragged = dragged
        moveTo(position)
    }

    fun moveTo(position: Offset) {
        val dragged = dragged ?: return
        this.position = position
        val next = targets.firstOrNull { it.dragOver(dragged, position) }
        if (next !== target) target?.dragLeave()
        target = next
    }

    fun drop() {
        val dragged = dragged ?: return
        val target = target
        cancel()
        target?.drop(dragged)
    }

    fun cancel() {
        target?.dragLeave()
        target = null
        dragged = null
        position = Offset.Unspecified
    }

    private companion object {
        const val DRAGGED_ALPHA = 0.38f
    }
}

/** The label at the pointer during a drag, or beside the place that the pointer is over. */
@Composable
fun DragLabel(drag: DragState) {
    LaunchedEffect(drag.dragged) { drag.lift() }
    val floating = rememberFloating(drag.dragged, FloatingMotion.Tag) ?: return
    val dragged = floating.value
    // It goes out where it was let go.
    val last = remember(floating) { arrayOf(IntOffset.Zero) }
    val palette = LocalPalette.current
    Box(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints(maxWidth = 260.dp.roundToPx()))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val position = drag.position
                    if (position.isSpecified) {
                        val edge = drag.labelEdge(this, layoutDirection.isMirrored)
                        last[0] = if (edge == null) {
                            IntOffset(position.x.roundToInt() + 14.dp.roundToPx(), position.y.roundToInt() + 10.dp.roundToPx())
                        } else {
                            val margin = 8.dp.roundToPx()
                            val x = if (layoutDirection.isMirrored) {
                                edge.x.roundToInt().coerceAtMost(constraints.maxWidth - placeable.width - margin)
                            } else {
                                (edge.x.roundToInt() - placeable.width).coerceAtLeast(margin)
                            }
                            IntOffset(x, (edge.y - placeable.height / 2f).roundToInt())
                        }
                    }
                    placeable.place(last[0])
                }
            }
            .then(floating.modifier())
            .drawBehind {
                val radius = CornerRadius(10.dp.toPx())
                drawRoundRect(palette[ColorRole.Popup], cornerRadius = radius)
                drawRoundRect(palette[ColorRole.Line], cornerRadius = radius, style = Stroke(1.dp.toPx()))
            }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Label(dragged.text, Type.Menu, ColorRole.Ink)
    }
}
