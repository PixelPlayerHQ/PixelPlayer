package com.pixel.player.desktop.ui.queue

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.player.QueueItem
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Dragged
import com.pixel.player.desktop.ui.DropTarget
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Anchor
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.appearing
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.components.rememberListMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

/** Sizes of the rows, which the side panel and the full window player choose. */
@Immutable
data class QueueSizes(
    /** What the rows lie on. */
    val ground: ColorRole,
    val row: Dp,
    val rowRadius: Dp,
    val rowStart: Dp,
    val rowEnd: Dp,
    /** Between the button, the time and the grip. */
    val rowGap: Dp,
    val art: Dp,
    val artRadius: Dp,
    val artGap: Dp,
    val title: TextStyle,
    val artist: TextStyle,
    /** Null leaves the time out. */
    val time: TextStyle?,
)

/** "Up next" and the menu of the queue. Height and padding come from [modifier]. */
@Composable
fun UpNextHeader(app: AppState, title: TextStyle, modifier: Modifier = Modifier) {
    val anchor = rememberAnchor()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Label(Strings.UpNext, title, ColorRole.Primary, Modifier.semantics { heading() })
        Spacer(Modifier.weight(1f))
        IconButton(
            Glyph.More,
            Strings.QueueOptions,
            onClick = {
                val queue = app.player.state.value.queue.map { it.track }
                app.menus.open(
                    anchor.bounds,
                    buildList {
                        if (queue.isNotEmpty()) add(MenuEntry.Item(Strings.SaveAsPlaylist, glyph = Glyph.Queue) { app.playlists.startNew(queue.distinctBy { it.id }) })
                        add(MenuEntry.Item(Strings.ClearUpNext, glyph = Glyph.Close) { app.player.clearUpcoming() })
                    },
                )
            },
            anchor.modifier,
        )
    }
}

/**
 * What plays after the current song. A row starts on a click, moves by dragging and takes songs
 * that are dropped between the rows.
 */
@Composable
fun QueueList(app: AppState, sizes: QueueSizes, modifier: Modifier = Modifier) {
    val playback by app.player.state.collectAsState()
    val first = playback.index + 1
    val upcoming = remember(playback.queue, first) { playback.queue.subList(first.coerceAtMost(playback.queue.size), playback.queue.size) }
    val list = rememberLazyListState()
    val palette = LocalPalette.current
    val anchor = rememberAnchor()
    val firstNow by rememberUpdatedState(first)
    val upcomingNow by rememberUpdatedState(upcoming)
    val drop = remember(app, list, anchor) { QueueDrop(app, list, anchor) { firstNow } }

    DisposableEffect(app.drag, drop) {
        app.drag.register(drop)
        onDispose { app.drag.unregister(drop) }
    }
    LaunchedEffect(drop) {
        snapshotFlow { drop.edge }.collectLatest { edge ->
            while (edge != 0) {
                withFrameNanos { }
                list.scrollBy(edge * EDGE_SPEED)
                drop.follow()
            }
        }
    }

    if (upcoming.isEmpty()) {
        Box(modifier.then(anchor.modifier).fillMaxSize().then(appearing(sizes.ground)).padding(horizontal = 16.dp), Alignment.Center) {
            Label(Strings.EmptyQueue, Type.StageMessage, ColorRole.StageSub)
        }
        return
    }
    val ground = sizes.ground.producer()
    val motion = rememberListMotion(list, remember(upcoming) { upcoming.map { it.key } }, moveMs = 175, dissolveMs = 115)
    val dragged = (app.drag.dragged as? Dragged.QueueEntry)?.index
    LazyColumn(
        modifier
            .then(anchor.modifier)
            .then(motion.list(ground))
            .pointerInput(app, list) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!currentEvent.buttons.isPrimaryPressed || currentEvent.keyboardModifiers.isCtrlPressed) return@awaitEachGesture
                    val row = list.layoutInfo.visibleItemsInfo.firstOrNull {
                        down.position.y.roundToInt() in it.offset until it.offset + it.size
                    } ?: return@awaitEachGesture
                    var isDragging = false
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.first()
                        if (!isDragging && (change.position - down.position).getDistance() > DRAG_SLOP.toPx()) {
                            val item = upcomingNow.getOrNull(row.index) ?: break
                            isDragging = true
                            app.drag.start(Dragged.QueueEntry(firstNow + row.index, item.track), anchor.toRoot(change.position))
                        }
                        if (isDragging) {
                            change.consume()
                            app.drag.moveTo(anchor.toRoot(change.position))
                        }
                        if (change.changedToUpIgnoreConsumed()) {
                            if (isDragging) app.drag.drop()
                            break
                        }
                    }
                }
            }
            .drawWithContent {
                drawContent()
                val y = drop.lineY(this) ?: return@drawWithContent
                val line = LINE.toPx()
                drawRect(palette[ColorRole.Primary], Offset(0f, y - line / 2), Size(size.width, line))
            },
        list,
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        itemsIndexed(upcoming, key = { _, item -> item.key }, contentType = { _, _ -> 0 }) { index, item ->
            QueueRow(app, item, sizes, index = first + index, motion.row(this).then(if (first + index == dragged) app.drag.source(ground) else Modifier))
        }
    }
}

@Composable
private fun QueueRow(app: AppState, item: QueueItem, sizes: QueueSizes, index: Int, modifier: Modifier) {
    val track = item.track
    val muted = ColorRole.Muted.producer()
    Row(
        modifier
            .fillMaxWidth()
            .height(sizes.row)
            .control(
                onClick = { app.playQueueItem(index, track) },
                foreground = ColorRole.Ink.producer(),
                corners = remember(sizes.rowRadius) { Corners(sizes.rowRadius) },
                feedback = Feedback.Row,
                onContextMenu = { position ->
                    app.menus.openAt(
                        position,
                        listOf(
                            MenuEntry.Title(track.title),
                            MenuEntry.Item(Strings.PlayNow, glyph = Glyph.Play) { app.playQueueItem(index, track) },
                            MenuEntry.Item(Strings.AddToPlaylist, glyph = Glyph.Add) { app.playlists.choose(listOf(track)) },
                            MenuEntry.Item(Strings.RemoveFromQueue, glyph = Glyph.Minus) { app.player.removeFromQueue(setOf(index)) },
                        ),
                    )
                },
            )
            .padding(start = sizes.rowStart, end = sizes.rowEnd),
        horizontalArrangement = Arrangement.spacedBy(sizes.rowGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(sizes.artGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val cover = app.coverOf(track)
            val isRound = rememberIsRound(app, cover)
            Cover(cover, sizes.art, if (isRound) sizes.art / 2 else sizes.artRadius, Modifier.size(sizes.art))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Label(track.title, sizes.title, ColorRole.Ink)
                Label(Strings.artist(track), sizes.artist, ColorRole.Text)
            }
        }
        if (sizes.time != null) Label(Strings.time(track.durationMs), sizes.time, muted)
        Icon(Glyph.Grip, 17.dp, muted)
    }
}

/** Whether to draw a cover as a circle. Known covers keep their shape from the first frame on. */
@Composable
fun rememberIsRound(app: AppState, coverId: Long?): Boolean {
    if (coverId == null) return false
    val isRound by produceState(app.knownRoundCover(coverId) ?: false, app, coverId) { value = app.isRoundCover(coverId) }
    return isRound
}

/** Finds the gap between two rows that a drag points at and puts what is dropped there. */
private class QueueDrop(
    private val app: AppState,
    private val list: LazyListState,
    private val anchor: Anchor,
    private val first: () -> Int,
) : DropTarget {
    /** The row that the drop goes in front of, counted from the first upcoming song. */
    private var gap by mutableIntStateOf(NONE)

    /** -1 and 1 while the pointer is near the upper or lower edge, where the list scrolls by itself. */
    var edge by mutableIntStateOf(0)
        private set
    private var lastY = 0f

    override fun dragOver(dragged: Dragged, position: Offset): Boolean {
        val bounds = anchor.bounds
        if (position !in bounds) return false
        lastY = position.y - bounds.top
        follow()
        edge = when {
            lastY < EDGE -> -1
            lastY > bounds.height - EDGE -> 1
            else -> 0
        }
        return true
    }

    /** The rows moved under a pointer that stands still. */
    fun follow() {
        val rows = list.layoutInfo.visibleItemsInfo
        val row = rows.firstOrNull { lastY < it.offset + it.size / 2 }
        gap = row?.index ?: ((rows.lastOrNull()?.index ?: -1) + 1)
    }

    override fun dragLeave() {
        gap = NONE
        edge = 0
    }

    override fun drop(dragged: Dragged) {
        // The gap is gone with dragLeave by now, so it is found again from the last position.
        follow()
        val at = first() + gap
        dragLeave()
        // Otherwise the list follows its first row to wherever that goes.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        when (dragged) {
            is Dragged.Songs -> app.player.insertIntoQueue(dragged.tracks, at)
            is Dragged.QueueEntry -> {
                val to = if (dragged.index < at) at - 1 else at
                if (to != dragged.index) app.player.moveInQueue(dragged.index, to)
            }
        }
    }

    /** The middle of the insertion line, or null without a drag over the list. */
    fun lineY(density: Density): Float? {
        if (gap == NONE) return null
        val rows = list.layoutInfo.visibleItemsInfo
        val row = rows.firstOrNull { it.index == gap } ?: rows.lastOrNull()
        val y = if (row == null) 0 else if (row.index == gap) row.offset else row.offset + row.size
        val half = with(density) { LINE.toPx() } / 2
        return y.toFloat().coerceIn(half, anchor.bounds.height - half)
    }

    /** Beside the panel, over the library, at the height of the line. */
    override fun labelEdge(density: Density, isMirrored: Boolean): Offset? {
        val y = lineY(density) ?: return null
        val bounds = anchor.bounds
        val distance = with(density) { LABEL_DISTANCE.toPx() }
        return Offset(if (isMirrored) bounds.right + distance else bounds.left - distance, bounds.top + y)
    }

    private companion object {
        const val NONE = -1
        const val EDGE = 56f
    }
}

private val DRAG_SLOP = 4.dp
private val LINE = 2.dp

/** From the rows to the label of a drag: the 10 that the side panel insets them by, and 12 outside of it. */
private val LABEL_DISTANCE = 22.dp
private const val EDGE_SPEED = 10f
