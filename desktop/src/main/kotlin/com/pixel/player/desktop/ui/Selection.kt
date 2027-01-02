package com.pixel.player.desktop.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The selected rows of the visible song table. [lead] is where the keyboard is and [anchor] where
 * a range began. Ids, so that it survives sorting.
 */
@Stable
class Selection {
    var ids: Set<Long> by mutableStateOf(emptySet())
        private set
    var lead: Long? by mutableStateOf(null)
        private set
    private var anchor: Long? = null

    val isEmpty get() = ids.isEmpty()

    operator fun contains(id: Long) = id in ids

    fun set(id: Long) {
        ids = setOf(id)
        lead = id
        anchor = id
    }

    fun toggle(id: Long) {
        ids = if (id in ids) ids - id else ids + id
        lead = id
        anchor = id
    }

    /** From the anchor to [id] in the order of [visible]. */
    fun extendTo(id: Long, visible: List<Long>) {
        val from = visible.indexOf(anchor)
        val to = visible.indexOf(id)
        if (from < 0 || to < 0) return set(id)
        ids = visible.subList(minOf(from, to), maxOf(from, to) + 1).toHashSet()
        lead = id
    }

    fun setAll(visible: List<Long>) {
        if (visible.isEmpty()) return
        ids = visible.toHashSet()
        anchor = visible.first()
        lead = visible.last()
    }

    fun clear() {
        ids = emptySet()
        lead = null
        anchor = null
    }

    /** Drops what is no longer there, after a search or a scan. */
    fun retain(visible: Set<Long>) {
        if (ids.all { it in visible }) return
        ids = ids.filterTo(HashSet()) { it in visible }
        if (lead !in visible) lead = null
        if (anchor !in visible) anchor = null
    }
}
