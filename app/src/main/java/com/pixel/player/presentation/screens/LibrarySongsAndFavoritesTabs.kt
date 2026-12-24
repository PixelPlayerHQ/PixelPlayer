@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.pixel.player.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.pixel.player.data.model.LibraryTabId
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.rememberScrollbarInset
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.selection.dragToSelect
import com.pixel.player.presentation.selection.rememberDragToSelectState
import com.pixel.player.presentation.components.songFastScrollLabel
import com.pixel.player.presentation.components.subcomps.EnhancedSongListItem
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.pixel.player.presentation.utils.SegmentedItemShapeDefaults
import com.pixel.player.presentation.utils.getSegmentedItemShape

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LibraryFavoritesTab(
    favoriteSongs: LazyPagingItems<Song>,
    playerViewModel: PlayerViewModel,
    bottomBarHeight: Dp,
    onMoreOptionsClick: (Song) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    isSelectionMode: Boolean = false,
    selectedSongIds: Set<String> = emptySet(),
    onSongLongPress: (Song) -> Unit = {},
    onSongSelectionToggle: (Song) -> Unit = {},
    getSelectionIndex: (String) -> Int? = { null },
    currentSelectedSongIds: () -> Set<String> = { emptySet() },
    onSongDragSelectionChange: (select: List<Song>, deselect: List<Song>) -> Unit = { _, _ -> },
    sortOption: SortOption,
    onLocateCurrentSongVisibilityChanged: (Boolean) -> Unit = {},
    onRegisterLocateCurrentSongAction: ((() -> Unit)?) -> Unit = {},
    storageFilter: StorageFilter = StorageFilter.ALL,
    hasCurrentSong: Boolean = false
) {
    val listState = rememberRestoredLazyListState(favoriteSongs)
    val coroutineScope = rememberCoroutineScope()
    val visibilityCallback by rememberUpdatedState(onLocateCurrentSongVisibilityChanged)
    val registerActionCallback by rememberUpdatedState(onRegisterLocateCurrentSongAction)
    val dragSelectState = rememberDragToSelectState<Song>()
    val dragSelectSongAt: (Int) -> Song? = remember(favoriteSongs) {
        { index -> favoriteSongs.peekOrNull(index) }
    }
    val favoriteFastScrollLabelProvider = remember(favoriteSongs, sortOption) {
        { index: Int ->
            songFastScrollLabel(
                song = favoriteSongs.peekOrNull(index),
                sortOption = sortOption
            )
        }
    }
    val currentSongId by remember(playerViewModel) {
        playerViewModel.stablePlayerState
            .map { it.currentSong?.id }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val isCurrentSongFavorite by playerViewModel.isCurrentSongFavorite.collectAsStateWithLifecycle()

    val currentSongListIndex = remember(favoriteSongs.itemSnapshotList, currentSongId) {
        if (currentSongId == null) -1
        else {
            val items = favoriteSongs.itemSnapshotList
            items.indexOfFirst { it?.id == currentSongId }
        }
    }
    val locateCurrentSongAction: (() -> Unit)? = remember(currentSongId) {
        if (currentSongId == null) {
            null
        } else {
            {
                playerViewModel.requestLocateCurrentSong(LibraryTabId.LIKED)
            }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(playerViewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            playerViewModel.scrollToIndexEvent.collect { request ->
                // A Songs request carries a Songs-order index, which means nothing in this list.
                if (request.tab != LibraryTabId.LIKED) return@collect
                // The list has no header rows and uses paging placeholders, so the
                // favourites-order index is already the list item index.
                val index = request.index
                if (index >= 0) {
                    val firstVisible = listState.firstVisibleItemIndex
                    if (Math.abs(index - firstVisible) > 20) {
                        listState.scrollToItem(index)
                    } else {
                        listState.animateScrollToItem(index)
                    }
                }
            }
        }
    }

    LaunchedEffect(locateCurrentSongAction) {
        registerActionCallback(locateCurrentSongAction)
    }

    ResetScrollOnSortChange(
        sortKey = sortOption.storageKey,
        items = favoriteSongs,
        scrollToTop = { listState.scrollToItem(0) }
    )
    KeepUnscrolledListAtTop(items = favoriteSongs, itemKey = Song::id, listState = listState)

    LaunchedEffect(
        currentSongListIndex,
        favoriteSongs.itemCount,
        listState,
        currentSongId,
        isCurrentSongFavorite
    ) {
        // This tab only lists favourites, so a song that is not one can never be located here.
        if (currentSongId == null || favoriteSongs.itemCount == 0 || !isCurrentSongFavorite) {
            visibilityCallback(false)
            return@LaunchedEffect
        }

        if (currentSongListIndex == -1) {
             visibilityCallback(true)
             return@LaunchedEffect
        }

        snapshotFlow {
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty()) {
                false
            } else {
                currentSongListIndex in visibleItems.first().index..visibleItems.last().index
            }
        }
            .distinctUntilChanged()
            .collect { isVisible ->
                visibilityCallback(!isVisible)
            }
    }

    DisposableEffect(Unit) {
        onDispose {
            visibilityCallback(false)
            registerActionCallback(null)
        }
    }

    if (favoriteSongs.itemCount == 0 && favoriteSongs.loadState.refresh !is LoadState.Loading) {
        LibraryExpressiveEmptyState(
            tabId = LibraryTabId.LIKED,
            storageFilter = storageFilter,
            bottomBarHeight = bottomBarHeight
        )
    } else if (rememberSkeletonVisible(favoriteSongs)) {
        SongListSkeleton(bottomBarHeight)
    } else {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            val songsPullToRefreshState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                state = songsPullToRefreshState,
                modifier = Modifier.fillMaxSize(),
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(
                        state = songsPullToRefreshState,
                        isRefreshing = isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
                    LazyColumn(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(start = 12.dp, bottom = 6.dp)
                            .padding(rememberScrollbarInset(listState, rowCount = favoriteSongs.itemCount, shown = 22.dp, hidden = 12.dp))
                            .clip(SegmentedItemShapeDefaults.LibraryContainerShape)
                            .dragToSelect(
                                state = dragSelectState,
                                listState = listState,
                                itemAt = dragSelectSongAt,
                                itemKey = Song::id,
                                selectedKeys = currentSelectedSongIds,
                                onSelectionChange = onSongDragSelectionChange,
                                bottomInset = { if (hasCurrentSong) bottomBarHeight + MiniPlayerHeight else bottomBarHeight }
                            ),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + 30.dp)
                    ) {
                        items(
                            count = favoriteSongs.itemCount,
                            key = { index -> favoriteSongs.peek(index)?.id ?: index },
                            contentType = { "song" }
                        ) { index ->
                            val song = favoriteSongs[index]
                            val itemShape = getSegmentedItemShape(index, favoriteSongs.itemCount)
                            if (song != null) {
                                LibraryPlaybackAwareSongItem(
                                    song = song,
                                    playbackHighlightState = playbackHighlightState,
                                    customShape = itemShape,
                                    onMoreOptionsClick = { onMoreOptionsClick(song) },
                                    isSelected = selectedSongIds.contains(song.id),
                                    selectionIndex = if (isSelectionMode) getSelectionIndex(song.id) else null,
                                    isSelectionMode = isSelectionMode,
                                    onLongPress = {
                                        onSongLongPress(song)
                                        dragSelectState.onItemLongPressed(song)
                                    },
                                    onClick = {
                                        if (isSelectionMode) {
                                            onSongSelectionToggle(song)
                                        } else {
                                            playerViewModel.onSongListTapFromFavorites(song)
                                        }
                                    }
                                )
                            } else {
                                EnhancedSongListItem(
                                    song = Song.emptySong(),
                                    isPlaying = false,
                                    isLoading = true,
                                    customShape = itemShape,
                                    isCurrentSong = false,
                                    onMoreOptionsClick = {},
                                    onClick = {}
                                )
                            }
                        }
                    }

                    val bottomPadding = if (hasCurrentSong)
                        bottomBarHeight + MiniPlayerHeight + 16.dp
                    else
                        bottomBarHeight + 16.dp

                    ExpressiveScrollBar(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 4.dp, top = 16.dp, bottom = bottomPadding),
                        listState = listState,
                        dragLabelProvider = favoriteFastScrollLabelProvider
                    )
                }
            }
        }
    }
}
