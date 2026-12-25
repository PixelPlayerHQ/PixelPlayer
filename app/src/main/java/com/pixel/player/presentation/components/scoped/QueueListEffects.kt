package com.pixel.player.presentation.components.scoped

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import kotlin.math.abs

/** How far a scroll to a row is animated; longer ways jump. */
private const val MAX_ANIMATED_ROWS = 20

/**
 * Asks for the queue move of a finished drag in [rowsState]. [onReorder] returns whether the player
 * took it, which can last while the queue is still being built.
 */
@Composable
internal fun QueueReorderEffect(
    rowsState: QueueRowsState,
    isReordering: Boolean,
    onReorder: suspend (from: Int, to: Int) -> Boolean
) {
    val latestOnReorder by rememberUpdatedState(onReorder)
    val scope = rememberCoroutineScope()
    LaunchedEffect(rowsState, isReordering) {
        if (isReordering) return@LaunchedEffect
        val move = rowsState.drop() ?: return@LaunchedEffect
        // Not in this effect: it restarts with the next touch of a handle and would miss the answer.
        scope.launch { rowsState.onMoveAnswered(latestOnReorder(move.from, move.to)) }
    }
}

/**
 * Follows the playing row through song changes. A list nobody sees waits at the playing row. One
 * on screen only follows while the row that played before is in view, so a song change doesn't
 * take the user away from the part of the queue they are browsing.
 */
@Composable
internal fun FollowPlayingRowEffect(
    listState: LazyListState,
    rows: QueueRows,
    playingRow: Int,
    isVisible: Boolean,
    isReordering: Boolean
) {
    val playingKey = if (playingRow in 0 until rows.size) rows.keyAt(playingRow) else null
    val followed = remember(listState) { FollowedRow() }
    // Asked while composing: the list still has the layout from before the song change, and the
    // row that played may be gone from the next one.
    val shouldFollow = remember(followed, playingKey) {
        val previousKey = followed.key
        followed.key = playingKey
        previousKey == null || Snapshot.withoutReadObservation { listState.layoutInfo.showsPartOf(previousKey) }
    }
    val latestPlayingRow by rememberUpdatedState(playingRow)
    val latestIsReordering by rememberUpdatedState(isReordering)

    LaunchedEffect(listState, playingKey, isVisible) {
        if (playingKey == null) return@LaunchedEffect
        // By the next frame the rows of this composition are laid out.
        withFrameNanos { }
        when {
            latestIsReordering -> Unit
            !isVisible -> listState.scrollToItem(latestPlayingRow)
            shouldFollow && !listState.layoutInfo.showsAllOf(playingKey) ->
                listState.scrollToQueueRow(latestPlayingRow)
        }
    }
}

/** The playing row [FollowPlayingRowEffect] saw last. Only composition uses it, so it isn't state. */
private class FollowedRow {
    var key: Long? = null
}

internal suspend fun LazyListState.scrollToQueueRow(row: Int) {
    if (abs(row - firstVisibleItemIndex) > MAX_ANIMATED_ROWS) {
        scrollToItem(row)
    } else {
        animateScrollToItem(row)
    }
}

/** Where the rows end on screen: the padding after them lies behind the queue's toolbar. */
private val LazyListLayoutInfo.uncoveredEnd: Int get() = viewportEndOffset - afterContentPadding

private fun LazyListLayoutInfo.showsPartOf(key: Long): Boolean =
    visibleItemsInfo.any { it.key == key && it.offset + it.size > 0 && it.offset < uncoveredEnd }

private fun LazyListLayoutInfo.showsAllOf(key: Long): Boolean =
    visibleItemsInfo.any { it.key == key && it.offset >= 0 && it.offset + it.size <= uncoveredEnd }
