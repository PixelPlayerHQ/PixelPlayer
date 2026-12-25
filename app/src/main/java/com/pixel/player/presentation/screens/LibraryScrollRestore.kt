package com.pixel.player.presentation.screens

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.paging.compose.LazyPagingItems
import com.pixel.player.presentation.library.GRID
import com.pixel.player.presentation.library.KeepScrollPosition
import com.pixel.player.presentation.library.LIST
import com.pixel.player.presentation.library.ScrollPosition
import com.pixel.player.presentation.library.currentTabScrollPositions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val RESTORE_TIMEOUT_MS = 5_000L

/**
 * [LazyPagingItems.peek] for an index that was measured earlier, such as the one a held scrollbar
 * points at: a sync may have shortened the list since, and `peek` throws past its end.
 */
internal fun <T : Any> LazyPagingItems<T>.peekOrNull(index: Int): T? =
    if (index in 0 until itemCount) peek(index) else null

/**
 * A list state for a paged library tab that keeps its scroll position when the screen is left
 * (an album opened, then back) and comes back.
 *
 * `rememberLazyListState` already saves the position, but on return the paged items are still
 * loading, so the list is empty when it tries to restore and clamps the position to the top. This
 * keeps the saved position itself and applies it once the items are there. Until then nothing is
 * saved, so the top of the still-empty list can't overwrite it; after that every scroll is saved,
 * including the reset to the top when the sort changes ([ResetScrollOnSortChange]).
 *
 * The state has to be on the list from its first layout, also while the list is empty: scrolling
 * waits for that layout, which a list that swaps its state never reports to the second one.
 */
@Composable
internal fun rememberRestoredLazyListState(items: LazyPagingItems<*>): LazyListState {
    val state = remember { LazyListState() }
    RestoreScroll(items, LIST, { state.firstVisibleItemIndex }, { state.firstVisibleItemScrollOffset },
        { index, offset -> state.scrollToItem(index, offset) })
    return state
}

@Composable
internal fun rememberRestoredLazyGridState(items: LazyPagingItems<*>): LazyGridState {
    val state = remember { LazyGridState() }
    RestoreScroll(items, GRID, { state.firstVisibleItemIndex }, { state.firstVisibleItemScrollOffset },
        { index, offset -> state.scrollToItem(index, offset) })
    return state
}

internal enum class ScrollRestoreStep { WAIT, SCROLL, KEEP }

/**
 * What to do about a saved position while a list loads: wait until it has the saved item, then
 * scroll there. A list the user already scrolled keeps its place.
 */
internal fun scrollRestoreStep(savedIndex: Int, itemCount: Int, isScrolled: Boolean): ScrollRestoreStep = when {
    isScrolled -> ScrollRestoreStep.KEEP
    itemCount > savedIndex -> ScrollRestoreStep.SCROLL
    else -> ScrollRestoreStep.WAIT
}

@Composable
private fun RestoreScroll(
    items: LazyPagingItems<*>,
    list: String,
    index: () -> Int,
    offset: () -> Int,
    scrollTo: suspend (Int, Int) -> Unit,
) {
    val positions = currentTabScrollPositions()
    val saved = remember { positions.positionOf(list) }
    var restored by remember { mutableStateOf(saved == ScrollPosition.Top) }

    LaunchedEffect(Unit) {
        if (restored) return@LaunchedEffect
        // Give up (and start saving again) if the items never reach the saved position, e.g. the
        // library shrank while away.
        val step = withTimeoutOrNull(RESTORE_TIMEOUT_MS) {
            snapshotFlow {
                scrollRestoreStep(saved.index, items.itemCount, isScrolled = index() != 0 || offset() != 0)
            }.first { it != ScrollRestoreStep.WAIT }
        }
        if (step == ScrollRestoreStep.SCROLL) scrollTo(saved.index, saved.offset)
        restored = true
    }

    if (restored) KeepScrollPosition(positions, list) { ScrollPosition(index(), offset()) }
}
