package com.pixel.player.desktop.ui.songs

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.ui.AppState
import kotlin.math.roundToInt

/**
 * The rows of one table and everything that pointer and keyboard do to them. There is one hover and
 * one selection per table, so a row at rest has no state of its own.
 */
@Stable
class SongTableState(
    private val app: AppState,
    val list: LazyListState,
    tracks: List<Track>,
    var source: String,
    /** All files of a song that has several alike, by the id of the one that stands for them in a row. */
    val copies: Map<Long, List<Track>> = emptyMap(),
) {
    var tracks: List<Track> by mutableStateOf(tracks)
        private set
    private var ids: List<Long> = tracks.map { it.id }

    /** Where the pointer is over the rows, or [OUTSIDE]. */
    internal var pointerY by mutableFloatStateOf(OUTSIDE)

    /** Also follows the rows when they scroll under a pointer that stands still. */
    val hoveredIndex: Int by derivedStateOf {
        if (pointerY == OUTSIDE || app.drag.dragged != null) -1 else indexAt(pointerY)
    }

    fun update(tracks: List<Track>, source: String) {
        this.source = source
        if (tracks === this.tracks) return
        this.tracks = tracks
        ids = tracks.map { it.id }
        app.selection.retain(ids.toHashSet())
    }

    fun indexAt(y: Float): Int {
        val position = y.roundToInt()
        return list.layoutInfo.visibleItemsInfo.firstOrNull { position in it.offset until it.offset + it.size }?.index ?: -1
    }

    /** Whether the row of [track] stands for the song with the id [playingId]. */
    fun isPlaying(track: Track, playingId: Long?) =
        track.id == playingId || copies[track.id]?.any { it.id == playingId } == true

    fun isSelected(index: Int) = index in ids.indices && ids[index] in app.selection

    /** The selected songs in the order of the table. */
    fun selected(): List<Track> = tracks.filter { it.id in app.selection }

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

    fun play(index: Int) = app.play(tracks, index, source)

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
