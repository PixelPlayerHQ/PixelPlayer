package com.pixel.player.presentation.components

import com.pixel.player.presentation.navigation.navigateSafely

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Topic
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.PlaylistPreview
import com.pixel.player.data.model.SortOption
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.pixel.player.presentation.library.rememberTabGridState
import com.pixel.player.presentation.library.rememberTabListState
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.utils.SegmentedItemShapeDefaults
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.presentation.utils.seamlessSelectionScale
import com.pixel.player.presentation.utils.steadyLineHeight
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistUiState
import com.pixel.player.presentation.viewmodel.PlaylistSelectionStateHolder
import com.pixel.player.utils.formatSongCount
import com.pixel.player.ui.theme.RoundedSans
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import kotlinx.collections.immutable.ImmutableList

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlaylistContainer(
    playlistUiState: PlaylistUiState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    bottomBarHeight: Dp,
    navController: NavController?,
    playerViewModel: PlayerViewModel,
    isAddingToPlaylist: Boolean = false,
    filteredPlaylists: ImmutableList<Playlist> = playlistUiState.playlists,
    currentSortOption: SortOption? = null,
    isSelectionMode: Boolean = false,
    selectedPlaylistIds: Set<String> = emptySet(),
    onPlaylistLongPress: (Playlist) -> Unit = {},
    onPlaylistSelectionToggle: (Playlist) -> Unit = {},
    playlistSelectionStateHolder: PlaylistSelectionStateHolder? = null,
    isGridView: Boolean = false,
    onCreatePlaylist: (() -> Unit)? = null,
    /** The search [filteredPlaylists] are the results of. */
    searchQuery: String = ""
) {

    Column(modifier = Modifier.fillMaxSize()) {
        if (!playlistUiState.playlistsLoaded) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) { DelayedLoadingIndicator() }
        } else if (filteredPlaylists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 28.dp, end = 28.dp, top = 16.dp, bottom = bottomBarHeight + MiniPlayerHeight),
                contentAlignment = if (isAddingToPlaylist) Alignment.TopCenter else Alignment.Center
            ) {
                val iconContainerSize = if (isAddingToPlaylist) 88.dp else 112.dp
                if (searchQuery.isNotBlank() && playlistUiState.playlists.isNotEmpty()) {
                    ExpressiveEmptyState(
                        icon = rememberVectorPainter(Icons.Rounded.SearchOff),
                        title = stringResource(R.string.search_no_results_for_query, searchQuery.trim()),
                        iconContainerSize = iconContainerSize
                    )
                } else {
                    ExpressiveEmptyState(
                        icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistPlay),
                        title = stringResource(R.string.lib_empty_playlists_title),
                        body = stringResource(R.string.presentation_batch_e_new_playlist_hint),
                        iconContainerSize = iconContainerSize,
                        actionLabel = stringResource(R.string.library_m3e_new_playlist),
                        onAction = onCreatePlaylist
                    )
                }
            }
        } else {
            val playlistItems: @Composable () -> Unit = {
                if (isGridView) {
                    PlaylistGridItems(
                        previewOf = playlistUiState::previewOf,
                        bottomBarHeight = bottomBarHeight,
                        navController = navController,
                        playerViewModel = playerViewModel,
                        filteredPlaylists = filteredPlaylists,
                        currentSortOption = currentSortOption,
                        isAddingToPlaylist = isAddingToPlaylist,
                        isSelectionMode = isSelectionMode,
                        selectedPlaylistIds = selectedPlaylistIds,
                        onPlaylistLongPress = onPlaylistLongPress,
                        onPlaylistSelectionToggle = onPlaylistSelectionToggle
                    )
                } else {
                    PlaylistItems(
                        previewOf = playlistUiState::previewOf,
                        bottomBarHeight = bottomBarHeight,
                        navController = navController,
                        playerViewModel = playerViewModel,
                        filteredPlaylists = filteredPlaylists,
                        currentSortOption = currentSortOption,
                        isAddingToPlaylist = isAddingToPlaylist,
                        isSelectionMode = isSelectionMode,
                        selectedPlaylistIds = selectedPlaylistIds,
                        onPlaylistLongPress = onPlaylistLongPress,
                        onPlaylistSelectionToggle = onPlaylistSelectionToggle
                    )
                }
            }
            if (isAddingToPlaylist) {
                playlistItems()
            } else {
                val playlistPullToRefreshState = rememberPullToRefreshState()
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = onRefresh,
                    state = playlistPullToRefreshState,
                    modifier = Modifier.fillMaxSize(),
                    indicator = {
                        PullToRefreshDefaults.LoadingIndicator(
                            state = playlistPullToRefreshState,
                            isRefreshing = isRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                ) {
                    playlistItems()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surface,
                                Color.Transparent
                            )
                        )
                    )
            )
        }
    }
}

@Composable
private fun playlistListPadding(isInSheet: Boolean, bottomBarHeight: Dp): PaddingValues {
    val bottom = bottomBarHeight + MiniPlayerHeight + 30.dp
    // The side margins are those of the screen behind the sheet, which is wider.
    return if (isInSheet) PaddingValues(bottom = bottom) else screenContentPadding(bottom = bottom)
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun PlaylistItems(
    previewOf: (Playlist) -> PlaylistPreview,
    bottomBarHeight: Dp,
    navController: NavController?,
    playerViewModel: PlayerViewModel,
    isAddingToPlaylist: Boolean = false,
    filteredPlaylists: ImmutableList<Playlist>,
    currentSortOption: SortOption? = null,
    isSelectionMode: Boolean = false,
    selectedPlaylistIds: Set<String> = emptySet(),
    onPlaylistLongPress: (Playlist) -> Unit = {},
    onPlaylistSelectionToggle: (Playlist) -> Unit = {}
) {
    val hasCurrentSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
    val listState = rememberTabListState()
    val selectionIndexById = remember(isSelectionMode, selectedPlaylistIds) {
        if (!isSelectionMode || selectedPlaylistIds.isEmpty()) {
            emptyMap()
        } else {
            val map = HashMap<String, Int>(selectedPlaylistIds.size)
            selectedPlaylistIds.forEachIndexed { idx, id -> map[id] = idx }
            map
        }
    }
    val playlistFastScrollLabelProvider = remember(filteredPlaylists, currentSortOption) {
        { index: Int ->
            playlistFastScrollLabel(
                playlist = filteredPlaylists.getOrNull(index),
                sortOption = currentSortOption
            )
        }
    }
    var lastHandledPlaylistSortKey by remember { mutableStateOf(currentSortOption?.storageKey) }
    var pendingPlaylistSortScrollReset by remember { mutableStateOf(false) }

    LaunchedEffect(currentSortOption) {
        val currentSortKey = currentSortOption?.storageKey ?: return@LaunchedEffect
        if (currentSortKey == lastHandledPlaylistSortKey) return@LaunchedEffect
        lastHandledPlaylistSortKey = currentSortKey
        pendingPlaylistSortScrollReset = true
        listState.scrollToItem(0)
    }

    LaunchedEffect(filteredPlaylists, pendingPlaylistSortScrollReset) {
        if (!pendingPlaylistSortScrollReset) return@LaunchedEffect
        listState.scrollToItem(0)
        pendingPlaylistSortScrollReset = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .padding(start = 12.dp, bottom = 6.dp)
                .padding(rememberScrollbarInset(listState, rowCount = filteredPlaylists.size, shown = 22.dp, hidden = 12.dp))
                .fillMaxSize()
                .clip(SegmentedItemShapeDefaults.LibraryContainerShape),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = playlistListPadding(isAddingToPlaylist, bottomBarHeight)
        ) {
            itemsIndexed(
                filteredPlaylists,
                key = { _, playlist -> playlist.id },
                contentType = { _, _ -> "playlist_item" }
            ) { index, playlist ->
                val selectionIndex = selectionIndexById[playlist.id] ?: -1
                PlaylistItem(
                    playlist = playlist,
                    preview = previewOf(playlist),
                    playerViewModel = playerViewModel,
                    onClick = {
                        if (isAddingToPlaylist || isSelectionMode) {
                            onPlaylistSelectionToggle(playlist)
                        } else {
                            navController?.navigateSafely(Screen.PlaylistDetail.createRoute(playlist.id))
                        }
                    },
                    isAddingToPlaylist = isAddingToPlaylist,
                    isSelectionMode = isSelectionMode,
                    isSelected = selectedPlaylistIds.contains(playlist.id),
                    selectionIndex = selectionIndex,
                    customShape = getSegmentedItemShape(index, filteredPlaylists.size),
                    onLongPress = { onPlaylistLongPress(playlist) }
                )
            }
        }
        
        val bottomPadding = if (hasCurrentSong) {
            bottomBarHeight + MiniPlayerHeight + 16.dp
        } else {
            bottomBarHeight + 16.dp
        }

        ExpressiveScrollBar(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 4.dp, top = 16.dp, bottom = bottomPadding),
            listState = listState,
            dragLabelProvider = playlistFastScrollLabelProvider
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlaylistGridItems(
    previewOf: (Playlist) -> PlaylistPreview,
    bottomBarHeight: Dp,
    navController: NavController?,
    playerViewModel: PlayerViewModel,
    filteredPlaylists: ImmutableList<Playlist>,
    currentSortOption: SortOption?,
    isAddingToPlaylist: Boolean,
    isSelectionMode: Boolean,
    selectedPlaylistIds: Set<String>,
    onPlaylistLongPress: (Playlist) -> Unit,
    onPlaylistSelectionToggle: (Playlist) -> Unit
) {
    val hasCurrentSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
    val isCompact by playerViewModel.isPlaylistsGridCompact.collectAsStateWithLifecycle()
    val gridState = rememberTabGridState()
    val selectionIndexById = remember(isSelectionMode, selectedPlaylistIds) {
        if (!isSelectionMode || selectedPlaylistIds.isEmpty()) {
            emptyMap()
        } else {
            val map = HashMap<String, Int>(selectedPlaylistIds.size)
            selectedPlaylistIds.forEachIndexed { idx, id -> map[id] = idx }
            map
        }
    }
    var lastHandledPlaylistSortKey by remember { mutableStateOf(currentSortOption?.storageKey) }

    LaunchedEffect(currentSortOption, filteredPlaylists) {
        val currentSortKey = currentSortOption?.storageKey ?: return@LaunchedEffect
        if (currentSortKey == lastHandledPlaylistSortKey) return@LaunchedEffect
        lastHandledPlaylistSortKey = currentSortKey
        gridState.scrollToItem(0)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(
                minSize = when {
                    isCompact -> CompactPlaylistGridMinSize
                    isAddingToPlaylist -> 130.dp
                    else -> 150.dp
                }
            ),
            state = gridState,
            modifier = Modifier
                .padding(start = 12.dp, bottom = 6.dp)
                .padding(
                    rememberScrollbarInset(
                        gridState,
                        rowCount = filteredPlaylists.size / AdaptiveGridMaxColumns,
                        shown = 22.dp,
                        hidden = 12.dp
                    )
                )
                .fillMaxSize()
                .clip(SegmentedItemShapeDefaults.LibraryContainerShape),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = playlistListPadding(isAddingToPlaylist, bottomBarHeight)
        ) {
            items(
                filteredPlaylists.size,
                key = { filteredPlaylists[it].id },
                contentType = { "playlist_grid_item" }
            ) { index ->
                val playlist = filteredPlaylists[index]
                val selectionIndex = selectionIndexById[playlist.id] ?: -1
                PlaylistGridItem(
                    playlist = playlist,
                    preview = previewOf(playlist),
                    playerViewModel = playerViewModel,
                    isAddingToPlaylist = isAddingToPlaylist,
                    isSelectionMode = isSelectionMode,
                    isSelected = selectedPlaylistIds.contains(playlist.id),
                    selectionIndex = selectionIndex,
                    isCompact = isCompact,
                    onClick = {
                        if (isAddingToPlaylist || isSelectionMode) {
                            onPlaylistSelectionToggle(playlist)
                        } else {
                            navController?.navigateSafely(Screen.PlaylistDetail.createRoute(playlist.id))
                        }
                    },
                    onLongPress = { onPlaylistLongPress(playlist) }
                )
            }
        }

        val bottomPadding = if (hasCurrentSong) {
            bottomBarHeight + MiniPlayerHeight + 16.dp
        } else {
            bottomBarHeight + 16.dp
        }
        ExpressiveScrollBar(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 4.dp, top = 16.dp, bottom = bottomPadding),
            gridState = gridState
        )
    }
}

/** Three cards in a row on most phones, four on wide ones. */
internal val CompactPlaylistGridMinSize = 96.dp
internal val PlaylistGridCardPadding = 10.dp
internal val CompactPlaylistGridCardPadding = 6.dp

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlaylistGridItem(
    playlist: Playlist,
    preview: PlaylistPreview,
    playerViewModel: PlayerViewModel,
    isAddingToPlaylist: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    selectionIndex: Int,
    isCompact: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit
) {
    val selectionTransition = updateTransition(
        targetState = isSelected,
        label = "playlistGridSelection"
    )
    val selectionScaleState = selectionTransition.animateFloat(
        transitionSpec = {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            )
        },
        label = "playlistGridSelectionScale"
    ) { selected -> if (selected) 0.97f else 1f }
    val containerColor by selectionTransition.animateColor(
        transitionSpec = { tween(durationMillis = 300) },
        label = "playlistGridContainerColor"
    ) { selected ->
        if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    }
    val cardShape = SegmentedItemShapeDefaults.LibraryContainerShape
    val nameStyle = (if (isCompact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium)
        .copy(fontFamily = RoundedSans)
    val cardPadding = if (isCompact) CompactPlaylistGridCardPadding else PlaylistGridCardPadding

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .seamlessSelectionScale { selectionScaleState.value }
            .then(
                if (isSelected) {
                    Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, cardShape)
                } else {
                    Modifier
                }
            )
            .clip(cardShape)
            .then(
                if (isAddingToPlaylist) {
                    Modifier.toggleable(isSelected, role = Role.Checkbox, onValueChange = { onClick() })
                } else {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongPress)
                }
            ),
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Box {
            Column(modifier = Modifier.padding(cardPadding)) {
                PlaylistCover(
                    playlist = playlist,
                    playlistSongs = playlistCoverSongs(preview, playerViewModel),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    size = 160.dp,
                    fillParent = true,
                    defaultCornerRadius = SegmentedItemShapeDefaults.LibraryOuterCornerRadius - cardPadding
                )
                Spacer(modifier = Modifier.height(cardPadding))
                Text(
                    text = playlist.name,
                    style = nameStyle,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .steadyLineHeight(nameStyle)
                )
                if (!isCompact) {
                    Text(
                        text = formatSongCount(preview.songCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
            if (isSelected && (isAddingToPlaylist || isSelectionMode)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .size(28.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (selectionIndex >= 0) {
                        Text(
                            text = (selectionIndex + 1).toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = if (isAddingToPlaylist) null
                            else stringResource(R.string.presentation_batch_g_cd_selected),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun PlaylistItem(
    playlist: Playlist,
    preview: PlaylistPreview,
    playerViewModel: PlayerViewModel,
    onClick: () -> Unit,
    isAddingToPlaylist: Boolean,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    selectionIndex: Int = -1,
    customShape: androidx.compose.ui.graphics.Shape? = null,
    onLongPress: () -> Unit = {}
) {
    val showRowSelection = isSelected && !isAddingToPlaylist
    val selectionTransition = updateTransition(
        targetState = showRowSelection,
        label = "playlistItemSelection"
    )

    val selectionScaleState = selectionTransition.animateFloat(
        transitionSpec = {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            )
        },
        label = "playlistSelectionScaleAnimation"
    ) { selected -> if (selected) 0.98f else 1f }

    val selectionBorderWidth by selectionTransition.animateDp(
        transitionSpec = { tween(durationMillis = 250) },
        label = "playlistSelectionBorderAnimation"
    ) { selected -> if (selected) 2.5.dp else 0.dp }

    val containerColor by selectionTransition.animateColor(
        transitionSpec = { tween(durationMillis = 300) },
        label = "playlistContainerColorAnimation"
    ) { selected ->
        when {
            isAddingToPlaylist -> MaterialTheme.colorScheme.surfaceContainerHigh
            selected -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        }
    }

    val selectionBorderColor by selectionTransition.animateColor(
        transitionSpec = { tween(durationMillis = 250) },
        label = "playlistBorderColorAnimation"
    ) { selected ->
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0f)
    }

    val cardShape = remember(customShape) { customShape ?: RoundedCornerShape(12.dp) }
    val nameStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = RoundedSans)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .seamlessSelectionScale { selectionScaleState.value }
            .then(
                if (isSelected && !isAddingToPlaylist) {
                    Modifier.border(
                        width = selectionBorderWidth,
                        color = selectionBorderColor,
                        shape = cardShape
                    )
                } else {
                    Modifier
                }
            )
            .clip(cardShape)
            .then(
                if (isAddingToPlaylist) {
                    Modifier.toggleable(isSelected, role = Role.Checkbox, onValueChange = { onClick() })
                } else {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongPress)
                }
            ),
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlaylistCover(
                playlist = playlist,
                playlistSongs = playlistCoverSongs(preview, playerViewModel),
                size = 48.dp
            )

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = playlist.name,
                        style = nameStyle,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .steadyLineHeight(nameStyle)
                    )
                    if (playlist.source == "NAVIDROME") {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            painter = painterResource(R.drawable.ic_navidrome),
                            contentDescription = stringResource(R.string.cd_navidrome_logo),
                            tint = Color.Unspecified,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = formatSongCount(preview.songCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isSelected && isSelectionMode) {
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selectionIndex >= 0) {
                        Text(
                            text = (selectionIndex + 1).toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = stringResource(R.string.presentation_batch_g_cd_selected),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            if (isAddingToPlaylist) {
                Spacer(modifier = Modifier.width(8.dp))
                Checkbox(checked = isSelected, onCheckedChange = null)
            }
        }
    }
}

@Composable
fun CreatePlaylistDialogRedesigned(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var playlistName by remember { mutableStateOf("") }
    // Open straight into typing: the name is the only required input here.
    val nameFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // Wait a frame so the dialog window exists before asking the IME to show.
        withFrameNanos { }
        nameFocusRequester.requestFocus()
    }

    BasicAlertDialog(
        onDismissRequest = onDismiss,
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp)
                    .fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.create_playlist_dialog_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = RoundedSans,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it },
                    label = { Text(stringResource(R.string.create_playlist_name_label)) },
                    placeholder = { Text(stringResource(R.string.create_playlist_name_placeholder)) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp)
                        .focusRequester(nameFocusRequester),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (playlistName.isNotBlank()) onCreate(playlistName.trim()) }
                    ),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.cancel), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    Button(
                        onClick = { onCreate(playlistName.trim()) },
                        modifier = Modifier.weight(1f),
                        enabled = playlistName.isNotBlank(),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(stringResource(R.string.action_create), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
