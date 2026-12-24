package com.pixel.player.presentation.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf

internal data class ScrollPosition(val index: Int, val offset: Int) {
    companion object {
        val Top = ScrollPosition(0, 0)
    }
}

/** Where the lists of one library tab were scrolled to, by the name each list has in its tab. */
internal class TabScrollPositions {
    private class Entry(val position: ScrollPosition, val order: String)

    private val entries = LinkedHashMap<String, Entry>()

    /** The place kept for [list], or its top if the rows had another [order] then. */
    fun positionOf(list: String, order: String = ""): ScrollPosition =
        entries[list]?.takeIf { it.order == order }?.position ?: ScrollPosition.Top

    fun keep(list: String, position: ScrollPosition, order: String = "") {
        entries[list] = Entry(position, order)
    }

    fun forget(isObsolete: (list: String) -> Boolean) {
        entries.keys.removeAll(isObsolete)
    }

    fun save(): ArrayList<Any> = ArrayList<Any>(entries.size * SAVED_FIELDS).also { saved ->
        entries.forEach { (list, entry) ->
            saved += list
            saved += entry.position.index
            saved += entry.position.offset
            saved += entry.order
        }
    }

    companion object {
        private const val SAVED_FIELDS = 4

        fun restore(saved: List<Any>) = TabScrollPositions().apply {
            saved.chunked(SAVED_FIELDS).forEach { (list, index, offset, order) ->
                keep(list as String, ScrollPosition(index as Int, offset as Int), order as String)
            }
        }

        val Saver = Saver<TabScrollPositions, ArrayList<Any>>(save = { it.save() }, restore = ::restore)
    }
}

/**
 * The scroll positions of all library tabs. They are kept above the pager: in the compact library
 * it repeats the tabs without an end, and a tab reached by going round is another page, which by
 * itself would start at the top.
 */
internal class LibraryScrollPositions private constructor(private val tabs: MutableMap<String, TabScrollPositions>) {
    constructor() : this(LinkedHashMap())

    /** The same object for every page of [tab], so a page picks up where the last one was left. */
    fun of(tab: String): TabScrollPositions = tabs.getOrPut(tab) { TabScrollPositions() }

    companion object {
        val Saver = Saver<LibraryScrollPositions, ArrayList<Any>>(
            save = { positions ->
                ArrayList<Any>().apply {
                    positions.tabs.forEach { (tab, lists) ->
                        add(tab)
                        add(lists.save())
                    }
                }
            },
            restore = { saved ->
                LibraryScrollPositions(
                    saved.chunked(2).associateTo(LinkedHashMap()) { (tab, lists) ->
                        @Suppress("UNCHECKED_CAST")
                        tab as String to TabScrollPositions.restore(lists as List<Any>)
                    }
                )
            }
        )
    }
}

/** The positions of the library tab this is in, or null outside the library. */
internal val LocalTabScrollPositions = staticCompositionLocalOf<TabScrollPositions?> { null }

/** The positions of the library tab this is in; a list outside the library keeps its own. */
@Composable
internal fun currentTabScrollPositions(): TabScrollPositions =
    LocalTabScrollPositions.current
        ?: rememberSaveable(saver = TabScrollPositions.Saver) { TabScrollPositions() }

/**
 * `rememberLazyListState` for a [list] in a library tab: it starts where that list was last left in
 * this [order] of its rows. The rows have to be there from the first layout.
 */
@Composable
internal fun rememberTabListState(list: String = LIST, order: String = ""): LazyListState {
    val positions = currentTabScrollPositions()
    val state = remember(positions, list) {
        positions.positionOf(list, order).let { LazyListState(it.index, it.offset) }
    }
    KeepScrollPosition(positions, list, order) {
        ScrollPosition(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
    }
    return state
}

/** [rememberTabListState] for a grid. */
@Composable
internal fun rememberTabGridState(list: String = GRID, order: String = ""): LazyGridState {
    val positions = currentTabScrollPositions()
    val state = remember(positions, list) {
        positions.positionOf(list, order).let { LazyGridState(it.index, it.offset) }
    }
    KeepScrollPosition(positions, list, order) {
        ScrollPosition(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
    }
    return state
}

/** Follows every scroll of [list] into [positions]. */
@Composable
internal fun KeepScrollPosition(
    positions: TabScrollPositions,
    list: String,
    order: String = "",
    current: () -> ScrollPosition
) {
    LaunchedEffect(positions, list, order) {
        snapshotFlow(current).collect { positions.keep(list, it, order) }
    }
}

internal const val LIST = "list"
internal const val GRID = "grid"
