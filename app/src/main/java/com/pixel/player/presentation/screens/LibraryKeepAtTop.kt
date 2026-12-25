package com.pixel.player.presentation.screens

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.paging.compose.LazyPagingItems

/**
 * Shows an item that a sync or a tap on the heart adds above the first one, while the list rests at
 * its top.
 *
 * A keyed lazy list keeps its first visible row on screen when the data changes, so a new first row
 * would land above the viewport. A list the user has scrolled keeps following its first visible row.
 */
@Composable
internal fun <T : Any> KeepUnscrolledListAtTop(
    items: LazyPagingItems<T>,
    itemKey: (T) -> Any,
    listState: LazyListState
) {
    KeepAtTop(
        firstKey = items.peekOrNull(0)?.let(itemKey),
        state = listState,
        isRestingAtTop = {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 &&
                !listState.isScrollInProgress
        },
        scrollToTop = { listState.requestScrollToItem(0) }
    )
}

/** [KeepUnscrolledListAtTop] for a grid. */
@Composable
internal fun <T : Any> KeepUnscrolledGridAtTop(
    items: LazyPagingItems<T>,
    itemKey: (T) -> Any,
    gridState: LazyGridState
) {
    KeepAtTop(
        firstKey = items.peekOrNull(0)?.let(itemKey),
        state = gridState,
        isRestingAtTop = {
            gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0 &&
                !gridState.isScrollInProgress
        },
        scrollToTop = { gridState.requestScrollToItem(0) }
    )
}

@Composable
private fun KeepAtTop(
    firstKey: Any?,
    state: Any,
    isRestingAtTop: () -> Boolean,
    scrollToTop: () -> Unit
) {
    val firstItem = remember(state) { FirstItemTracker() }
    // Runs after the new items are composed and before the list measures them.
    SideEffect {
        if (firstItem.isReplacedBy(firstKey) && isRestingAtTop()) scrollToTop()
    }
}

/** Remembers which item was first in a paged list. */
internal class FirstItemTracker {
    private var key: Any? = null

    /**
     * Whether another item took the first place. A null [newKey] means that the first page is not
     * loaded: the known item stays. The very first item replaces nothing, because the list may still
     * have to return to a saved position.
     */
    fun isReplacedBy(newKey: Any?): Boolean {
        if (newKey == null || newKey == key) return false
        val isReplaced = key != null
        key = newKey
        return isReplaced
    }
}
