package com.pixel.player.desktop.ui.songs

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Dragged
import com.pixel.player.desktop.ui.DropTarget
import com.pixel.player.desktop.ui.components.Anchor
import com.pixel.player.desktop.ui.components.rememberAnchor
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** What a table can do whose songs have an order of their own, as in a playlist. Null stands for the end. */
interface OwnOrder {
    fun move(rows: Set<Long>, before: Long?)
    fun insert(tracks: List<Track>, before: Long?)
    fun remove(rows: Set<Long>)
}

/** The rows of [table], or what stands in for them, as a place for drops, if the table has an order to put them into. */
@Composable
internal fun DropArea(app: AppState, table: SongTableState, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val order = table.order
    if (order == null || !table.canMove) {
        Box(modifier) { content() }
        return
    }
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val anchor = rememberAnchor()
    val drop = remember(table, order, anchor) { RowDrop(table, order, anchor) }
    LaunchedEffect(drop, density) { drop.scrollAtEdges(density) }
    DisposableEffect(app.drag, drop) {
        app.drag.register(drop)
        onDispose { app.drag.unregister(drop) }
    }
    Box(
        modifier.then(anchor.modifier).drawWithContent {
            drawContent()
            val y = drop.lineY(this) ?: return@drawWithContent
            val line = RowDrop.LINE.toPx()
            drawRect(palette[ColorRole.Primary], Offset(0f, y - line / 2), Size(size.width, line))
        },
    ) { content() }
}

/** Puts what is dropped on [table] into the gap between two rows that the pointer is at. */
@Stable
internal class RowDrop(private val table: SongTableState, private val order: OwnOrder, private val anchor: Anchor) : DropTarget {
    /** The row that the drop goes in front of. */
    private var gap by mutableIntStateOf(NONE)

    /** The position of the pointer from the top of the rows, in whole pixels. */
    private var pointerY by mutableIntStateOf(0)

    override fun dragOver(dragged: Dragged, position: Offset): Boolean {
        val bounds = anchor.bounds
        if (position !in bounds) return false
        pointerY = (position.y - bounds.top).toInt()
        follow()
        return true
    }

    private fun follow() {
        val rows = table.list.layoutInfo.visibleItemsInfo.takeIf { table.tracks.isNotEmpty() }.orEmpty()
        gap = rows.firstOrNull { pointerY < it.offset + it.size / 2 }?.index ?: ((rows.lastOrNull()?.index ?: -1) + 1)
    }

    override fun dragLeave() {
        gap = NONE
    }

    override fun drop(dragged: Dragged) {
        // The gap is gone with dragLeave by now.
        follow()
        val before = table.rowAt(gap)
        dragLeave()
        // Otherwise the list follows its first row to wherever that goes.
        table.list.requestScrollToItem(table.list.firstVisibleItemIndex, table.list.firstVisibleItemScrollOffset)
        when (dragged) {
            is Dragged.Songs -> if (dragged.table === table) order.move(dragged.rows, before) else order.insert(dragged.tracks, before)
            is Dragged.QueueEntry -> order.insert(listOf(dragged.track), before)
        }
    }

    /** Scrolls while the pointer of a drag is near the upper or lower edge, the faster the nearer. */
    suspend fun scrollAtEdges(density: Density) {
        snapshotFlow { speed(density) != 0f }.distinctUntilChanged().collectLatest { isAtEdge ->
            if (!isAtEdge) return@collectLatest
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val distance = speed(density) * (now - last) / 1e9f
                last = now
                if (table.list.scrollBy(distance) == 0f && distance != 0f) break
                follow()
            }
        }
    }

    /** In pixels per second. */
    private fun speed(density: Density): Float = with(density) {
        if (gap == NONE) return 0f
        val edge = EDGE.toPx()
        val toTop = pointerY.toFloat()
        val toBottom = anchor.bounds.height - pointerY
        val nearness = (1 - minOf(toTop, toBottom) / edge).coerceIn(0f, 1f)
        (if (toTop < toBottom) -1 else 1) * SPEED.toPx() * nearness * nearness
    }

    /** The middle of the insertion line, or null without a drag over the table. */
    fun lineY(density: Density): Float? {
        if (gap == NONE) return null
        val rows = table.list.layoutInfo.visibleItemsInfo
        val row = rows.firstOrNull { it.index == gap } ?: rows.lastOrNull() ?: return null
        val half = with(density) { LINE.toPx() } / 2
        return (if (row.index == gap) row.offset else row.offset + row.size).toFloat().coerceIn(half, anchor.bounds.height - half)
    }

    companion object {
        val LINE = 2.dp
        private const val NONE = -1
        private val EDGE = 28.dp
        private val SPEED = 420.dp
    }
}
