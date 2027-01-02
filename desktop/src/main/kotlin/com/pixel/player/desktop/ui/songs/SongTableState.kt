package com.pixel.player.desktop.ui.songs

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.RowLight
import com.pixel.player.desktop.ui.songMenu
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The rows of one table and everything that pointer and keyboard do to them. There is one hover and
 * one selection per table, so a row at rest has no state of its own.
 *
 * A row is known by the id of its song, or by that of its place in a playlist, which can have a song
 * twice. The selection holds these ids.
 */
@Stable
class SongTableState(
    private val app: AppState,
    val list: LazyListState,
    tracks: List<Track>,
    var source: String,
    /** All files of a song that has several alike, by the id of the one that stands for them in a row. */
    val copies: Map<Long, List<Track>> = emptyMap(),
    /** The ids of the places that [tracks] have. Null when each song is there once. */
    places: List<Long>? = null,
    /** Null when the songs are those of the library, and not of a list that a person made. */
    val order: OwnOrder? = null,
    /** False while the rows of such a list are sorted by a column. */
    val canMove: Boolean = order != null,
) {
    var tracks: List<Track> by mutableStateOf(tracks)
        private set
    /** The ids of all rows. */
    internal var ids: List<Long> = places ?: tracks.map { it.id }
        private set

    /** Where the pointer is over the rows, or [OUTSIDE]. */
    internal var pointerY by mutableFloatStateOf(OUTSIDE)

    /** Also follows the rows when they scroll under a pointer that stands still. */
    val hoveredIndex: Int by derivedStateOf {
        if (pointerY == OUTSIDE || app.drag.dragged != null) -1 else indexAt(pointerY)
    }

    /** The light of the pointer and that of the selection on the rows. */
    internal val hover = RowLight(-1)
    internal val picked = RowLight(app.selection.ids)

    /** The id of the song that plays, for the mark in its row. */
    internal val playing = RowLight(app.player.state.value.current?.id)

    /** Keeps both where they belong. */
    internal suspend fun light() = coroutineScope {
        launch { snapshotFlow { hoveredIndex }.collectLatest { hover.moveTo(it, Motion.fade(75)) } }
        snapshotFlow { app.selection.ids }.collectLatest { picked.moveTo(it, Motion.react) }
    }

    fun update(tracks: List<Track>, source: String, places: List<Long>? = null) {
        this.source = source
        if (tracks === this.tracks) return
        this.tracks = tracks
        ids = places ?: tracks.map { it.id }
        app.selection.retain(ids.toHashSet())
    }

    fun indexAt(y: Float): Int {
        val position = y.roundToInt()
        return list.layoutInfo.visibleItemsInfo.firstOrNull { position in it.offset until it.offset + it.size }?.index ?: -1
    }

    /** Whether the row of [track] stands for the song with the id [playingId]. */
    fun isPlaying(track: Track, playingId: Long?) =
        track.id == playingId || copies[track.id]?.any { it.id == playingId } == true

    /** The id of the row at [index], or null behind the last one. */
    fun rowAt(index: Int): Long? = ids.getOrNull(index)

    fun isSelected(index: Int) = index in ids.indices && ids[index] in app.selection

    /** The selected songs in the order of the table. */
    fun selected(): List<Track> = tracks.filterIndexed { index, _ -> ids[index] in app.selection }

    fun select(index: Int, isRange: Boolean, isToggle: Boolean) {
        val id = ids.getOrNull(index) ?: return
        when {
            isRange -> app.selection.extendTo(id, ids)
            isToggle -> app.selection.toggle(id)
            else -> app.selection.set(id)
        }
    }

    fun selectAll() = app.selection.setAll(ids)

    /** What a menu or drag on the row at [index] acts on: the selection if it is part of it. */
    fun affectedBy(index: Int): List<Track> = if (isSelected(index)) selected() else listOf(tracks[index])

    fun rowsAffectedBy(index: Int): Set<Long> = if (isSelected(index)) app.selection.ids else setOf(ids[index])

    fun menuFor(index: Int): List<MenuEntry> {
        val rows = rowsAffectedBy(index)
        return app.songMenu(affectedBy(index), onRemove = order?.let { { it.remove(rows) } })
    }

    /** False when rows of this table can't be removed, or none is selected. */
    fun removeSelected(): Boolean {
        if (order == null || app.selection.isEmpty) return false
        order.remove(app.selection.ids)
        return true
    }

    /** Moves the selection one row up or down, where the order is the table's own. */
    fun moveSelected(isUp: Boolean): Boolean {
        if (order == null || !canMove || app.selection.isEmpty) return false
        val rows = ids.indices.filter(::isSelected)
        val target = if (isUp) rows.first() - 1 else rows.last() + 2
        if (target in 0..ids.size) {
            order.move(app.selection.ids, rowAt(target))
            show(if (isUp) target else target - 1)
        }
        return true
    }

    /** Says why instead when that song can't play now. */
    fun play(index: Int) {
        if (app.servers.checkPlayable(tracks[index])) app.play(tracks, index, source)
    }

    fun playLead(): Boolean {
        val index = leadIndex()
        if (index < 0) return false
        play(index)
        return true
    }

    /** Moves the lead by [rows] and keeps it on screen. The first move starts at the first visible row. */
    fun moveLead(rows: Int, isRange: Boolean) {
        val lead = leadIndex()
        moveLeadTo(if (lead < 0) list.firstVisibleItemIndex else lead + rows, isRange)
    }

    fun moveLeadTo(index: Int, isRange: Boolean) {
        if (ids.isEmpty()) return
        val target = index.coerceIn(ids.indices)
        select(target, isRange, isToggle = false)
        show(target)
    }

    /** As many rows as Page Up and Page Down move by. */
    val page: Int get() = (list.layoutInfo.visibleItemsInfo.size - 2).coerceAtLeast(1)

    private fun leadIndex() = app.selection.lead?.let(ids::indexOf) ?: -1

    private fun show(index: Int) {
        val layout = list.layoutInfo
        val rows = layout.visibleItemsInfo
        val height = rows.firstOrNull()?.size ?: return
        // Without the space after the last row, so that the lead never touches the edge.
        val viewport = layout.viewportEndOffset - layout.afterContentPadding
        val row = rows.firstOrNull { it.index == index }
        when {
            row == null && index < list.firstVisibleItemIndex || row != null && row.offset < 0 -> list.requestScrollToItem(index)
            row == null || row.offset + row.size > viewport -> list.requestScrollToItem(index, height - viewport)
        }
    }

    internal companion object {
        const val OUTSIDE = Float.NEGATIVE_INFINITY
    }
}
