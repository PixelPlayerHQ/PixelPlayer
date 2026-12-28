@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, kotlinx.coroutines.FlowPreview::class)

package com.pixel.player.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.LibraryTabId
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.preferences.AlbumCardStyle
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.rememberScrollbarInset
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlaylistContainer
import com.pixel.player.presentation.components.albumFastScrollLabel
import com.pixel.player.presentation.components.artistFastScrollLabel
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.components.withLocalArtworkCacheVersion
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistUiState
import com.pixel.player.presentation.viewmodel.ThemeStateHolder
import com.pixel.player.utils.AlbumArtUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import androidx.compose.ui.text.style.TextOverflow
import com.pixel.player.presentation.utils.SegmentedItemShapeDefaults
import com.pixel.player.presentation.utils.getSegmentedGridItemShape
import com.pixel.player.presentation.utils.getSegmentedItemShape
import kotlinx.collections.immutable.ImmutableList

private val EmptyColorSchemePairFlow: StateFlow<ColorSchemePair?> = MutableStateFlow(null)

private const val AlbumGridColumns = 2
private val AlbumGridSpacing = 6.dp

/** How long an album card has to stay on screen before its colors are made. */
private const val AlbumCardColorDelayMillis = 100L

/**
 * The colors of an album card. They are made only for cards that stay on screen for a moment, and
 * making them stops when the card leaves, so a fling does not queue up work for every album.
 */
@Composable
private fun rememberAlbumCardColorScheme(
    albumArtUri: String?,
    themeStateHolder: ThemeStateHolder
): StateFlow<ColorSchemePair?> {
    val colorScheme = remember(albumArtUri, themeStateHolder) {
        themeStateHolder.getAlbumColorSchemeFlow(albumArtUri.orEmpty(), eager = false)
    }
    LaunchedEffect(colorScheme) {
        if (albumArtUri.isNullOrBlank() || colorScheme.value != null) return@LaunchedEffect
        delay(AlbumCardColorDelayMillis)
        themeStateHolder.loadAlbumColorScheme(albumArtUri)
    }
    return colorScheme
}

/** Radius of the album grid's four outer corners; every inner corner is 8dp. */
private val AlbumGridOuterCornerRadius = SegmentedItemShapeDefaults.LibraryOuterCornerRadius

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LibraryAlbumsTab(
    albums: LazyPagingItems<Album>,
    isActivePage: Boolean,
    playerViewModel: PlayerViewModel,
    bottomBarHeight: Dp,
    isListView: Boolean,
    cardStyle: AlbumCardStyle,
    currentAlbumSortOption: SortOption,
    onAlbumClick: (Long) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    isSelectionMode: Boolean = false,
    selectedAlbumIds: Set<Long> = emptySet(),
    onAlbumLongPress: (Album) -> Unit = {},
    onAlbumSelectionToggle: (Album) -> Unit = {},
    getSelectionIndex: (Long) -> Int? = { null },
    storageFilter: StorageFilter = StorageFilter.ALL
) {
    val gridState = rememberRestoredLazyGridState(albums)
    val listState = rememberRestoredLazyListState(albums)
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val albumGridColumns = when {
        windowWidth >= 840.dp -> 4
        windowWidth >= 600.dp -> 3
        else -> 2
    }
    val context = LocalContext.current
    val imageLoader = context.imageLoader

    val albumFastScrollLabelProvider = remember(albums, currentAlbumSortOption) {
        { index: Int ->
            albumFastScrollLabel(
                album = albums.peekOrNull(index),
                sortOption = currentAlbumSortOption
            )
        }
    }

    ResetScrollOnSortChange(
        sortKey = currentAlbumSortOption.storageKey,
        items = albums,
        scrollToTop = {
            if (isListView) {
                listState.scrollToItem(0)
            } else {
                gridState.scrollToItem(0)
            }
        }
    )
    if (isListView) {
        KeepUnscrolledListAtTop(items = albums, itemKey = Album::id, listState = listState)
    } else {
        KeepUnscrolledGridAtTop(items = albums, itemKey = Album::id, gridState = gridState)
    }

    LaunchedEffect(albums, gridState, listState, isListView) {
        if (isListView) {
            snapshotFlow { listState.layoutInfo }
                .debounce(150)
                .distinctUntilChanged()
                .collect { layoutInfo ->
                    val visibleItemsInfo = layoutInfo.visibleItemsInfo
                    if (visibleItemsInfo.isNotEmpty() && albums.itemCount > 0) {
                        val lastVisibleItemIndex = visibleItemsInfo.last().index
                        val totalItemsCount = albums.itemCount
                        val prefetchThreshold = 5
                        val prefetchCount = 4

                        if (totalItemsCount > lastVisibleItemIndex + 1 && lastVisibleItemIndex + prefetchThreshold >= totalItemsCount - prefetchCount) {
                            val startIndexToPrefetch = lastVisibleItemIndex + 1
                            val endIndexToPrefetch = (startIndexToPrefetch + prefetchCount).coerceAtMost(totalItemsCount)

                            (startIndexToPrefetch until endIndexToPrefetch).forEach { indexToPrefetch ->
                                val album = albums.peek(indexToPrefetch)
                                album?.albumArtUriString?.let { uri ->
                                    val request = ImageRequest.Builder(context)
                                        .data(withLocalArtworkCacheVersion(uri, AlbumArtUtils.artworkCacheVersion.value))
                                        .size(Size(256, 256))
                                        .build()
                                    imageLoader.enqueue(request)
                                }
                            }
                        }
                    }
                }
        } else {
            snapshotFlow { gridState.layoutInfo }
                .debounce(150)
                .distinctUntilChanged()
                .collect { layoutInfo ->
                    val visibleItemsInfo = layoutInfo.visibleItemsInfo
                    if (visibleItemsInfo.isNotEmpty() && albums.itemCount > 0) {
                        val lastVisibleItemIndex = visibleItemsInfo.last().index
                        val totalItemsCount = albums.itemCount
                        val prefetchThreshold = 5
                        val prefetchCount = 4

                        if (totalItemsCount > lastVisibleItemIndex + 1 && lastVisibleItemIndex + prefetchThreshold >= totalItemsCount - prefetchCount) {
                            val startIndexToPrefetch = lastVisibleItemIndex + 1
                            val endIndexToPrefetch = (startIndexToPrefetch + prefetchCount).coerceAtMost(totalItemsCount)

                            (startIndexToPrefetch until endIndexToPrefetch).forEach { indexToPrefetch ->
                                val album = albums.peek(indexToPrefetch)
                                album?.albumArtUriString?.let { uri ->
                                    val request = ImageRequest.Builder(context)
                                        .data(withLocalArtworkCacheVersion(uri, AlbumArtUtils.artworkCacheVersion.value))
                                        .size(Size(384, 384))
                                        .build()
                                    imageLoader.enqueue(request)
                                }
                            }
                        }
                    }
            }
        }
    }

    val refreshState = albums.loadState.refresh
    val reachedEndOfPagination = albums.loadState.append.endOfPaginationReached
    val shouldShowInitialLoading = rememberSkeletonVisible(albums)

    when {
        refreshState is LoadState.Error && albums.itemCount == 0 -> {
            val error = refreshState.error
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.library_error_loading_albums), style = MaterialTheme.typography.titleMedium)
                    Text(
                        error.localizedMessage ?: stringResource(R.string.error_unknown),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = { albums.retry() }) {
                        Text(stringResource(R.string.library_retry), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        shouldShowInitialLoading -> {
            if (isListView) {
                LazyColumn(
                    modifier = Modifier
                        .padding(start = 14.dp, end = 14.dp, bottom = 6.dp)
                        .clip(SegmentedItemShapeDefaults.LibraryContainerShape)
                        .fillMaxSize(),
                    contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + ListExtraBottomGap + 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(8, key = { "skeleton_album_list_$it" }, contentType = { "skeleton_album_list" }) { index ->
                        AlbumListItem(
                            album = Album.empty(),
                            albumColorSchemePairFlow = EmptyColorSchemePairFlow,
                            onClick = {},
                            isLoading = true,
                            customShape = getSegmentedItemShape(index, 8)
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    modifier = Modifier
                        .padding(start = 14.dp, end = 14.dp, bottom = 6.dp)
                        .clip(SegmentedItemShapeDefaults.LibraryContainerShape)
                        .fillMaxSize(),
                    columns = GridCells.Fixed(albumGridColumns),
                    contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + ListExtraBottomGap + 4.dp),
                    verticalArrangement = Arrangement.spacedBy(AlbumGridSpacing),
                    horizontalArrangement = Arrangement.spacedBy(AlbumGridSpacing)
                ) {
                    items(8, key = { "skeleton_album_grid_$it" }, contentType = { "skeleton_album_grid" }) { index ->
                        val itemShape = remember(index, albumGridColumns) {
                            getSegmentedGridItemShape(
                                index = index,
                                count = 8,
                                columns = albumGridColumns,
                                outerRadius = AlbumGridOuterCornerRadius
                            )
                        }
                        AlbumGridItemRedesigned(
                            album = Album.empty(),
                            albumColorSchemePairFlow = EmptyColorSchemePairFlow,
                            cardStyle = cardStyle,
                            onClick = {},
                            isLoading = true,
                            customShape = itemShape
                        )
                    }
                }
            }
        }

        albums.itemCount == 0 && refreshState is LoadState.NotLoading -> {
            LibraryExpressiveEmptyState(
                tabId = LibraryTabId.ALBUMS,
                storageFilter = storageFilter,
                bottomBarHeight = bottomBarHeight,
                onRescan = onRefresh
            )
        }

        else -> {
            Box(modifier = Modifier.fillMaxSize()) {
                val albumsPullToRefreshState = rememberPullToRefreshState()
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = onRefresh,
                    state = albumsPullToRefreshState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        PullToRefreshDefaults.LoadingIndicator(
                            state = albumsPullToRefreshState,
                            isRefreshing = isRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (isListView) {
                            LazyColumn(
                                modifier = Modifier
                                    .padding(start = 14.dp, bottom = 6.dp)
                                    .padding(rememberScrollbarInset(listState, rowCount = albums.itemCount, shown = 24.dp, hidden = 14.dp))
                                    .clip(SegmentedItemShapeDefaults.LibraryContainerShape),
                                state = listState,
                                contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + ListExtraBottomGap + 4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(
                                    count = albums.itemCount,
                                    key = { index -> albums.peek(index)?.id ?: "album_placeholder_$index" },
                                    contentType = { "album_list_item" }
                                ) { index ->
                                    val album = albums[index]
                                    val itemShape = getSegmentedItemShape(index, albums.itemCount)
                                    if (album != null) {
                                        val albumSpecificColorSchemeFlow = rememberAlbumCardColorScheme(
                                            albumArtUri = album.albumArtUriString,
                                            themeStateHolder = playerViewModel.themeStateHolder
                                        )
                                        val rememberedOnClick = remember(album.id, onAlbumClick) {
                                            { onAlbumClick(album.id) }
                                        }
                                        val rememberedOnLongPress = remember(album, onAlbumLongPress) {
                                            { onAlbumLongPress(album) }
                                        }
                                        val rememberedOnSelectionToggle = remember(album, onAlbumSelectionToggle) {
                                            { onAlbumSelectionToggle(album) }
                                        }
                                        AlbumListItem(
                                            album = album,
                                            albumColorSchemePairFlow = albumSpecificColorSchemeFlow,
                                            onClick = rememberedOnClick,
                                            isLoading = false,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = selectedAlbumIds.contains(album.id),
                                            selectionIndex = getSelectionIndex(album.id),
                                            onLongPress = rememberedOnLongPress,
                                            onSelectionToggle = rememberedOnSelectionToggle,
                                            customShape = itemShape,
                                            animateTitle = isActivePage
                                        )
                                    } else {
                                        AlbumListItem(
                                            album = Album.empty(),
                                            albumColorSchemePairFlow = EmptyColorSchemePairFlow,
                                            onClick = {},
                                            isLoading = true,
                                            customShape = itemShape
                                        )
                                    }
                                }
                            }
                            val hasActiveSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
                            val bottomPadding = if (hasActiveSong)
                                bottomBarHeight + MiniPlayerHeight + 16.dp
                            else
                                bottomBarHeight + 16.dp

                            ExpressiveScrollBar(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 4.dp, top = 16.dp, bottom = bottomPadding),
                                listState = listState,
                                dragLabelProvider = albumFastScrollLabelProvider
                            )
                        } else {
                            LazyVerticalGrid(
                                modifier = Modifier
                                    .padding(start = 14.dp, bottom = 6.dp)
                                    .padding(
                                        rememberScrollbarInset(
                                            gridState,
                                            rowCount = albums.itemCount / albumGridColumns,
                                            shown = 24.dp,
                                            hidden = 14.dp
                                        )
                                    )
                                    .clip(SegmentedItemShapeDefaults.LibraryContainerShape),
                                state = gridState,
                                columns = GridCells.Fixed(albumGridColumns),
                                contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + ListExtraBottomGap + 4.dp),
                                verticalArrangement = Arrangement.spacedBy(AlbumGridSpacing),
                                horizontalArrangement = Arrangement.spacedBy(AlbumGridSpacing)
                            ) {
                                items(
                                    count = albums.itemCount,
                                    key = { index -> albums.peek(index)?.id ?: "album_grid_placeholder_$index" },
                                    contentType = { "album_grid_item" }
                                ) { index ->
                                    val album = albums[index]
                                    val albumCount = albums.itemCount
                                    val itemShape = remember(index, albumCount, albumGridColumns) {
                                        getSegmentedGridItemShape(
                                            index = index,
                                            count = albumCount,
                                            columns = albumGridColumns,
                                            outerRadius = AlbumGridOuterCornerRadius
                                        )
                                    }
                                    if (album != null) {
                                        // A card without text shows no color, so none is made for it.
                                        val albumSpecificColorSchemeFlow = if (cardStyle == AlbumCardStyle.COVER_ONLY) {
                                            EmptyColorSchemePairFlow
                                        } else {
                                            rememberAlbumCardColorScheme(
                                                albumArtUri = album.albumArtUriString,
                                                themeStateHolder = playerViewModel.themeStateHolder
                                            )
                                        }
                                        val rememberedOnClick = remember(album.id, onAlbumClick) {
                                            { onAlbumClick(album.id) }
                                        }
                                        val rememberedOnLongPress = remember(album, onAlbumLongPress) {
                                            { onAlbumLongPress(album) }
                                        }
                                        val rememberedOnSelectionToggle = remember(album, onAlbumSelectionToggle) {
                                            { onAlbumSelectionToggle(album) }
                                        }
                                        AlbumGridItemRedesigned(
                                            album = album,
                                            albumColorSchemePairFlow = albumSpecificColorSchemeFlow,
                                            cardStyle = cardStyle,
                                            onClick = rememberedOnClick,
                                            isLoading = false,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = selectedAlbumIds.contains(album.id),
                                            selectionIndex = getSelectionIndex(album.id),
                                            onLongPress = rememberedOnLongPress,
                                            onSelectionToggle = rememberedOnSelectionToggle,
                                            customShape = itemShape,
                                            animateTitle = isActivePage
                                        )
                                    } else {
                                        AlbumGridItemRedesigned(
                                            album = Album.empty(),
                                            albumColorSchemePairFlow = EmptyColorSchemePairFlow,
                                            cardStyle = cardStyle,
                                            onClick = {},
                                            isLoading = true,
                                            customShape = itemShape
                                        )
                                    }
                                }
                            }

                            val hasActiveSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
                            val bottomPadding = if (hasActiveSong)
                                bottomBarHeight + MiniPlayerHeight + 16.dp
                            else
                                bottomBarHeight + 16.dp

                            ExpressiveScrollBar(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 4.dp, top = 16.dp, bottom = bottomPadding),
                                gridState = gridState,
                                dragLabelProvider = albumFastScrollLabelProvider
                            )
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LibraryArtistsTab(
    artists: LazyPagingItems<Artist>,
    isActivePage: Boolean,
    findImages: suspend (visibleArtists: Flow<List<Artist>>) -> Unit,
    playerViewModel: PlayerViewModel,
    bottomBarHeight: Dp,
    currentArtistSortOption: SortOption,
    onArtistClick: (Long) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    isSelectionMode: Boolean = false,
    selectedArtistIds: Set<Long> = emptySet(),
    onArtistLongPress: (Artist) -> Unit = {},
    onArtistSelectionToggle: (Artist) -> Unit = {},
    getSelectionIndex: (Long) -> Int? = { null },
    storageFilter: StorageFilter = StorageFilter.ALL
) {
    val listState = rememberRestoredLazyListState(artists)
    val artistFastScrollLabelProvider = remember(artists, currentArtistSortOption) {
        { index: Int ->
            artistFastScrollLabel(
                artist = artists.peekOrNull(index),
                sortOption = currentArtistSortOption
            )
        }
    }
    ResetScrollOnSortChange(
        sortKey = currentArtistSortOption.storageKey,
        items = artists,
        scrollToTop = { listState.scrollToItem(0) }
    )
    KeepUnscrolledListAtTop(items = artists, itemKey = Artist::id, listState = listState)

    // Only for the rows the list comes to rest on. The images arrive with the paged artists.
    LaunchedEffect(artists, listState, isActivePage) {
        if (!isActivePage) return@LaunchedEffect
        findImages(
            snapshotFlow {
                if (listState.isScrollInProgress) {
                    null
                } else {
                    listState.layoutInfo.visibleItemsInfo.mapNotNull { artists.peekOrNull(it.index) }
                }
            }
                .filterNotNull()
                .distinctUntilChanged()
        )
    }

    val refreshState = artists.loadState.refresh
    val reachedEndOfPagination = artists.loadState.append.endOfPaginationReached
    val shouldShowInitialLoading = rememberSkeletonVisible(artists)

    when {
        refreshState is LoadState.Error && artists.itemCount == 0 -> {
            val error = refreshState.error
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.library_error_loading_artists), style = MaterialTheme.typography.titleMedium)
                    Text(
                        error.localizedMessage ?: stringResource(R.string.error_unknown),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = { artists.retry() }) {
                        Text(stringResource(R.string.library_retry), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        shouldShowInitialLoading -> {
            LazyColumn(
                modifier = Modifier
                    .padding(start = 12.dp, end = 12.dp, bottom = 6.dp)
                    .clip(SegmentedItemShapeDefaults.LibraryContainerShape)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + ListExtraBottomGap)
            ) {
                items(10, key = { "skeleton_artist_$it" }, contentType = { "skeleton_artist" }) { index ->
                    ArtistListItem(
                        artist = Artist.empty(),
                        onClick = {},
                        isLoading = true,
                        customShape = getSegmentedItemShape(index, 10)
                    )
                }
            }
        }

        artists.itemCount == 0 && refreshState is LoadState.NotLoading -> {
            LibraryExpressiveEmptyState(
                tabId = LibraryTabId.ARTISTS,
                storageFilter = storageFilter,
                bottomBarHeight = bottomBarHeight,
                onRescan = onRefresh
            )
        }

        else -> {
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
                val genresPullToRefreshState = rememberPullToRefreshState()
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = onRefresh,
                    state = genresPullToRefreshState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        PullToRefreshDefaults.LoadingIndicator(
                            state = genresPullToRefreshState,
                            isRefreshing = isRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            modifier = Modifier
                                .padding(start = 12.dp, bottom = 6.dp)
                                .padding(rememberScrollbarInset(listState, rowCount = artists.itemCount, shown = 22.dp, hidden = 12.dp))
                                .clip(SegmentedItemShapeDefaults.LibraryContainerShape),
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + ListExtraBottomGap)
                        ) {
                            items(
                                count = artists.itemCount,
                                key = { index -> artists.peek(index)?.id ?: "artist_placeholder_$index" },
                                contentType = { "artist" }
                            ) { index ->
                                val artist = artists[index]
                                val itemShape = getSegmentedItemShape(index, artists.itemCount)
                                if (artist != null) {
                                    val rememberedOnClick = remember(artist.id, onArtistClick) {
                                        { onArtistClick(artist.id) }
                                    }
                                    val rememberedOnLongPress = remember(artist, onArtistLongPress) {
                                        { onArtistLongPress(artist) }
                                    }
                                    val rememberedOnSelectionToggle = remember(artist, onArtistSelectionToggle) {
                                        { onArtistSelectionToggle(artist) }
                                    }
                                    ArtistListItem(
                                        artist = artist,
                                        onClick = rememberedOnClick,
                                        isSelectionMode = isSelectionMode,
                                        isSelected = selectedArtistIds.contains(artist.id),
                                        selectionIndex = getSelectionIndex(artist.id),
                                        onLongPress = rememberedOnLongPress,
                                        onSelectionToggle = rememberedOnSelectionToggle,
                                        customShape = itemShape
                                    )
                                } else {
                                    ArtistListItem(
                                        artist = Artist.empty(),
                                        onClick = {},
                                        isLoading = true,
                                        customShape = itemShape
                                    )
                                }
                            }
                        }

                        val hasActiveSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
                        val bottomPadding = if (hasActiveSong)
                            bottomBarHeight + MiniPlayerHeight + 16.dp
                        else
                            bottomBarHeight + 16.dp

                        ExpressiveScrollBar(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 4.dp, top = 16.dp, bottom = bottomPadding),
                            listState = listState,
                            dragLabelProvider = artistFastScrollLabelProvider
                        )
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LibraryPlaylistsTab(
    playlistUiState: PlaylistUiState,
    filteredPlaylists: ImmutableList<com.pixel.player.data.model.Playlist> = playlistUiState.playlists,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    bottomBarHeight: Dp,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    isSelectionMode: Boolean = false,
    selectedPlaylistIds: Set<String> = emptySet(),
    onPlaylistLongPress: (com.pixel.player.data.model.Playlist) -> Unit = {},
    onPlaylistSelectionToggle: (com.pixel.player.data.model.Playlist) -> Unit = {},
    onPlaylistOptionsClick: () -> Unit = {},
    isGridView: Boolean = false,
    onCreatePlaylist: (() -> Unit)? = null
) {
    PlaylistContainer(
        playlistUiState = playlistUiState,
        filteredPlaylists = filteredPlaylists,
        currentSortOption = playlistUiState.currentPlaylistSortOption,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        bottomBarHeight = bottomBarHeight,
        navController = navController,
        playerViewModel = playerViewModel,
        isSelectionMode = isSelectionMode,
        selectedPlaylistIds = selectedPlaylistIds,
        onPlaylistLongPress = onPlaylistLongPress,
        onPlaylistSelectionToggle = onPlaylistSelectionToggle,
        isGridView = isGridView,
        onCreatePlaylist = onCreatePlaylist
    )
}
