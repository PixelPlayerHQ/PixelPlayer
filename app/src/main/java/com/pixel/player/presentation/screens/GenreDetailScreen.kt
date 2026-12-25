package com.pixel.player.presentation.screens

import com.pixel.player.presentation.components.rememberSwipeToQueue
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.navigateSafelyReplacing
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.utils.rememberAcrossRecreation
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.pixel.player.R
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongAction
import com.pixel.player.data.model.actionsIn
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.presentation.components.albumTitleMarquee
import com.pixel.player.presentation.components.CloudDownloadToasts
import com.pixel.player.presentation.components.CollectionShuffleButton
import com.pixel.player.presentation.components.HeroPlayState
import com.pixel.player.presentation.components.expressive.CollectionPlaySplitButton
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import com.pixel.player.presentation.components.expressive.LocateCurrentSongButton
import com.pixel.player.presentation.components.expressive.rememberCollectionPlayMenuActions
import com.pixel.player.presentation.components.expressive.rememberCollectionRadioStarter
import com.pixel.player.presentation.components.EditMultipleSongsSheet
import com.pixel.player.presentation.components.ExpressiveBackButton
import com.pixel.player.presentation.components.CollapsibleTopBarState
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.ExpressiveTopBarContent
import com.pixel.player.presentation.components.collapsibleTopBarHeight
import com.pixel.player.presentation.components.detailScrollbarInset
import com.pixel.player.presentation.components.listOffsetPx
import com.pixel.player.presentation.components.rememberCollapsibleTopBarState
import com.pixel.player.presentation.components.ScrollsListBehind
import com.pixel.player.presentation.components.solidAlpha
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.GenreSortBottomSheet
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.MultiSelectionBottomSheet
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.components.ReportPageColor
import com.pixel.player.presentation.components.SmartImageCompactListTargetSize
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.SongInfoBottomSheet
import com.pixel.player.presentation.components.extractFastScrollGlyph
import com.pixel.player.presentation.components.subcomps.EnhancedSongListItem
import com.pixel.player.presentation.components.subcomps.SelectionActionRow
import com.pixel.player.presentation.screens.QuickFillDialog
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.presentation.selection.dragToSelect
import com.pixel.player.presentation.selection.rememberDragToSelectState
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel
import com.pixel.player.presentation.viewmodel.GenreDetailListItem
import com.pixel.player.presentation.viewmodel.GenreDetailViewModel
import com.pixel.player.presentation.viewmodel.SortOption
import com.pixel.player.presentation.viewmodel.SectionData
import com.pixel.player.presentation.viewmodel.AlbumData
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.StablePlayerState
import com.pixel.player.presentation.viewmodel.UNKNOWN_GENRE_ID
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.ui.theme.LocalShowScrollbar
import com.pixel.player.ui.theme.songGroupContainer
import com.pixel.player.ui.theme.withPresetSurfaces
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.formatDuration
import com.pixel.player.utils.formatSongCount
import com.pixel.player.utils.genreLabel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.map
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.toImmutableList

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GenreDetailScreen(
    navController: NavHostController,
    genreId: String,
    playerViewModel: PlayerViewModel,
    viewModel: GenreDetailViewModel = hiltViewModel(),
    playlistViewModel: com.pixel.player.presentation.viewmodel.PlaylistViewModel = hiltViewModel(),
    cloudDownloadsViewModel: CloudDownloadsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val isMiniPlayerVisible by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
    val favoriteSongIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val swipeToQueue = rememberSwipeToQueue(playerViewModel)
    val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
    CloudDownloadToasts(cloudDownloadsViewModel)

    val haptic = LocalHapticFeedback.current

    // Song selection is shared with Library and Search through the player view model.
    val multiSelectionState = playerViewModel.multiSelectionStateHolder
    val selectedSongs by multiSelectionState.selectedSongs.collectAsStateWithLifecycle()
    val isSelectionMode by multiSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    val selectedSongIds by multiSelectionState.selectedSongIds.collectAsStateWithLifecycle()
    var showMultiSelectionSheet by remember { mutableStateOf(false) }
    var showBatchEditSheet by rememberAcrossRecreation("bulk_edit_open") { mutableStateOf(false) }

    // Start and leave with an empty selection: the holder is shared, so a selection made here
    // must not show up in Search or Library, nor one made there show up here. Leaving through the
    // top-bar back button pops the screen without going through the back handler below. A
    // recreated activity is neither, and keeps the selection.
    val activity = LocalActivity.current
    val hasStarted = rememberAcrossRecreation("selection_started") { AtomicBoolean() }
    DisposableEffect(multiSelectionState) {
        if (!hasStarted.getAndSet(true)) multiSelectionState.clearSelection()
        onDispose {
            if (activity?.isChangingConfigurations != true) multiSelectionState.clearSelection()
        }
    }

    // Back clears the selection before leaving the genre; an expanded player sheet collapses first.
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = isSelectionMode
    ) {
        multiSelectionState.clearSelection()
    }

    // Saving a batch edit or deleting clears the selection in the view model without dismissing
    // the sheets. Drop them with the selection so the next long press only selects a song. A
    // denied write permission keeps the selection, and with it the batch-edit dialog.
    LaunchedEffect(isSelectionMode) {
        if (!isSelectionMode) {
            showMultiSelectionSheet = false
            showBatchEditSheet = false
        }
    }

    val onSongLongPress: (Song) -> Unit = remember(multiSelectionState, haptic) {
        { song ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            multiSelectionState.toggleSelection(song)
        }
    }
    val dragSelectState = rememberDragToSelectState<Song>()
    // Read the holder directly: the collected selectedSongIds lag a frame behind the long press.
    val currentSelectedSongIds: () -> Set<String> = remember(multiSelectionState) {
        { multiSelectionState.selectedSongIds.value }
    }
    val onSongDragSelectionChange: (List<Song>, List<Song>) -> Unit = remember(multiSelectionState) {
        { select, deselect -> multiSelectionState.applyDragSelection(select, deselect) }
    }
    // Height of the floating selection actions, measured from the bottom of the screen.
    var selectionActionsOverlayHeight by remember { mutableStateOf(0.dp) }

    // Saved, because a scroll position is restored on the full list only.
    var isTransitionFinished by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(300)
        isTransitionFinished = true
    }

    val density = LocalDensity.current
    val darkMode = LocalPixelPlayerDarkTheme.current

    val lazyListState = rememberLazyListState()

    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val minTopBarHeight = 58.dp + statusBarHeight
    val topBarState = rememberCollapsibleTopBarState(
        lazyListState = lazyListState,
        minHeight = minTopBarHeight,
        maxHeight = 200.dp,
        opensWhenPulled = true
    )
    val isScrollbarEnabled = LocalShowScrollbar.current
    val showScrollBar by remember(isScrollbarEnabled, topBarState) {
        derivedStateOf {
            isScrollbarEnabled && topBarState.collapseFraction > 0.95f &&
                (lazyListState.canScrollForward || lazyListState.canScrollBackward)
        }
    }

    val defaultContainer = MaterialTheme.colorScheme.surfaceVariant
    val defaultOnContainer = MaterialTheme.colorScheme.onSurfaceVariant
    val themeGenre = uiState.genre
    val themeColor = remember(themeGenre, genreId, darkMode, defaultContainer, defaultOnContainer) {
        if (themeGenre != null) {
            com.pixel.player.ui.theme.GenreThemeUtils.getGenreThemeColor(
                genre = themeGenre,
                isDark = darkMode,
                fallbackGenreId = genreId
            )
        } else {
            com.pixel.player.ui.theme.GenreThemeColor(
                defaultContainer,
                defaultOnContainer
            )
        }
    }
    
    val startColor = themeColor.container
    val contentColor = themeColor.onContainer
    
    val initialDisplayName = remember(genreId) {
        // Song info passes the song's whole genre value; the view model opens its first genre, or
        // the Unknown bucket for a placeholder such as "<unknown>".
        (GenreParser.split(genreId).firstOrNull() ?: UNKNOWN_GENRE_ID)
            .replace("_", " ")
            .split(" ")
            .joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
    }
    val genreDisplayName = genreLabel(themeGenre?.name ?: uiState.genre?.name ?: initialDisplayName)
    val genreShuffleLabel = stringResource(R.string.presentation_batch_b_genre_shuffle_label, genreDisplayName)
    val genreFastScrollLabelProvider = remember(uiState.flattenedItems, uiState.sortOption) {
        { index: Int ->
            genreFastScrollLabel(
                items = uiState.flattenedItems,
                // The play actions row sits above the genre's items.
                index = (index - GenrePlayActionsItemCount).coerceAtLeast(0),
                sortOption = uiState.sortOption
            )
        }
    }
    
    val toastAddedToQueue = stringResource(R.string.toast_added_to_queue)
    val toastPlayingNext = stringResource(R.string.toast_playing_next)

    var showSortSheet by remember { mutableStateOf(false) }
    var showSongOptionsSheet by remember { mutableStateOf<Song?>(null) }
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    var playlistSheetSongs by remember { mutableStateOf<ImmutableList<Song>>(persistentListOf()) }
    val startCollectionRadio = rememberCollectionRadioStarter(playerViewModel)
    // Quick Fill closes once access to the files is given, maybe in a recreated activity by then.
    var showQuickFillDialog by rememberAcrossRecreation("quick_fill_open") { mutableStateOf(false) }

    val isUnknownGenre = remember(genreId) {
        GenreParser.split(genreId).isEmpty()
    }
    
    val customGenres by playerViewModel.customGenres.collectAsStateWithLifecycle()
    val customGenreIcons by playerViewModel.customGenreIcons.collectAsStateWithLifecycle()
    val genrePaletteStyle by playerViewModel.albumArtPaletteStyle.collectAsStateWithLifecycle(
        initialValue = AlbumArtPaletteStyle.default
    )
    val miniPlayerClearance = if (isMiniPlayerVisible) MiniPlayerHeight else 0.dp
    val fabBottomPadding = systemNavBarInset + 16.dp
    // Only the floating buttons move with the mini player; the end of the list just makes room.
    val listBottomPadding = fabBottomPadding + miniPlayerClearance
    val fabLift = animateDpAsState(targetValue = miniPlayerClearance, label = "fabLift")

    val baseColorScheme = MaterialTheme.colorScheme

    val genreColorScheme = remember(themeGenre, genreId, darkMode, genrePaletteStyle) {
        com.pixel.player.ui.theme.GenreThemeUtils.getGenreDetailColorScheme(
            genre = themeGenre,
            fallbackGenreId = genreId,
            isDark = darkMode,
            paletteStyle = genrePaletteStyle
        )
    }.withPresetSurfaces()

    MaterialTheme(colorScheme = genreColorScheme) {
        ReportPageColor(MaterialTheme.colorScheme.background)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(topBarState.nestedScrollConnection)
                .background(MaterialTheme.colorScheme.background)
        ) {
            val displayItems = if (isTransitionFinished || uiState.flattenedItems.size < 20) {
                uiState.flattenedItems
            } else {
                uiState.flattenedItems.take(20)
            }
            // Headers, spacers and dividers share the list with the songs but are not selectable.
            val dragSelectSongAt: (Int) -> Song? = remember(displayItems) {
                { index ->
                    (displayItems.getOrNull(index - GenrePlayActionsItemCount) as? GenreDetailListItem.SongItem)?.song
                }
            }
            val genreSongs = uiState.sortedSongs
            val genreSongIds = remember(genreSongs) { genreSongs.mapTo(HashSet()) { it.id } }
            val genrePlayState by remember(genreSongIds, playbackHighlightState) {
                derivedStateOf {
                    val highlight = playbackHighlightState.value
                    val playingSongId = highlight.currentSongId
                    when {
                        playingSongId == null || playingSongId !in genreSongIds -> HeroPlayState.Idle
                        highlight.showPauseButton -> HeroPlayState.Playing
                        else -> HeroPlayState.Paused
                    }
                }
            }
            val genreMenuActions = rememberCollectionPlayMenuActions(
                onPlayNext = { if (genreSongs.isNotEmpty()) playerViewModel.addSelectedAsNext(genreSongs) },
                onAddToQueue = { if (genreSongs.isNotEmpty()) playerViewModel.addSelectedToQueue(genreSongs) },
                onStartRadio = { startCollectionRadio(genreSongs, genreDisplayName) },
                onAddToPlaylist = {
                    if (genreSongs.isNotEmpty()) {
                        playlistSheetSongs = genreSongs.toImmutableList()
                        showPlaylistBottomSheet = true
                    }
                }
            )

            LazyColumn(
                state = lazyListState,
                contentPadding = LocalScreenSideMargins.current + PaddingValues(
                    top = minTopBarHeight + 8.dp,
                    start = 8.dp,
                    end = 8.dp + detailScrollbarInset,
                    bottom = listBottomPadding + 148.dp
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .offset { IntOffset(0, topBarState.listOffsetPx(overlapPx = 0f)) }
                    .dragToSelect(
                        state = dragSelectState,
                        listState = lazyListState,
                        itemAt = dragSelectSongAt,
                        itemKey = Song::id,
                        selectedKeys = currentSelectedSongIds,
                        onSelectionChange = onSongDragSelectionChange,
                        // The collapsed top bar always covers this much of the list's top.
                        topInset = minTopBarHeight,
                        bottomInset = {
                            when {
                                isSelectionMode -> selectionActionsOverlayHeight
                                isMiniPlayerVisible -> systemNavBarInset + MiniPlayerHeight
                                else -> systemNavBarInset
                            }
                        }
                    )
            ) {
                if (genreSongs.isEmpty() && !uiState.isLoadingSongs) {
                    item(key = "genre_no_songs", contentType = "genre_no_songs") {
                        GenreWithoutSongs(loadFailed = uiState.loadFailed, onRetry = viewModel::retry)
                    }
                } else item(key = "genre_play_actions", contentType = "genre_play_actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val playbackEnabled = !isSelectionMode && genreSongs.isNotEmpty()
                        CollectionShuffleButton(
                            onClick = {
                                if (genreSongs.isNotEmpty()) {
                                    playerViewModel.playSongsShuffled(
                                        songsToPlay = genreSongs,
                                        queueName = genreShuffleLabel,
                                        startAtZero = true,
                                        source = PlaybackQueueSource.Genre(genreId)
                                    )
                                }
                            },
                            enabled = playbackEnabled,
                            modifier = Modifier
                                .width(76.dp)
                                .height(56.dp)
                        )
                        CollectionPlaySplitButton(
                            playState = genrePlayState,
                            onPlay = {
                                if (genrePlayState != HeroPlayState.Idle) {
                                    playerViewModel.playPause()
                                } else {
                                    genreSongs.firstOrNull()?.let { first ->
                                        playerViewModel.showAndPlaySong(
                                            first,
                                            genreSongs,
                                            genreDisplayName,
                                            source = PlaybackQueueSource.Genre(genreId),
                                            startUnshuffled = true
                                        )
                                    }
                                }
                            },
                            menuActions = genreMenuActions,
                            enabled = playbackEnabled,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                items(
                    items = displayItems,
                    key = { it.key },
                    contentType = { it::class }
                ) { item ->
                    when (item) {
                        is GenreDetailListItem.ArtistHeader -> {
                            GenreArtistHeader(
                                artistName = item.artistName,
                                artistImageUrl = item.artistIds.firstNotNullOfOrNull(uiState.artistImages::get)
                            )
                        }
                        is GenreDetailListItem.AlbumHeader -> {
                            GenreAlbumHeader(
                                album = item.album,
                                useArtistStyle = item.useArtistStyle,
                                onPlayAlbum = {
                                    item.album.songs.firstOrNull()?.let { firstSong ->
                                        playerViewModel.showAndPlaySong(
                                            firstSong,
                                            item.album.songs,
                                            item.album.name,
                                            source = PlaybackQueueSource.Album(item.album.id)
                                        )
                                    }
                                }
                            )
                        }
                        is GenreDetailListItem.SongItem -> {
                            GenreSongItemWrapper(
                                item = item,
                                playbackHighlightState = playbackHighlightState,
                                onSongClick = { song ->
                                    playerViewModel.onSongListTap(
                                        song,
                                        uiState.sortedSongs,
                                        genreDisplayName,
                                        source = PlaybackQueueSource.Genre(genreId)
                                    )
                                },
                                onMoreOptionsClick = { song -> showSongOptionsSheet = song },
                                onSwipeToQueue = swipeToQueue,
                                isSelectionMode = isSelectionMode,
                                isSelected = item.song.id in selectedSongIds,
                                selectionIndex = multiSelectionState.getSelectionIndex(item.song.id),
                                onLongPress = {
                                    onSongLongPress(item.song)
                                    dragSelectState.onItemLongPressed(item.song)
                                }
                            )
                        }
                        is GenreDetailListItem.Spacer -> {
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(item.heightDp.dp)
                                    .run {
                                        if (item.useSurfaceBackground) background(MaterialTheme.colorScheme.songGroupContainer)
                                        else this
                                    }
                            )
                        }
                        is GenreDetailListItem.Divider -> {
                             Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.songGroupContainer)
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                HorizontalDivider(modifier = Modifier.alpha(0.3f))
                            }
                        }
                    }
                }
            }

            if (showScrollBar) {
                ExpressiveScrollBar(
                    listState = lazyListState,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(
                            top = minTopBarHeight + 12.dp,
                            bottom = listBottomPadding + 112.dp
                        ),
                    dragLabelProvider = genreFastScrollLabelProvider
                )
            }

            GenreCollapsibleTopBar(
                title = genreDisplayName,
                state = topBarState,
                onBackPressed = rememberBackAction(navController),
                startColor = startColor,
                contentColor = contentColor,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                collapsedContentColor = MaterialTheme.colorScheme.onSurface
            )

            if (isSelectionMode) {
                // SelectionActionRow has no background of its own, so give it a surface while it
                // floats over the list.
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            selectionActionsOverlayHeight = with(density) { size.height.toDp() }
                        }
                        .padding(LocalScreenSideMargins.current)
                        .padding(start = 16.dp, end = 16.dp, bottom = listBottomPadding + 16.dp)
                        .zIndex(10f)
                ) {
                    SelectionActionRow(
                        selectedCount = selectedSongs.size,
                        onSelectAll = { multiSelectionState.selectAll(uiState.sortedSongs) },
                        onDeselect = { multiSelectionState.clearSelection() },
                        onOptionsClick = { showMultiSelectionSheet = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    )
                }
            } else {
                // Only reachable outside selection mode, so the sort sheet can't open mid-selection.
                Box(
                     modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset { IntOffset(0, -fabLift.value.roundToPx()) }
                        .padding(bottom = fabBottomPadding + 26.dp, end = 16.dp)
                        .zIndex(10f)
                ) {
                     MediumFloatingActionButton(
                        onClick = { showSortSheet = true },
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        shape = appCornerShape(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.cd_options),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            val playingItemIndex by remember(displayItems, playbackHighlightState) {
                derivedStateOf {
                    val playingSongId = playbackHighlightState.value.currentSongId
                    if (playingSongId == null) {
                        -1
                    } else {
                        displayItems.indexOfFirst {
                            it is GenreDetailListItem.SongItem && it.song.id == playingSongId
                        }.let { if (it < 0) -1 else it + GenrePlayActionsItemCount }
                    }
                }
            }
            LocateCurrentSongButton(
                listState = lazyListState,
                targetIndex = playingItemIndex,
                enabled = !isSelectionMode,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset { IntOffset(0, -fabLift.value.roundToPx()) }
                    // Stacked over the options FAB, centred on it.
                    .padding(bottom = fabBottomPadding + 26.dp + 80.dp + 12.dp, end = 36.dp)
                    .zIndex(10f)
            )

            if (showSortSheet) {
                val appStorage = LocalContext.current.dataDir
                val canQuickFill = remember(uiState.songs, isUnknownGenre) {
                    isUnknownGenre && uiState.songs.any { SongAction.EDIT_TAGS in it.actionsIn(appStorage) }
                }
                GenreSortBottomSheet(
                    onDismiss = { showSortSheet = false },
                    currentSort = uiState.sortOption,
                    onSortSelected = viewModel::updateSortOption,
                    onShuffle = {
                        if (uiState.sortedSongs.isNotEmpty()) {
                            playerViewModel.playSongsShuffled(
                                songsToPlay = uiState.sortedSongs,
                                queueName = genreShuffleLabel,
                                startAtZero = true,
                                source = PlaybackQueueSource.Genre(genreId)
                            )
                        }
                    },
                    headerContent = if (canQuickFill) {
                        { sheetCloser ->
                            Button(
                                onClick = { sheetCloser.close { showQuickFillDialog = true } },
                                modifier = Modifier.fillMaxWidth().height(56.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                shapes = ButtonDefaults.shapesFor(56.dp)
                            ) {
                                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.genre_quick_fill),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    } else null
                )
            }

            MaterialTheme(colorScheme = baseColorScheme) {
                QuickFillDialog(
                    visible = showQuickFillDialog,
                    songs = remember(uiState.songs) { uiState.songs.toImmutableList() },
                    customGenres = customGenres,
                    customGenreIcons = customGenreIcons,
                    onDismiss = { showQuickFillDialog = false },
                    onApply = { songs, genre ->
                        playerViewModel.saveBatchMetadata(songs, SongTagChanges(genre = genre)) {
                            showQuickFillDialog = false
                        }
                    },
                    onAddCustomGenre = { genre, iconRes ->
                        playerViewModel.addCustomGenre(genre, iconRes)
                    }
                )
            }
        
            showSongOptionsSheet?.let { listSong ->
                // Selecting the song loads the whole library row, lyrics included, and follows the
                // edits made from this sheet.
                LaunchedEffect(listSong.id) { playerViewModel.selectSongForInfo(listSong) }
                val selectedSong by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
                val song = selectedSong?.takeIf { it.id == listSong.id } ?: listSong
                val isFavorite = favoriteSongIds.contains(song.id)

                MaterialTheme(
                    colorScheme = genreColorScheme,
                    typography = MaterialTheme.typography,
                    shapes = MaterialTheme.shapes
                ) {
                    SongInfoBottomSheet(
                        song = song,
                        isFavorite = isFavorite,
                        onToggleFavorite = {
                            playerViewModel.toggleFavoriteSpecificSong(song)
                        },
                        onDismiss = { showSongOptionsSheet = null },
                        onPlaySong = {
                            playerViewModel.showAndPlaySong(
                                song,
                                uiState.sortedSongs,
                                genreDisplayName,
                                source = PlaybackQueueSource.Genre(genreId)
                            )
                            showSongOptionsSheet = null
                        },
                        onAddToQueue = {
                            playerViewModel.addSongToQueue(song)
                            showSongOptionsSheet = null
                            playerViewModel.sendToast(toastAddedToQueue)
                        },
                        onAddNextToQueue = {
                            playerViewModel.addSongNextToQueue(song)
                            showSongOptionsSheet = null
                            playerViewModel.sendToast(toastPlayingNext)
                        },
                        onAddToPlayList = {
                            playlistSheetSongs = persistentListOf(song)
                            showPlaylistBottomSheet = true
                        },
                        onDeleteFromDevice = playerViewModel::deleteFromDevice,
                        onNavigateToAlbum = {
                            navController.navigateSafelyReplacing(
                                route = com.pixel.player.presentation.navigation.Screen.AlbumDetail.createRoute(song.albumId),
                                patternToPop = com.pixel.player.presentation.navigation.Screen.AlbumDetail.route
                            )
                            showSongOptionsSheet = null
                        },
                        onNavigateToArtist = {
                            navController.navigateSafelyReplacing(
                                route = com.pixel.player.presentation.navigation.Screen.ArtistDetail.createRoute(song.artistId),
                                patternToPop = com.pixel.player.presentation.navigation.Screen.ArtistDetail.route
                            )
                            showSongOptionsSheet = null
                        },
                        onNavigateToArtistById = { artistId ->
                            navController.navigateSafelyReplacing(
                                route = com.pixel.player.presentation.navigation.Screen.ArtistDetail.createRoute(artistId),
                                patternToPop = com.pixel.player.presentation.navigation.Screen.ArtistDetail.route
                            )
                            showSongOptionsSheet = null
                        },
                        onNavigateToGenre = {
                            song.genre?.let {
                                navController.navigateSafelyReplacing(
                                    route = com.pixel.player.presentation.navigation.Screen.GenreDetail.createRoute(it),
                                    patternToPop = com.pixel.player.presentation.navigation.Screen.GenreDetail.route
                                )
                            }
                            showSongOptionsSheet = null
                        },
                        onEditSong = { changes ->
                            playerViewModel.editSongMetadata(song, changes)
                        },
                        removeFromListTrigger = {}
                    )
                }
            }

            // Shared by the single-song options sheet and the multi-selection sheet.
            if (showPlaylistBottomSheet && playlistSheetSongs.isNotEmpty()) {
                com.pixel.player.presentation.components.PlaylistBottomSheet(
                    playlistUiState = playlistUiState,
                    songs = playlistSheetSongs,
                    onDismiss = {
                        showPlaylistBottomSheet = false
                        playlistSheetSongs = persistentListOf()
                    },
                    bottomBarHeight = 0.dp,
                    playerViewModel = playerViewModel
                )
            }

            if (showMultiSelectionSheet && selectedSongs.isNotEmpty()) {
                MultiSelectionBottomSheet(
                    selectedSongs = selectedSongs,
                    favoriteSongIds = favoriteSongIds,
                    onDismiss = { showMultiSelectionSheet = false },
                    onPlayAll = {
                        playerViewModel.playSelectedSongs(selectedSongs)
                        showMultiSelectionSheet = false
                    },
                    onAddToQueue = {
                        playerViewModel.addSelectedToQueue(selectedSongs)
                        showMultiSelectionSheet = false
                    },
                    onPlayNext = {
                        playerViewModel.addSelectedAsNext(selectedSongs)
                        showMultiSelectionSheet = false
                    },
                    onAddToPlaylist = {
                        playlistSheetSongs = selectedSongs
                        multiSelectionState.clearSelection()
                        showMultiSelectionSheet = false
                        showPlaylistBottomSheet = true
                    },
                    onToggleLikeAll = { shouldLike ->
                        if (shouldLike) {
                            playerViewModel.likeSelectedSongs(selectedSongs)
                        } else {
                            playerViewModel.unlikeSelectedSongs(selectedSongs)
                        }
                        showMultiSelectionSheet = false
                    },
                    onShareAll = {
                        playerViewModel.shareSelectedAsZip(selectedSongs)
                        showMultiSelectionSheet = false
                    },
                    onDownloadAll = {
                        cloudDownloadsViewModel.downloadSelected(selectedSongs)
                        multiSelectionState.clearSelection()
                        showMultiSelectionSheet = false
                    },
                    onDeleteAll = { playerViewModel.deleteSelectedFromDevice(it, selectedSongs) },
                    onBatchEdit = {
                        showMultiSelectionSheet = false
                        showBatchEditSheet = true
                    }
                )
            }

            EditMultipleSongsSheet(
                visible = showBatchEditSheet && selectedSongs.isNotEmpty(),
                songs = selectedSongs,
                onDismiss = { showBatchEditSheet = false },
                onSave = { songs, changes ->
                    playerViewModel.saveBatchMetadata(songs, changes)
                }
            )

            if (uiState.isLoadingSongs) {
                ContainedLoadingIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun GenreWithoutSongs(loadFailed: Boolean, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        if (loadFailed) {
            ExpressiveEmptyState(
                icon = painterResource(R.drawable.rounded_category_24),
                title = stringResource(R.string.genre_page_load_failed),
                actionLabel = stringResource(R.string.library_retry),
                onAction = onRetry,
                scrollable = false
            )
        } else {
            ExpressiveEmptyState(
                icon = painterResource(R.drawable.rounded_category_24),
                title = stringResource(R.string.genre_page_empty_title),
                body = stringResource(R.string.genre_page_empty_subtitle),
                scrollable = false
            )
        }
    }
}

/** Rows above the genre's own items: the shuffle + play split button row. */
private const val GenrePlayActionsItemCount = 1

private fun genreFastScrollLabel(
    items: List<GenreDetailListItem>,
    index: Int,
    sortOption: SortOption
): String? {
    if (items.isEmpty()) return null

    val clampedIndex = index.coerceIn(0, items.lastIndex)
    for (candidateIndex in clampedIndex downTo 0) {
        val label = items[candidateIndex].fastScrollLabel(sortOption)
        if (!label.isNullOrBlank()) {
            return label
        }
    }

    return null
}

private fun GenreDetailListItem.fastScrollLabel(sortOption: SortOption): String? =
    when (sortOption) {
        SortOption.ARTIST -> when (this) {
            is GenreDetailListItem.ArtistHeader -> extractFastScrollGlyph(artistName)
            is GenreDetailListItem.AlbumHeader -> extractFastScrollGlyph(album.songs.firstOrNull()?.artist)
            is GenreDetailListItem.SongItem -> extractFastScrollGlyph(song.artist)
            is GenreDetailListItem.Spacer,
            is GenreDetailListItem.Divider -> null
        }

        SortOption.ALBUM -> when (this) {
            is GenreDetailListItem.ArtistHeader -> null
            is GenreDetailListItem.AlbumHeader -> extractFastScrollGlyph(album.name)
            is GenreDetailListItem.SongItem -> extractFastScrollGlyph(song.album)
            is GenreDetailListItem.Spacer,
            is GenreDetailListItem.Divider -> null
        }

        SortOption.TITLE -> when (this) {
            is GenreDetailListItem.ArtistHeader -> null
            is GenreDetailListItem.AlbumHeader -> null
            is GenreDetailListItem.SongItem -> extractFastScrollGlyph(song.title)
            is GenreDetailListItem.Spacer,
            is GenreDetailListItem.Divider -> null
        }
    }

@Composable
private fun GenreCollapsibleTopBar(
    title: String,
    state: CollapsibleTopBarState,
    onBackPressed: () -> Unit,
    startColor: Color,
    containerColor: Color,
    contentColor: Color,
    collapsedContentColor: Color
) {
    val expandedGradient = remember(startColor) {
        Brush.verticalGradient(listOf(startColor.copy(alpha = 0.8f), startColor.copy(alpha = 0f)))
    }
    val currentContentColor = ColorProducer { lerp(contentColor, collapsedContentColor, state.solidAlpha) }

    Box(
        modifier = Modifier
            .zIndex(5f)
            .fillMaxWidth()
            .drawBehind {
                drawRect(containerColor, alpha = state.solidAlpha)
                drawRect(expandedGradient, alpha = 1f - state.solidAlpha)
            }
    ) {
        ScrollsListBehind(state.lazyListState)
        Box(
            modifier = Modifier
                .collapsibleTopBarHeight(state)
                .fillMaxSize()
                .padding(LocalScreenSideMargins.current)
                .statusBarsPadding()
        ) {
            ExpressiveBackButton(
                onClick = onBackPressed,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 4.dp)
                    .zIndex(10f)
                    // Both of the button's colors are this one, which changes while the bar collapses.
                    .graphicsLayer { colorFilter = ColorFilter.tint(currentContentColor()) },
                containerColor = contentColor.copy(alpha = 0.1f),
                contentColor = contentColor
            )

            ExpressiveTopBarContent(
                title = title,
                state = state,
                titleColor = currentContentColor
            )
        }
    }
}

@Composable
fun GenreArtistHeader(
    artistName: String,
    artistImageUrl: String?
) {
    val headerShape = appCornerShape(topStart = 24.dp, topEnd = 24.dp)

    val context = LocalContext.current
    val avatarSizePx = with(LocalDensity.current) { 48.dp.roundToPx().coerceAtLeast(1) }
    val imageRequest = remember(context, artistImageUrl, avatarSizePx) {
        if (!artistImageUrl.isNullOrEmpty()) {
            ImageRequest.Builder(context)
                .data(artistImageUrl)
                .size(avatarSizePx)
                .crossfade(true)
                .build()
        } else null
    }

    Surface(
        color = MaterialTheme.colorScheme.songGroupContainer,
        shape = headerShape,
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    if (imageRequest != null) {
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = artistName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = stringResource(R.string.cd_generic_artist),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(10.dp)
                                .fillMaxSize()
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))
                Text(
                    text = artistLabel(artistName),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun GenreAlbumHeader(
    album: AlbumData,
    useArtistStyle: Boolean,
    onPlayAlbum: () -> Unit
) {
    val containerColor = MaterialTheme.colorScheme.songGroupContainer
    val shape = if (useArtistStyle) RectangleShape else appCornerShape(topStart = 24.dp, topEnd = 24.dp)
    
    Box(
         modifier = Modifier
            .fillMaxWidth()
            .background(containerColor, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmartImage(
                model = album.artUri,
                contentDescription = null,
                targetSize = SmartImageCompactListTargetSize,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = albumLabel(album.name),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.albumTitleMarquee(album.name),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold
                )
                val songCount = formatSongCount(album.songs.size)
                Text(
                    // Under an artist's own header the name would only repeat it.
                    text = if (useArtistStyle || album.artist.isBlank()) songCount else "$songCount · ${artistLabel(album.artist)}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onPlayAlbum,
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.cd_play_album))
            }
        }
    }
}

@Composable
fun GenreSongItemWrapper(
    item: com.pixel.player.presentation.viewmodel.GenreDetailListItem.SongItem,
    playbackHighlightState: State<com.pixel.player.presentation.viewmodel.PlaybackHighlightState>,
    onSongClick: (Song) -> Unit,
    onMoreOptionsClick: (Song) -> Unit,
    onSwipeToQueue: ((Song) -> Unit)? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    onLongPress: () -> Unit = {}
) {
    val song = item.song
    val isFirstInAlbum = item.isFirstInAlbum
    val isLastInAlbum = item.isLastInAlbum
    val isLastAlbumInSection = item.isLastAlbumInSection
    val useArtistStyle = item.useArtistStyle

    val songItemShape = remember(isFirstInAlbum, isLastInAlbum) {
        when {
            isFirstInAlbum && isLastInAlbum -> RoundedCornerShape(16.dp)
            isFirstInAlbum -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
            isLastInAlbum -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
            else -> RoundedCornerShape(4.dp)
        }
    }
    
    val containerShape = if (isLastInAlbum && isLastAlbumInSection) {
        appCornerShape(bottomEnd = 24.dp, bottomStart = 24.dp)
    } else {
        RectangleShape
    }
   
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.songGroupContainer, containerShape)
            .padding(horizontal = 8.dp) 
            .padding(bottom = if (isLastInAlbum && !isLastAlbumInSection && useArtistStyle) 8.dp else 0.dp)
    ) {
        Column {
            if (!isFirstInAlbum) Spacer(Modifier.height(2.dp))
            
            val isCurrent by remember(song.id, playbackHighlightState) {
                derivedStateOf { playbackHighlightState.value.currentSongId == song.id }
            }
            val isPlaying by remember(song.id, playbackHighlightState) {
                derivedStateOf {
                    val h = playbackHighlightState.value
                    h.currentSongId == song.id && h.isPlaying
                }
            }

            EnhancedSongListItem(
                 song = song,
                 isPlaying = isPlaying,
                 isCurrentSong = isCurrent,
                 showAlbumArt = false,
                 customShape = songItemShape,
                 onClick = { onSongClick(song) },
                 onMoreOptionsClick = onMoreOptionsClick,
                 onSwipeToQueue = onSwipeToQueue?.let { { it(song) } },
                 isSelected = isSelected,
                 selectionIndex = selectionIndex,
                 isSelectionMode = isSelectionMode,
                 onLongPress = onLongPress
             )
             
             if (isLastInAlbum) Spacer(Modifier.height(8.dp))
        }
    }
}
