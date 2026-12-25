package com.pixel.player.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.components.subcomps.EnhancedSongListItem
import com.pixel.player.presentation.utils.SegmentedItemShapeDefaults
import com.pixel.player.presentation.utils.getSegmentedItemShape
import kotlinx.coroutines.delay

private const val SKELETON_DELAY_MS = 120L

/**
 * Whether a paged tab shows its skeleton: its first rows are being read and that takes long enough
 * to notice. Rows that come at once would only make the skeleton flash.
 */
@Composable
internal fun rememberSkeletonVisible(items: LazyPagingItems<*>): Boolean {
    val isLoading = items.itemCount == 0 && items.loadState.refresh is LoadState.Loading
    var isLate by remember { mutableStateOf(false) }
    LaunchedEffect(isLoading) {
        if (isLoading) delay(SKELETON_DELAY_MS)
        isLate = isLoading
    }
    return isLoading && isLate
}

@Composable
internal fun SongListSkeleton(bottomBarHeight: Dp) {
    LazyColumn(
        modifier = Modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp)
            .clip(SegmentedItemShapeDefaults.LibraryContainerShape)
            .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + 30.dp)
    ) {
        items(12, key = { "skeleton_song_$it" }, contentType = { "skeleton_song" }) { index ->
            EnhancedSongListItem(
                song = Song.emptySong(),
                isPlaying = false,
                isLoading = true,
                customShape = getSegmentedItemShape(index, 12),
                isCurrentSong = false,
                onMoreOptionsClick = {},
                onClick = {}
            )
        }
    }
}
