package com.lostf1sh.pixelplayeross.presentation.screens

import com.lostf1sh.pixelplayeross.presentation.components.SwipeToQueueBox
import com.lostf1sh.pixelplayeross.presentation.components.rememberSwipeToQueue
import android.widget.Toast
import com.lostf1sh.pixelplayeross.presentation.navigation.navigateSafely
import com.lostf1sh.pixelplayeross.presentation.navigation.navigateSafelyReplacing

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.offset
import com.lostf1sh.pixelplayeross.data.playlist.PlaylistSongSearch
import com.lostf1sh.pixelplayeross.presentation.components.ExpandingSearchFab
import com.lostf1sh.pixelplayeross.presentation.components.ExpandingSearchFabSize
import com.lostf1sh.pixelplayeross.presentation.components.LibrarySheetToggleCard
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.TwoRowsTopAppBar
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import coil.size.Size
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.presentation.components.AutoScrollingText
import com.lostf1sh.pixelplayeross.presentation.components.DetailSongSelectionControls
import com.lostf1sh.pixelplayeross.presentation.components.DetailSongSelectionControlsHeight
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.components.PlaylistBottomSheet
import com.lostf1sh.pixelplayeross.presentation.components.CollectionShuffleButton
import com.lostf1sh.pixelplayeross.presentation.components.HeroPlayState
import com.lostf1sh.pixelplayeross.presentation.components.expressive.CollectionPlaySplitButton
import com.lostf1sh.pixelplayeross.presentation.components.expressive.LocateCurrentSongButton
import com.lostf1sh.pixelplayeross.presentation.components.expressive.rememberCollectionPlayMenuActions
import com.lostf1sh.pixelplayeross.presentation.components.expressive.rememberCollectionRadioStarter
import com.lostf1sh.pixelplayeross.presentation.components.PlaylistCover
import com.lostf1sh.pixelplayeross.presentation.components.PlayerSheetAwareBackHandler
import com.lostf1sh.pixelplayeross.presentation.components.QueuePlaylistSongItem
import com.lostf1sh.pixelplayeross.presentation.components.SongPickerBottomSheet
import com.lostf1sh.pixelplayeross.presentation.components.ExpressiveScrollBar
import com.lostf1sh.pixelplayeross.presentation.components.animatedScrollbarInset
import com.lostf1sh.pixelplayeross.ui.theme.LocalShowScrollbar
import com.lostf1sh.pixelplayeross.presentation.components.SmartImage
import com.lostf1sh.pixelplayeross.presentation.components.SongInfoBottomSheet
import com.lostf1sh.pixelplayeross.presentation.components.subcomps.TightWrapText
import com.lostf1sh.pixelplayeross.presentation.components.resolveNavBarOccupiedHeight
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.window.core.layout.WindowSizeClass
import com.lostf1sh.pixelplayeross.presentation.navigation.Screen
import com.lostf1sh.pixelplayeross.presentation.selection.DetailSongSelection
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlayerViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlaylistViewModel
import com.lostf1sh.pixelplayeross.presentation.viewmodel.CloudDownloadsViewModel
import com.lostf1sh.pixelplayeross.data.offline.CloudOfflineRepository
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlaylistViewModel.Companion.FOLDER_PLAYLIST_PREFIX
import com.lostf1sh.pixelplayeross.presentation.utils.LocalAppHapticsConfig
import com.lostf1sh.pixelplayeross.presentation.utils.getSegmentedItemShape
import com.lostf1sh.pixelplayeross.presentation.utils.performAppCompatHapticFeedback
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import com.lostf1sh.pixelplayeross.presentation.viewmodel.PlaylistSongsOrderMode
import com.lostf1sh.pixelplayeross.utils.formatSongCount
import com.lostf1sh.pixelplayeross.utils.formatTotalDuration
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.lostf1sh.pixelplayeross.presentation.components.LibrarySortBottomSheet
import com.lostf1sh.pixelplayeross.data.model.SortOption
import com.lostf1sh.pixelplayeross.data.model.PlaylistShapeType
import com.lostf1sh.pixelplayeross.data.model.isSmartPlaylist
import com.lostf1sh.pixelplayeross.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.lostf1sh.pixelplayeross.presentation.components.rememberModalSheetState
import com.lostf1sh.pixelplayeross.presentation.components.PlaylistEqSheet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class
)
@Composable
fun PlaylistDetailScreen(
    playlistId: String,
    onBackClick: () -> Unit,
    onDeletePlayListClick: () -> Unit,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    cloudDownloadsViewModel: CloudDownloadsViewModel = hiltViewModel(),
    navController: NavController
) {
    val uiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val hasCurrentSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
    val selection = remember(playlistId) { DetailSongSelection<Pair<Int, String>>() }
    val isSelectionMode = selection.isActive
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = isSelectionMode,
        onBack = selection::clear
    )
    val context = LocalContext.current
    val fallbackPlaylistName = stringResource(R.string.shortcut_playlist_short)
    val sortSongsLabel = stringResource(R.string.presentation_batch_b_sort_songs)
    val moreOptionsLabel = stringResource(R.string.presentation_batch_b_more_options)
    val addSongsCd = stringResource(R.string.presentation_batch_b_add_songs)
    val addLabel = stringResource(R.string.presentation_batch_b_add)
    val removeLabel = stringResource(R.string.cd_remove)
    val removeSongsCd = stringResource(R.string.presentation_batch_b_remove_songs)
    val reorderLabel = stringResource(R.string.presentation_batch_b_reorder)
    val reorderSongsCd = stringResource(R.string.presentation_batch_b_reorder_songs)
    val reorderSongCd = stringResource(R.string.presentation_batch_b_reorder_song)
    val playlistEmptyTitle = stringResource(R.string.presentation_batch_b_playlist_empty_title)
    val playlistEmptyFolder = stringResource(R.string.presentation_batch_b_playlist_empty_folder_body)
    val playlistEmptyAddHint = stringResource(R.string.presentation_batch_b_playlist_empty_add_hint)
    val playlistOptionsTitle = stringResource(R.string.presentation_batch_b_playlist_options_title)
    val editPlaylistLabel = stringResource(R.string.presentation_batch_b_edit_playlist)
    val deletePlaylistLabel = stringResource(R.string.presentation_batch_b_delete_playlist)
    val setDefaultTransitionLabel = stringResource(R.string.presentation_batch_b_set_default_transition)
    val exportPlaylistLabel = stringResource(R.string.presentation_batch_b_export_playlist)
    val downloadPlaylistLabel = stringResource(R.string.cloud_playlist_download)
    val playlistEqPresetLabel = stringResource(R.string.playlist_action_eq_preset)
    val deletePlaylistConfirmTitle = stringResource(R.string.presentation_batch_b_delete_playlist_confirm_title)
    val localDeleteConfirmBody = stringResource(R.string.presentation_batch_b_delete_playlist_confirm_body)
    val sortSheetTitle = stringResource(R.string.presentation_batch_b_sort_songs)
    val toastAddedToQueue = stringResource(R.string.toast_added_to_queue)
    val toastPlayingNext = stringResource(R.string.toast_playing_next)
    val currentPlaylist = uiState.currentPlaylistDetails
    val isFolderPlaylist = currentPlaylist?.id?.startsWith(FOLDER_PLAYLIST_PREFIX) == true
    val isSmartPlaylist = currentPlaylist?.isSmartPlaylist == true
    val readOnlyServerPlaylistIds by playlistViewModel.readOnlyServerPlaylistIds.collectAsStateWithLifecycle()
    // Navidrome/Subsonic playlists of other users, and server smart playlists.
    val isReadOnlyServerPlaylist = currentPlaylist?.id in readOnlyServerPlaylistIds
    val isEditablePlaylist = !isFolderPlaylist && !isSmartPlaylist && !isReadOnlyServerPlaylist
    val deletePlaylistConfirmBody = when {
        currentPlaylist?.id?.startsWith(NavidromePlaylistWriteBack.APP_PLAYLIST_PREFIX) == true ->
            stringResource(R.string.subsonic_playlist_delete_confirm_body, currentPlaylist.name)
        currentPlaylist?.id?.startsWith(JellyfinPlaylistWriteBack.APP_PLAYLIST_PREFIX) == true ->
            stringResource(R.string.jellyfin_playlist_delete_confirm_body, currentPlaylist.name)
        else -> localDeleteConfirmBody
    }
    val songsInPlaylist = uiState.currentPlaylistSongs
    val cloudSongsInPlaylist = remember(songsInPlaylist) {
        CloudOfflineRepository.downloadCandidates(songsInPlaylist)
    }

    LaunchedEffect(playlistId) {
        playlistViewModel.loadPlaylistDetails(playlistId)
    }

    var showAddSongsSheet by remember { mutableStateOf(false) }

    var isReorderModeEnabled by remember { mutableStateOf(false) }
    var isRemoveModeEnabled by remember { mutableStateOf(false) }
    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    var showPlaylistOptionsSheet by remember { mutableStateOf(false) }
    var showPlaylistEqSheet by remember { mutableStateOf(false) }
    var showEditPlaylistDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    val m3uExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        uri?.let {
            currentPlaylist?.let { playlist ->
                playlistViewModel.exportM3u(playlist, it, context)
            }
        }
    }

    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val swipeToQueue = rememberSwipeToQueue(playerViewModel)
    val stableOnMoreOptionsClick: (Song) -> Unit = remember {
        { song ->
            playerViewModel.selectSongForInfo(song)
            showSongInfoBottomSheet = true
        }
    }
    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPadding = MiniPlayerHeight + systemNavBarInset + 16.dp
    val selectionBottomPadding = if (hasCurrentSong) listBottomPadding else systemNavBarInset + 16.dp
    val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
    val useNavigationRail = currentWindowAdaptiveInfo().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(systemNavBarInset, navBarCompactMode, useNavigationRail)
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    // "Add to playlist" from the play split button: the whole playlist, not one song.
    var showCollectionPlaylistSheet by remember { mutableStateOf(false) }
    val startCollectionRadio = rememberCollectionRadioStarter(playerViewModel)
    // The initial position identifies an occurrence, even when the same song appears twice.
    // Move the entry with its key so dragging never changes a row's identity.
    var localReorderableEntries by remember(songsInPlaylist) {
        mutableStateOf(songsInPlaylist.withIndex().toList())
    }
    val localReorderableSongs = remember(localReorderableEntries) {
        localReorderableEntries.map { it.value }
    }

    // In-playlist search. The list filters only while the bar is open and holds text; rows keep
    // their keys, so selection and playback work on the results as on the full list.
    var isSearchVisible by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val isFiltering = isSearchVisible && searchQuery.isNotBlank()
    val searchHaystacks by produceState<Map<String, String>>(
        initialValue = emptyMap(),
        key1 = songsInPlaylist,
        key2 = isSearchVisible
    ) {
        value = if (!isSearchVisible || songsInPlaylist.isEmpty()) {
            emptyMap()
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                songsInPlaylist.associate { song -> song.id to PlaylistSongSearch.haystackOf(song) }
            }
        }
    }
    val displayedEntries = remember(localReorderableEntries, searchHaystacks, searchQuery, isFiltering) {
        if (!isFiltering) {
            localReorderableEntries
        } else {
            PlaylistSongSearch.filter(localReorderableEntries, searchQuery) { entry ->
                searchHaystacks[entry.value.id] ?: PlaylistSongSearch.haystackOf(entry.value)
            }
        }
    }

    val visibleSongs = remember(displayedEntries) {
        displayedEntries.associate { (it.index to it.value.id) to it.value }
    }
    LaunchedEffect(localReorderableEntries.isEmpty()) {
        if (localReorderableEntries.isEmpty()) selection.clear()
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current
    var lastMovedFrom by remember { mutableStateOf<Int?>(null) }
    var lastMovedTo by remember { mutableStateOf<Int?>(null) }

    val reorderableState = rememberReorderableLazyListState(
        lazyListState = listState,
        onMove = { from, to ->
            localReorderableEntries = localReorderableEntries.toMutableList().apply {
                add(to.index, removeAt(from.index))
            }
            if (lastMovedFrom == null) {
                lastMovedFrom = from.index
            }
            lastMovedTo = to.index
        }
    )

    LaunchedEffect(reorderableState.isAnyItemDragging, isEditablePlaylist) {
        if (isEditablePlaylist && !reorderableState.isAnyItemDragging && lastMovedFrom != null && lastMovedTo != null) {
            currentPlaylist?.let {
                playlistViewModel.reorderSongsInPlaylist(it.id, lastMovedFrom!!, lastMovedTo!!)
            }
            lastMovedFrom = null
            lastMovedTo = null
        } else if (!isEditablePlaylist && !reorderableState.isAnyItemDragging) {
            lastMovedFrom = null
            lastMovedTo = null
        }
    }

    // While searching the bar stays collapsed: the results need the room.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(
        state = rememberTopAppBarState(),
        canScroll = { !isSearchVisible }
    )
    val searchMotion = remember { MotionScheme.expressive() }
    val focusManager = LocalFocusManager.current
    val closeSearch: () -> Unit = {
        focusManager.clearFocus()
        isSearchVisible = false
        searchQuery = ""
    }
    // Opening the search collapses the top bar and leaves reorder mode; closing it brings the
    // bar back. Coming back to the screen must not replay either.
    var appliedSearchVisibility by rememberSaveable { mutableStateOf(isSearchVisible) }
    LaunchedEffect(isSearchVisible) {
        if (appliedSearchVisibility == isSearchVisible) return@LaunchedEffect
        appliedSearchVisibility = isSearchVisible
        if (isSearchVisible) isReorderModeEnabled = false
        val appBarState = scrollBehavior.state
        // Not laid out yet: there is no collapsed height to travel to.
        if (appBarState.heightOffsetLimit == -Float.MAX_VALUE) return@LaunchedEffect
        val target = if (isSearchVisible) appBarState.heightOffsetLimit else 0f
        animate(
            initialValue = appBarState.heightOffset,
            targetValue = target,
            animationSpec = searchMotion.defaultSpatialSpec()
        ) { value, _ -> appBarState.heightOffset = value }
    }
    LaunchedEffect(searchQuery, isFiltering) {
        if (isFiltering && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            listState.scrollToItem(0)
        }
    }
    val isSearchEnabled = uiState.isPlaylistSearchEnabled
    val hasSongs = localReorderableEntries.isNotEmpty()
    // Turning the feature off from the options sheet, or emptying the playlist, takes an open
    // search bar down with it.
    LaunchedEffect(isSearchEnabled, hasSongs) {
        if ((!isSearchEnabled || !hasSongs) && isSearchVisible) closeSearch()
    }
    // Registered after the selection handler: while selecting, back clears the selection first.
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = isSearchVisible && !isSelectionMode,
        onBack = closeSearch
    )
    val showSearchControl = isSearchEnabled && hasSongs && !isSelectionMode
    val imeInsets = WindowInsets.ime
    val density = LocalDensity.current
    // Level with the space above the mini player, or just above the keyboard while it is up.
    // Read only in layout, so the keyboard animation relayouts instead of recomposing.
    val searchControlBottomPadding: () -> Dp = {
        val imeBottom = with(density) { imeInsets.getBottom(density).toDp() }
        maxOf(selectionBottomPadding, imeBottom + SearchControlGap)
    }
    // The cover would leave no room for the songs on short (landscape phone) windows.
    val hasRoomForCover = LocalWindowInfo.current.containerDpSize.height >= 560.dp
    // The same first songs the library thumbnail uses, so the collage matches it.
    val coverSongs = remember(currentPlaylist?.songIds, songsInPlaylist) {
        currentPlaylist?.songIds.orEmpty().take(4)
            .mapNotNull { id -> songsInPlaylist.firstOrNull { it.id == id } }
            .toImmutableList()
    }

    Scaffold(
        modifier = Modifier
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            // TwoRowsTopAppBar styled like LargeFlexibleTopAppBar; it tells the title which row
            // it is in, so the cover only shows above the expanded title.
            TwoRowsTopAppBar(
                title = { expanded ->
                    Column(if (expanded) Modifier.fillMaxWidth() else Modifier) {
                        if (expanded && hasRoomForCover && currentPlaylist != null) {
                            PlaylistCover(
                                playlist = currentPlaylist,
                                playlistSongs = coverSongs,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .padding(bottom = 16.dp),
                                size = 168.dp
                            )
                        }
                        AutoScrollingText(
                            modifier = if (expanded) {
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp)
                            } else {
                                Modifier.padding(start = 8.dp)
                            },
                            text = currentPlaylist?.name ?: fallbackPlaylistName,
                            style = if (expanded) {
                                MaterialTheme.typography.displaySmall.copy(fontFamily = RoundedSans)
                            } else {
                                LocalTextStyle.current.copy(fontFamily = RoundedSans)
                            },
                            textAlign = if (expanded) TextAlign.Center else null,
                            gradientEdgeColor = MaterialTheme.colorScheme.surface
                        )
                    }
                },
                collapsedHeight = TopAppBarDefaults.LargeAppBarCollapsedHeight,
                expandedHeight = TopAppBarDefaults.LargeFlexibleAppBarWithSubtitleExpandedHeight,
                colors = TopAppBarDefaults.topAppBarColors(
                    scrolledContainerColor = Color.Transparent,
                    containerColor = Color.Transparent
                ),
                subtitle = { expanded ->
                    Text(
                        modifier = if (expanded) {
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                                .paddingFromBaseline(bottom = 28.dp)
                        } else {
                            Modifier.padding(start = 8.dp)
                        },
                        text = stringResource(
                            R.string.presentation_batch_f_status_bullet_step,
                            formatSongCount(songsInPlaylist.size),
                            formatTotalDuration(songsInPlaylist)
                        ),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = RoundedSans),
                        textAlign = if (expanded) TextAlign.Center else null,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(
                        modifier = Modifier.padding(start = 10.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        onClick = { if (selection.isActive) selection.clear() else onBackClick() }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.auth_cd_back))
                    }
                },
                actions = {
                    IconButton(
                        enabled = !isSelectionMode,
                        onClick = {
                            playerViewModel.showSortingSheet() 
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = sortSongsLabel
                        )
                    }
                    if (!isFolderPlaylist) {
                        FilledTonalIconButton(
                            enabled = !isSelectionMode,
                            modifier = Modifier.padding(end = 10.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            onClick = { showPlaylistOptionsSheet = true }
                        ) { Icon(Icons.Filled.MoreVert, moreOptionsLabel) }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        if (uiState.isLoading && currentPlaylist == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding()), Alignment.Center
            ) { ContainedLoadingIndicator() }
        } else if (uiState.playlistNotFound) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding()), Alignment.Center
            ) { Text(stringResource(id = R.string.playlist_not_found)) }
        } else if (currentPlaylist == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding()), Alignment.Center
            ) { ContainedLoadingIndicator() }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
            ) {
                val actionButtonsHeight = 42.dp
                val playbackControlBottomPadding = if (isFolderPlaylist) 8.dp else 6.dp
                val playlistSongIds = remember(localReorderableSongs) {
                    localReorderableSongs.mapTo(HashSet()) { it.id }
                }
                val playlistPlayState by remember(playlistSongIds, playbackHighlightState) {
                    derivedStateOf {
                        val highlight = playbackHighlightState.value
                        val playingSongId = highlight.currentSongId
                        when {
                            playingSongId == null || playingSongId !in playlistSongIds -> HeroPlayState.Idle
                            highlight.isPlaying -> HeroPlayState.Playing
                            else -> HeroPlayState.Paused
                        }
                    }
                }
                val playlistMenuActions = rememberCollectionPlayMenuActions(
                    onPlayNext = {
                        if (localReorderableSongs.isNotEmpty()) playerViewModel.addSelectedAsNext(localReorderableSongs)
                    },
                    onAddToQueue = {
                        if (localReorderableSongs.isNotEmpty()) playerViewModel.addSelectedToQueue(localReorderableSongs)
                    },
                    onStartRadio = { startCollectionRadio(localReorderableSongs, currentPlaylist.name) },
                    onAddToPlaylist = { showCollectionPlaylistSheet = true }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(62.dp)
                        .padding(horizontal = 20.dp)
                        .padding(bottom = playbackControlBottomPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val playbackEnabled = !isSelectionMode && localReorderableSongs.isNotEmpty()
                    CollectionShuffleButton(
                        onClick = {
                            if (localReorderableSongs.isNotEmpty()) {
                                playerViewModel.playSongsShuffled(
                                    songsToPlay = localReorderableSongs,
                                    queueName = currentPlaylist.name,
                                    playlistId = currentPlaylist.id,
                                    startAtZero = true,
                                )
                            }
                        },
                        enabled = playbackEnabled,
                        modifier = Modifier
                            .width(76.dp)
                            .fillMaxHeight()
                    )
                    CollectionPlaySplitButton(
                        playState = playlistPlayState,
                        onPlay = {
                            if (playlistPlayState != HeroPlayState.Idle) {
                                playerViewModel.playPause()
                            } else if (localReorderableSongs.isNotEmpty()) {
                                playerViewModel.playSongs(
                                    localReorderableSongs,
                                    localReorderableSongs.first(),
                                    currentPlaylist.name,
                                    currentPlaylist.id,
                                )
                                if (playerViewModel.stablePlayerState.value.isShuffleEnabled) playerViewModel.toggleShuffle()
                            }
                        },
                        menuActions = playlistMenuActions,
                        enabled = playbackEnabled,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Editing actions step aside while searching: reordering a filtered subset is
                // ambiguous, and the results need the room.
                AnimatedVisibility(
                    visible = isEditablePlaylist && !isSearchVisible,
                    enter = expandVertically(searchMotion.defaultSpatialSpec()) + fadeIn(searchMotion.defaultEffectsSpec()),
                    exit = shrinkVertically(searchMotion.defaultSpatialSpec()) + fadeOut(searchMotion.fastEffectsSpec())
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, bottom = 8.dp, top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val reorderCornerRadius by animateDpAsState(
                            targetValue = if (isReorderModeEnabled) 24.dp else 12.dp,
                            label = "reorderCornerRadius"
                        )
                        val reorderButtonColor by animateColorAsState(
                            targetValue = if (isReorderModeEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            label = "reorderButtonColor"
                        )
                        val reorderIconColor by animateColorAsState(
                            targetValue = if (isReorderModeEnabled) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface,
                            label = "reorderIconColor"
                        )

                        val removeCornerRadius by animateDpAsState(
                            targetValue = if (isRemoveModeEnabled) 24.dp else 12.dp,
                            label = "removeCornerRadius"
                        )
                        val removeButtonColor by animateColorAsState(
                            targetValue = if (isRemoveModeEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            label = "removeButtonColor"
                        )
                        val removeIconColor by animateColorAsState(
                            targetValue = if (isRemoveModeEnabled) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface,
                            label = "removeIconColor"
                        )

                        Button(
                            enabled = !isSelectionMode,
                            onClick = { showAddSongsSheet = true },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            ),
                            modifier = Modifier
                                .height(actionButtonsHeight)
                                .animateContentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = addSongsCd,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                modifier = Modifier.padding(end = 4.dp),
                                text = addLabel,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        val chipScrollState = rememberScrollState()
                        val showStartFade by remember {
                            derivedStateOf { chipScrollState.value > 0 }
                        }
                        val showEndFade by remember {
                            derivedStateOf { chipScrollState.value < chipScrollState.maxValue }
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    val gradientWidth = 8.dp.toPx()

                                    if (showStartFade) {
                                        drawRect(
                                            brush = Brush.horizontalGradient(
                                                colors = listOf(Color.Transparent, Color.Black),
                                                endX = gradientWidth
                                            ),
                                            blendMode = BlendMode.DstIn
                                        )
                                    }

                                    if (showEndFade) {
                                        drawRect(
                                            brush = Brush.horizontalGradient(
                                                colors = listOf(Color.Black, Color.Transparent),
                                                startX = this.size.width - gradientWidth
                                            ),
                                            blendMode = BlendMode.DstIn
                                        )
                                    }
                                }
                        ) {
                            val containerWidthPx = constraints.maxWidth

                            Layout(
                                modifier = Modifier.horizontalScroll(chipScrollState),
                                content = {
                                    Button(
                                        enabled = !isSelectionMode,
                                        onClick = { isRemoveModeEnabled = !isRemoveModeEnabled },
                                        shape = RoundedCornerShape(removeCornerRadius),
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = removeButtonColor,
                                            contentColor = removeIconColor
                                        ),
                                        modifier = Modifier
                                            .height(actionButtonsHeight)
                                            .animateContentSize()
                                            .clip(RoundedCornerShape(removeCornerRadius))
                                    ) {
                                        Icon(
                                            modifier = Modifier.size(18.dp),
                                            imageVector = Icons.Default.RemoveCircleOutline,
                                            contentDescription = removeSongsCd,
                                            tint = removeIconColor
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            modifier = Modifier.padding(end = 4.dp),
                                            text = removeLabel,
                                            color = removeIconColor,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }

                                    Button(
                                        enabled = !isSelectionMode,
                                        onClick = { isReorderModeEnabled = !isReorderModeEnabled },
                                        shape = RoundedCornerShape(reorderCornerRadius),
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = reorderButtonColor,
                                            contentColor = reorderIconColor
                                        ),
                                        modifier = Modifier
                                            .height(actionButtonsHeight)
                                            .animateContentSize()
                                            .clip(RoundedCornerShape(reorderCornerRadius))
                                    ) {
                                        Icon(
                                            modifier = Modifier.size(22.dp),
                                            painter = painterResource(R.drawable.drag_order_icon),
                                            contentDescription = reorderSongsCd,
                                            tint = reorderIconColor
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            modifier = Modifier.padding(end = 4.dp),
                                            text = reorderLabel,
                                            color = reorderIconColor,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            ) { measurables, childConstraints ->
                                val spacingPx = 8.dp.roundToPx()
                                val totalSpacing = spacingPx * (measurables.size - 1)

                                // Ask for the natural width without measuring, so we can tell
                                // whether the translated labels still fit side by side.
                                val totalNaturalWidth = measurables.sumOf { measurable ->
                                    measurable.maxIntrinsicWidth(Constraints.Infinity)
                                } + totalSpacing

                                val fits = totalNaturalWidth <= containerWidthPx && containerWidthPx > 0

                                val placeables = if (fits) {
                                    val availableSpace = containerWidthPx - totalSpacing
                                    val equalWidth = (availableSpace / measurables.size).coerceAtLeast(0)
                                    measurables.map { measurable ->
                                        measurable.measure(
                                            childConstraints.copy(
                                                minWidth = equalWidth,
                                                maxWidth = equalWidth
                                            )
                                        )
                                    }
                                } else {
                                    measurables.map { measurable ->
                                        measurable.measure(
                                            childConstraints.copy(
                                                minWidth = 0,
                                                maxWidth = Constraints.Infinity
                                            )
                                        )
                                    }
                                }

                                val layoutWidth = if (fits) containerWidthPx else totalNaturalWidth
                                val height = placeables.maxOfOrNull { it.height } ?: 0

                                layout(layoutWidth, height) {
                                    var xPosition = 0
                                    placeables.forEach { placeable ->
                                        placeable.placeRelative(x = xPosition, y = 0)
                                        xPosition += placeable.width + spacingPx
                                    }
                                }
                            }
                        }
                    }
                }

                if (localReorderableSongs.isEmpty()) {
                    Box(Modifier
                        .fillMaxSize()
                        .weight(1f), Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.MusicOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Text(playlistEmptyTitle, style = MaterialTheme.typography.titleMedium)
                            val emptyMessage = when {
                                isFolderPlaylist -> playlistEmptyFolder
                                isSmartPlaylist -> stringResource(R.string.presentation_batch_b_playlist_empty_smart_body)
                                else -> playlistEmptyAddHint
                            }
                            Text(emptyMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(
                                    AbsoluteSmoothCornerShape(
                                        cornerRadiusTR = 32.dp,
                                        smoothnessAsPercentTR = 60,
                                        cornerRadiusTL = 32.dp,
                                        smoothnessAsPercentTL = 60,
                                    )
                                )
                                .background(color = MaterialTheme.colorScheme.surfaceContainerHigh),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = run {
                                val scrollbarEnd = animatedScrollbarInset(
                                    LocalShowScrollbar.current && (listState.canScrollForward || listState.canScrollBackward),
                                    24.dp,
                                    0.dp
                                )
                                DeferredBottomPaddingValues(
                                    top = 12.dp,
                                    end = scrollbarEnd,
                                    bottom = {
                                        when {
                                            isSelectionMode -> listBottomPadding + DetailSongSelectionControlsHeight
                                            showSearchControl -> searchControlBottomPadding() + ExpandingSearchFabSize + 16.dp
                                            else -> listBottomPadding
                                        }
                                    }
                                )
                            }
                        ) {
                            if (isFiltering && displayedEntries.isEmpty()) {
                                item(key = "playlist_search_no_results", contentType = "search_empty") {
                                    PlaylistSearchNoResults(
                                        query = searchQuery.trim(),
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = searchMotion.defaultEffectsSpec(),
                                            placementSpec = searchMotion.defaultSpatialSpec(),
                                            fadeOutSpec = searchMotion.fastEffectsSpec(),
                                        )
                                    )
                                }
                            }
                            items(
                                displayedEntries,
                                key = { it.index },
                                contentType = { "playlist_song" }) { entry ->
                                val song = entry.value
                                val selectionKey = entry.index to song.id
                                val playbackUiState by remember(song.id, playbackHighlightState) {
                                    derivedStateOf {
                                        val state = playbackHighlightState.value
                                        val isCurrent = state.currentSongId == song.id
                                        LibrarySongPlaybackUiState(
                                            isCurrentSong = isCurrent,
                                            isPlaying = isCurrent && state.isPlaying
                                        )
                                    }
                                }
                                ReorderableItem(
                                    state = reorderableState,
                                    key = entry.index,
                                    // Drag indices refer to the full list, never to search results.
                                    enabled = !isFiltering,
                                ) { isDragging ->
                                    val scaleState = animateFloatAsState(
                                        if (isDragging) 1.05f else 1f,
                                        label = "scale"
                                    )

                                    SwipeToQueueBox(
                                        // Swipes would fight reordering and removal.
                                        onSwipe = swipeToQueue
                                            ?.takeUnless { isSelectionMode || isReorderModeEnabled || isRemoveModeEnabled }
                                            ?.let { { it(song) } },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { rowModifier ->
                                        QueuePlaylistSongItem(
                                            modifier = rowModifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 0.dp)
                                                .graphicsLayer {
                                                    val s = scaleState.value
                                                    scaleX = s
                                                    scaleY = s
                                                },
                                            onClick = {
                                                if (isSelectionMode) {
                                                    selection.toggle(selectionKey)
                                                } else {
                                                    playerViewModel.onSongListTapPlaySongs(
                                                        localReorderableSongs,
                                                        song,
                                                        currentPlaylist.name,
                                                        currentPlaylist.id
                                                    )
                                                }
                                            },
                                            onLongClick = if (!isReorderModeEnabled && !isRemoveModeEnabled) {
                                                { selection.toggle(selectionKey) }
                                            } else null,
                                            song = song,
                                            isCurrentSong = playbackUiState.isCurrentSong,
                                            isPlaying = playbackUiState.isPlaying,
                                            isDragging = isDragging,
                                            onRemoveClick = {
                                                if (isEditablePlaylist) {
                                                    currentPlaylist.let {
                                                        playlistViewModel.removeSongFromPlaylist(it.id, song.id)
                                                    }
                                                }
                                            },
                                            isFromPlaylist = true,
                                            selectionChecked = if (isSelectionMode) selectionKey in selection.keys else null,
                                            isReorderModeEnabled = isReorderModeEnabled,
                                            isDragHandleVisible = isReorderModeEnabled && isEditablePlaylist,
                                            isRemoveButtonVisible = isRemoveModeEnabled && isEditablePlaylist,
                                            onMoreOptionsClick = stableOnMoreOptionsClick,
                                            dragHandle = {
                                                IconButton(
                                                    onClick = {},
                                                    modifier = Modifier
                                                        .draggableHandle(
                                                            onDragStarted = {
                                                                performAppCompatHapticFeedback(
                                                                    view,
                                                                    appHapticsConfig,
                                                                    HapticFeedbackConstantsCompat.GESTURE_START
                                                                )
                                                            },
                                                            onDragStopped = {
                                                                performAppCompatHapticFeedback(
                                                                    view,
                                                                    appHapticsConfig,
                                                                    HapticFeedbackConstantsCompat.GESTURE_END
                                                                )
                                                            }
                                                        )
                                                        .size(40.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.DragIndicator,
                                                        contentDescription = reorderSongCd,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        ExpressiveScrollBar(
                            listState = listState,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 14.dp, top = 18.dp)
                                // Ends above the search control, never behind it.
                                .deferredBottomPadding {
                                    when {
                                        isSelectionMode -> selectionBottomPadding + DetailSongSelectionControlsHeight
                                        showSearchControl -> searchControlBottomPadding() + ExpandingSearchFabSize + 12.dp
                                        else -> selectionBottomPadding + if (hasCurrentSong) 4.dp else 0.dp
                                    }
                                }
                        )
                        DetailSongSelectionControls(
                            selection = selection,
                            visibleSongs = { visibleSongs },
                            favoriteSongIds = favoriteIds,
                            playerViewModel = playerViewModel,
                            playlistViewModel = playlistViewModel,
                            currentPlaylistId = currentPlaylist.id,
                            cloudDownloadsViewModel = cloudDownloadsViewModel,
                            bottomBarHeight = bottomBarHeightDp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = selectionBottomPadding)
                        )
                        // Qualified: inside this Box the Column's scoped overload is out of reach.
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showSearchControl,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(horizontal = 16.dp)
                                .offset { IntOffset(0, -searchControlBottomPadding().roundToPx()) },
                            enter = scaleIn(searchMotion.defaultSpatialSpec(), initialScale = 0.4f, transformOrigin = TransformOrigin(1f, 1f)) +
                                fadeIn(searchMotion.defaultEffectsSpec()),
                            exit = scaleOut(searchMotion.defaultSpatialSpec(), targetScale = 0.4f, transformOrigin = TransformOrigin(1f, 1f)) +
                                fadeOut(searchMotion.defaultEffectsSpec())
                        ) {
                            ExpandingSearchFab(
                                expanded = isSearchVisible,
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                onExpand = {
                                    performAppCompatHapticFeedback(view, appHapticsConfig, HapticFeedbackConstantsCompat.CONTEXT_CLICK)
                                    isSearchVisible = true
                                },
                                onCollapse = closeSearch,
                                placeholder = stringResource(R.string.playlist_search_placeholder),
                                searchContentDescription = stringResource(R.string.playlist_search_open_cd),
                                closeContentDescription = stringResource(R.string.playlist_search_close_cd),
                                clearContentDescription = stringResource(R.string.cd_clear_search),
                            )
                        }
                        val playingEntryIndex by remember(displayedEntries, playbackHighlightState) {
                            derivedStateOf {
                                val playingSongId = playbackHighlightState.value.currentSongId
                                if (playingSongId == null) -1 else displayedEntries.indexOfFirst { it.value.id == playingSongId }
                            }
                        }
                        LocateCurrentSongButton(
                            listState = listState,
                            targetIndex = playingEntryIndex,
                            enabled = !isSelectionMode && !isSearchVisible && !isReorderModeEnabled,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                // Centred over the search FAB.
                                .padding(end = 16.dp + (ExpandingSearchFabSize - 40.dp) / 2)
                                .offset {
                                    val bottom = if (showSearchControl) {
                                        searchControlBottomPadding() + ExpandingSearchFabSize + 12.dp
                                    } else {
                                        selectionBottomPadding
                                    }
                                    IntOffset(0, -bottom.roundToPx())
                                }
                        )
                    }
                }
            }
        }
    }

    if (showAddSongsSheet && currentPlaylist != null && isEditablePlaylist) {
        SongPickerBottomSheet(
            initiallySelectedSongIds = currentPlaylist.songIds.toSet(),
            onDismiss = { showAddSongsSheet = false },
            onConfirm = { selectedIds ->
                playlistViewModel.addSongsToPlaylist(currentPlaylist.id, selectedIds.toList())
                showAddSongsSheet = false
            },
            playerViewModel = playerViewModel
        )
    }
    if (showPlaylistOptionsSheet && !isFolderPlaylist) {
        val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)

        ModalBottomSheet(
            onDismissRequest = { showPlaylistOptionsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp,
        ) {
            // Scrolls so Export stays reachable in landscape and at large font scales.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = playlistOptionsTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    currentPlaylist?.name?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                // One segmented group: 4dp apart, only the group's outer corners round.
                // A read-only server playlist can't be deleted; the rows after Delete move up.
                val canDeletePlaylist = !isReadOnlyServerPlaylist
                val deleteSlots = if (canDeletePlaylist) 1 else 0
                val optionCount = (if (cloudSongsInPlaylist.isNotEmpty()) 5 else 4) + deleteSlots
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PlaylistActionItem(
                        icon = painterResource(R.drawable.rounded_edit_24),
                        label = editPlaylistLabel,
                        shape = getSegmentedItemShape(0, optionCount),
                        onClick = {
                            showPlaylistOptionsSheet = false
                            showEditPlaylistDialog = true
                        }
                    )
                    if (canDeletePlaylist) {
                        PlaylistActionItem(
                            icon = painterResource(R.drawable.rounded_delete_24),
                            label = deletePlaylistLabel,
                            shape = getSegmentedItemShape(1, optionCount),
                            onClick = {
                                showPlaylistOptionsSheet = false
                                showDeleteConfirmation = true
                            }
                        )
                    }
                    PlaylistActionItem(
                        icon = painterResource(R.drawable.outline_graph_1_24),
                        label = setDefaultTransitionLabel,
                        shape = getSegmentedItemShape(1 + deleteSlots, optionCount),
                        onClick = {
                            showPlaylistOptionsSheet = false
                            navController.navigateSafely(Screen.EditTransition.createRoute(playlistId))
                        }
                    )
                    PlaylistActionItem(
                        icon = rememberVectorPainter(Icons.Rounded.GraphicEq),
                        label = playlistEqPresetLabel,
                        shape = getSegmentedItemShape(2 + deleteSlots, optionCount),
                        onClick = {
                            showPlaylistOptionsSheet = false
                            showPlaylistEqSheet = true
                        }
                    )
                    if (cloudSongsInPlaylist.isNotEmpty()) {
                        PlaylistActionItem(
                            icon = rememberVectorPainter(Icons.Rounded.CloudDownload),
                            label = downloadPlaylistLabel,
                            shape = getSegmentedItemShape(3 + deleteSlots, optionCount),
                            onClick = {
                                showPlaylistOptionsSheet = false
                                cloudDownloadsViewModel.downloadSelected(cloudSongsInPlaylist)
                                Toast.makeText(
                                    context,
                                    context.resources.getQuantityString(
                                        R.plurals.cloud_download_selected_started,
                                        cloudSongsInPlaylist.size,
                                        cloudSongsInPlaylist.size,
                                    ),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                    }
                    PlaylistActionItem(
                        icon = painterResource(R.drawable.rounded_attach_file_24),
                        label = exportPlaylistLabel,
                        shape = getSegmentedItemShape(optionCount - 1, optionCount),
                        onClick = {
                            showPlaylistOptionsSheet = false
                            val sanitizedName = PlaylistViewModel.sanitizeFileName(
                                currentPlaylist?.name ?: fallbackPlaylistName
                            )
                            m3uExportLauncher.launch("$sanitizedName.m3u")
                        }
                    )
                }
                // Same card as the library's view toggles: tertiary and squarer while on.
                val searchToggleOn = uiState.isPlaylistSearchEnabled
                val searchToggleColor by animateColorAsState(
                    targetValue = if (searchToggleOn) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    label = "playlistSearchToggleColor"
                )
                val searchToggleCorner by animateDpAsState(
                    targetValue = if (searchToggleOn) 18.dp else 50.dp,
                    label = "playlistSearchToggleCorner"
                )
                Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
                    LibrarySheetToggleCard(
                        label = stringResource(R.string.playlist_search_toggle_label),
                        checked = searchToggleOn,
                        boxBackgroundColor = searchToggleColor,
                        boxCornerRadius = searchToggleCorner,
                        onCheckedChange = playlistViewModel::setPlaylistSearchEnabled
                    )
                }
            }
        }
    }
    
    if (showPlaylistEqSheet && !isFolderPlaylist) {
        PlaylistEqSheet(
            playlistId = playlistId,
            playlistName = currentPlaylist?.name,
            onDismiss = { showPlaylistEqSheet = false }
        )
    }

    if (showEditPlaylistDialog && currentPlaylist != null) {
        val initialShapeType = try {
            currentPlaylist.coverShapeType?.let { PlaylistShapeType.valueOf(it) } ?: PlaylistShapeType.Circle
        } catch (e: Exception) {
            PlaylistShapeType.Circle
        }
        
        EditPlaylistDialog(
            visible = showEditPlaylistDialog,
            currentName = currentPlaylist.name,
            currentImageUri = currentPlaylist.coverImageUri,
            currentColor = currentPlaylist.coverColorArgb,
            currentIconName = currentPlaylist.coverIconName,
            currentShapeType = initialShapeType,
            currentShapeDetail1 = currentPlaylist.coverShapeDetail1,
            currentShapeDetail2 = currentPlaylist.coverShapeDetail2,
            currentShapeDetail3 = currentPlaylist.coverShapeDetail3,
            currentShapeDetail4 = currentPlaylist.coverShapeDetail4,
            onDismiss = { showEditPlaylistDialog = false },
            onSave = { name, imageUri, color, icon, scale, panX, panY, shapeType, d1, d2, d3, d4 ->
                playlistViewModel.updatePlaylistParameters(
                    playlistId = currentPlaylist.id,
                    name = name,
                    coverImageUri = imageUri,
                    coverColor = color,
                    coverIcon = icon,
                    cropScale = scale,
                    cropPanX = panX,
                    cropPanY = panY,
                    coverShapeType = shapeType,
                    coverShapeDetail1 = d1,
                    coverShapeDetail2 = d2,
                    coverShapeDetail3 = d3,
                    coverShapeDetail4 = d4
                )
                showEditPlaylistDialog = false
            }
        )
    }
    if (showDeleteConfirmation && currentPlaylist != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text(deletePlaylistConfirmTitle) },
            text = {
                Text(deletePlaylistConfirmBody)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        playlistViewModel.deletePlaylist(currentPlaylist.id)
                        onDeletePlayListClick()
                        showDeleteConfirmation = false
                    }
                ) {
                    Text(stringResource(R.string.delete_action), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }

    if (showSongInfoBottomSheet && selectedSongForInfo != null) {
        val currentSong = selectedSongForInfo
        val isFavorite = remember(currentSong?.id, favoriteIds) {
            derivedStateOf {
                currentSong?.let {
                    favoriteIds.contains(
                        it.id
                    )
                }
            }
        }.value ?: false

        if (currentSong != null) {
            SongInfoBottomSheet(
                song = currentSong,
                isFavorite = isFavorite,
                onToggleFavorite = {
                    playerViewModel.toggleFavoriteSpecificSong(currentSong)
                },
                onDismiss = { showSongInfoBottomSheet = false },
                onPlaySong = {
                    playerViewModel.showAndPlaySong(currentSong)
                    showSongInfoBottomSheet = false
                },
                onAddToQueue = {
                    playerViewModel.addSongToQueue(currentSong)
                    showSongInfoBottomSheet = false
                    playerViewModel.sendToast(toastAddedToQueue)
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(currentSong)
                    showSongInfoBottomSheet = false
                    playerViewModel.sendToast(toastPlayingNext)
                },
                onAddToPlayList = {
                    showPlaylistBottomSheet = true;
                },
                onDeleteFromDevice = playerViewModel::deleteFromDevice,
                onNavigateToAlbum = {
                    navController.navigateSafelyReplacing(
                        route = Screen.AlbumDetail.createRoute(currentSong.albumId),
                        patternToPop = Screen.AlbumDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtist = {
                    navController.navigateSafelyReplacing(
                        route = Screen.ArtistDetail.createRoute(currentSong.artistId),
                        patternToPop = Screen.ArtistDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtistById = { artistId ->
                    navController.navigateSafelyReplacing(
                        route = Screen.ArtistDetail.createRoute(artistId),
                        patternToPop = Screen.ArtistDetail.route
                    )
                    showSongInfoBottomSheet = false
                },
                onNavigateToGenre = {
                    currentSong.genre?.let {
                        navController.navigateSafelyReplacing(
                            route = Screen.GenreDetail.createRoute(java.net.URLEncoder.encode(it, "UTF-8")),
                            patternToPop = Screen.GenreDetail.route
                        )
                    }
                    showSongInfoBottomSheet = false
                },
                onEditSong = { newTitle, newArtist, newAlbum, newAlbumArtist, newComposer, newGenre, newLyrics, newTrackNumber, newDiscNumber, replayGainTrackGainDb, replayGainAlbumGainDb, coverArtUpdate, customMetadataChanges ->
                    playerViewModel.editSongMetadata(
                        currentSong,
                        newTitle,
                        newArtist,
                        newAlbum,
                        newAlbumArtist,
                        newComposer,
                        newGenre,
                        newLyrics,
                        newTrackNumber,
                        newDiscNumber,
                        replayGainTrackGainDb,
                        replayGainAlbumGainDb,
                        coverArtUpdate,
                        customMetadataChanges
                    )
                },
                removeFromListTrigger = {
                    playlistViewModel.removeSongFromPlaylist(playlistId, currentSong.id)
                }
            )
            if (showPlaylistBottomSheet) {
                val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

                PlaylistBottomSheet(
                    playlistUiState = playlistUiState,
                    songs = persistentListOf(currentSong),
                    onDismiss = {
                        showPlaylistBottomSheet = false
                    },
                    currentPlaylistId = playlistId,
                    bottomBarHeight = bottomBarHeightDp,
                    playerViewModel = playerViewModel,
                )
            }
        }
    }

    if (showCollectionPlaylistSheet && songsInPlaylist.isNotEmpty()) {
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = remember(songsInPlaylist) { songsInPlaylist.toImmutableList() },
            onDismiss = { showCollectionPlaylistSheet = false },
            currentPlaylistId = playlistId,
            bottomBarHeight = bottomBarHeightDp,
            playerViewModel = playerViewModel,
        )
    }

    val isSortSheetVisible by playerViewModel.isSortingSheetVisible.collectAsStateWithLifecycle()

    if (isSortSheetVisible) {
        val isManualMode = uiState.playlistSongsOrderMode is PlaylistSongsOrderMode.Manual
        val rawOption = uiState.currentPlaylistSongsSortOption
        val currentSortOption = if (isManualMode) {
            SortOption.SongDefaultOrder
        } else if (currentPlaylist != null) {
            rawOption
        } else {
            SortOption.SongTitleAZ
        }

        val songSortOptions = persistentListOf(
            SortOption.SongDefaultOrder,
            SortOption.SongTitleAZ,
            SortOption.SongTitleZA,
            SortOption.SongArtist,
            SortOption.SongArtistDesc,
            SortOption.SongAlbum,
            SortOption.SongAlbumDesc,
            SortOption.SongDateAdded,
            SortOption.SongDateAddedAsc,
            SortOption.SongDateModified,
            SortOption.SongDateModifiedAsc,
            SortOption.SongDuration,
            SortOption.SongDurationAsc
        )

        LibrarySortBottomSheet(
            title = sortSheetTitle,
            options = songSortOptions,
            selectedOption = currentSortOption,
            onDismiss = { playerViewModel.hideSortingSheet() },
            onOptionSelected = { option ->
                 playlistViewModel.sortPlaylistSongs(option)
                 playerViewModel.hideSortingSheet()
                 scope.launch {
                     kotlinx.coroutines.delay(100)
                     listState.animateScrollToItem(0)
                 }
            },
            onDirectionToggle = { option ->
                playlistViewModel.sortPlaylistSongs(option)
                scope.launch {
                    kotlinx.coroutines.delay(100)
                    listState.animateScrollToItem(0)
                }
            },
            showViewToggle = false 
        )
    }
}


@Composable
private fun PlaylistActionItem(
    icon: Painter,
    label: String,
    shape: Shape,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RenamePlaylistDialog(currentName: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var newName by remember { mutableStateOf(TextFieldValue(currentName)) }
    val renameTitle = stringResource(R.string.presentation_batch_b_rename_playlist_dialog_title)
    val newNameLabel = stringResource(R.string.presentation_batch_b_new_name)
    val renameAction = stringResource(R.string.action_rename)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(renameTitle) },
        text = {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text(newNameLabel) },
                shape = CircleShape,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { if (newName.text.isNotBlank()) onRename(newName.text) },
                enabled = newName.text.isNotBlank() && newName.text != currentName
            ) { Text(renameAction, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    )
}

/** Gap between the search control and the space it sits on: the mini player or the keyboard. */
private val SearchControlGap = 8.dp

/**
 * Content padding whose bottom is read at measure time (lazy lists read their padding while
 * measuring), so an inset that moves every frame relayouts the list instead of recomposing it.
 */
@Stable
private class DeferredBottomPaddingValues(
    private val top: Dp,
    private val end: Dp,
    private val bottom: () -> Dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        if (layoutDirection == LayoutDirection.Ltr) 0.dp else end
    override fun calculateTopPadding(): Dp = top
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        if (layoutDirection == LayoutDirection.Ltr) end else 0.dp
    override fun calculateBottomPadding(): Dp = bottom().coerceAtLeast(0.dp)
}

/** Bottom padding read in the layout phase, for insets that change every frame. */
private fun Modifier.deferredBottomPadding(bottom: () -> Dp): Modifier = layout { measurable, constraints ->
    val bottomPx = bottom().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.offset(vertical = -bottomPx))
    layout(placeable.width, constraints.constrainHeight(placeable.height + bottomPx)) {
        placeable.place(0, 0)
    }
}

@Composable
private fun PlaylistSearchNoResults(query: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.SearchOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            text = stringResource(R.string.playlist_search_no_results, query),
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = RoundedSans),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}
