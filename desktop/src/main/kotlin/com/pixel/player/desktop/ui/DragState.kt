package com.pixel.player.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.ui.components.Label
import kotlin.math.roundToInt

/** What is being dragged inside the window. */
sealed interface Dragged {
    val text: String

    /** Songs from a table, in the order of the table. */
    class Songs(val tracks: List<Track>) : Dragged {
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
    private var target: DropTarget? = null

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
}

/** The label at the pointer during a drag. */
@Composable
fun DragLabel(drag: DragState) {
    val dragged = drag.dragged ?: return
    val palette = LocalPalette.current
    Box(
        Modifier
            .offset {
                val position = drag.position
                if (!position.isSpecified) return@offset IntOffset.Zero
                IntOffset(position.x.roundToInt() + 14.dp.roundToPx(), position.y.roundToInt() + 10.dp.roundToPx())
            }
            .widthIn(max = 260.dp)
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
