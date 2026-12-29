package com.pixel.player.presentation.screens

import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.SwipeToQueueBox
import com.pixel.player.presentation.components.horizontalEdgeFades
import com.pixel.player.presentation.components.rememberSwipeToQueue
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.navigateSafelyReplacing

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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.pixel.player.data.playlist.PlaylistSongSearch
import com.pixel.player.presentation.components.ExpandingSearchFab
import com.pixel.player.presentation.components.ExpandingSearchFabSize
import com.pixel.player.presentation.components.LibrarySheetToggleCard
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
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
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.AutoScrollingText
import com.pixel.player.presentation.components.DetailSongSelectionControls
import com.pixel.player.presentation.components.DetailSongSelectionControlsHeight
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.LocalNavBarLayout
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.CloudDownloadToasts
import com.pixel.player.presentation.components.DeferredPaddingValues
import com.pixel.player.presentation.components.DelayedLoadingIndicator
import com.pixel.player.presentation.components.SegmentedActionGroup
import com.pixel.player.presentation.components.SegmentedActionItem
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.HeroPlayState
import com.pixel.player.presentation.components.expressive.CollectionPlayActions
import com.pixel.player.presentation.components.expressive.LocateCurrentSongButton
import com.pixel.player.presentation.components.expressive.rememberCollectionPlayMenuActions
import com.pixel.player.presentation.components.expressive.rememberCollectionRadioStarter
import com.pixel.player.presentation.components.PlaylistCover
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.components.QueuePlaylistSongItem
import com.pixel.player.presentation.components.QueueRowGap
import com.pixel.player.presentation.components.SongPickerBottomSheet
import com.pixel.player.presentation.components.ExpressiveBackButton
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.rememberScrollbarInset
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.SongInfoBottomSheet
import com.pixel.player.presentation.components.subcomps.TightWrapText
import com.pixel.player.presentation.components.resolveNavBarOccupiedHeight
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.selection.DetailSongSelection
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.presentation.viewmodel.PlaylistViewModel.Companion.FOLDER_PLAYLIST_PREFIX
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.presentation.viewmodel.PlaylistSongsOrderMode
import com.pixel.player.utils.formatSongCount
import com.pixel.player.utils.formatTotalDuration
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.pixel.player.presentation.components.LibrarySortBottomSheet
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.PlaylistShapeType
import com.pixel.player.data.model.isSmartPlaylist
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.components.rememberSheetCloser
import com.pixel.player.presentation.components.PlaylistEqSheet
import com.pixel.player.presentation.components.HomePinActionItem
import com.pixel.player.presentation.components.homePinOfPlaylist
import com.pixel.player.presentation.components.scoped.QueueReorderEffect
import com.pixel.player.presentation.components.scoped.QueueRowsState
import com.pixel.player.presentation.components.scoped.QueueWindow
import com.pixel.player.presentation.utils.rememberAcrossRecreation
import com.pixel.player.presentation.utils.rememberPickerLauncher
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
    // Selects rows by their list key, which tells the copies of a repeated song apart.
    val selection = rememberAcrossRecreation("selection_$playlistId") { DetailSongSelection<Long>() }
    val isSelectionMode = selection.isActive
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = isSelectionMode,
        onBack = selection::clear
    )
    CloudDownloadToasts(cloudDownloadsViewModel)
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
    // A new server playlist gets another id once the server has it; the route keeps the first one.
    val shownPlaylistId = currentPlaylist?.id ?: playlistId
    val isFolderPlaylist = shownPlaylistId.startsWith(FOLDER_PLAYLIST_PREFIX)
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
    var showEditPlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    val m3uExportLauncher = rememberPickerLauncher(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        uri?.let {
            currentPlaylist?.let { playlist ->
                playlistViewModel.exportM3u(playlist, it)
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
    val useNavigationRail = currentWindowAdaptiveInfoV2().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(LocalNavBarLayout.current, systemNavBarInset, useNavigationRail)
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    // "Add to playlist" from the play split button: the whole playlist, not one song.
    var showCollectionPlaylistSheet by remember { mutableStateOf(false) }
    val startCollectionRadio = rememberCollectionRadioStarter(playerViewModel)
    // Gives every copy of a song a key that survives reordering, removals and synced changes. The
    // rows themselves are read next to the list only: a drag changes them at every row it passes.
    val rowsState = rememberAcrossRecreation("rows_$playlistId") { QueueRowsState() }
    val rowsWindow = remember(songsInPlaylist) { QueueWindow(songsInPlaylist, queueOffset = 0, playingRow = -1) }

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
    LaunchedEffect(songsInPlaylist.isEmpty()) {
        if (songsInPlaylist.isEmpty()) selection.clear()
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current

    val reorderableState = rememberReorderableLazyListState(
        lazyListState = listState,
        onMove = { from, to -> rowsState.move(from.index, from.key, to.index, to.key) }
    )
    // Whoever waited for the answer to a move is gone if the activity was recreated meanwhile.
    LaunchedEffect(rowsState) { rowsState.onMoveAnswered(isMoved = true) }
    QueueReorderEffect(rowsState, reorderableState.isAnyItemDragging) { from, to ->
        val shownSongIds = songsInPlaylist.mapTo(ArrayList(songsInPlaylist.size)) { it.id }
        shownSongIds.add(to, shownSongIds.removeAt(from))
        playlistViewModel.reorderSongsInPlaylist(shownPlaylistId, shownSongIds).await()
    }

    // Row keys follow their songs, and the list would scroll along with its first row.
    var isSortPending by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.playlistSongsOrderMode) {
        if (!isSortPending) return@LaunchedEffect
        isSortPending = false
        listState.requestScrollToItem(0)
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
    val hasSongs = songsInPlaylist.isNotEmpty()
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
        val songsById = songsInPlaylist.associateBy { it.id }
        currentPlaylist?.songIds.orEmpty().asSequence()
            .mapNotNull(songsById::get)
            .take(4)
            .toImmutableList()
    }
    // Smart playlists are filled from the library, and a folder has no songs of its own to miss.
    val unavailableSongCount = when {
        currentPlaylist == null || isFolderPlaylist || isSmartPlaylist -> 0
        else -> currentPlaylist.songIds.size - songsInPlaylist.size
    }
    var showRemoveUnavailableDialog by remember { mutableStateOf(false) }
    // A server playlist is a copy of the server's, which would bring them back.
    val onRemoveUnavailable: (() -> Unit)? = remember(isEditablePlaylist, shownPlaylistId) {
        val isServerPlaylist = shownPlaylistId.startsWith(NavidromePlaylistWriteBack.APP_PLAYLIST_PREFIX) ||
            shownPlaylistId.startsWith(JellyfinPlaylistWriteBack.APP_PLAYLIST_PREFIX)
        if (isEditablePlaylist && !isServerPlaylist) ({ showRemoveUnavailableDialog = true }) else null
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
                            // Blank while it loads: a general name would look like the playlist's.
                            text = currentPlaylist?.name ?: if (uiState.playlistNotFound) fallbackPlaylistName else "",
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
                        text = if (currentPlaylist == null) {
                            ""
                        } else {
                            stringResource(
                                R.string.presentation_batch_f_status_bullet_step,
                                formatSongCount(songsInPlaylist.size),
                                formatTotalDuration(songsInPlaylist)
                            )
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = RoundedSans),
                        textAlign = if (expanded) TextAlign.Center else null,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                navigationIcon = {
                    ExpressiveBackButton(
                        onClick = { if (selection.isActive) selection.clear() else onBackClick() },
                        modifier = Modifier.padding(start = 12.dp)
                    )
                },
                actions = {
                    IconButton(
                        enabled = !isSelectionMode && currentPlaylist != null,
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
                            enabled = !isSelectionMode && currentPlaylist != null,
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
        // The top bar changes its height with every scrolled frame.
        val belowTopBar = remember(innerPadding) {
            DeferredPaddingValues(top = innerPadding::calculateTopPadding)
        }
        if (uiState.playlistNotFound) {
            Box(Modifier.fillMaxSize().padding(belowTopBar), Alignment.Center) {
                Text(stringResource(id = R.string.playlist_not_found))
            }
        } else if (currentPlaylist == null) {
            Box(Modifier.fillMaxSize().padding(belowTopBar), Alignment.Center) { DelayedLoadingIndicator() }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(belowTopBar)
            ) {
                val actionButtonsHeight = 42.dp
                val playbackControlBottomPadding = if (isFolderPlaylist) 8.dp else 6.dp
                val playlistSongIds = remember(songsInPlaylist) {
                    songsInPlaylist.mapTo(HashSet()) { it.id }
                }
                val playlistPlayState by remember(playlistSongIds, playbackHighlightState) {
                    derivedStateOf {
                        val highlight = playbackHighlightState.value
                        val playingSongId = highlight.currentSongId
                        when {
                            playingSongId == null || playingSongId !in playlistSongIds -> HeroPlayState.Idle
                            highlight.showPauseButton -> HeroPlayState.Playing
                            else -> HeroPlayState.Paused
                        }
                    }
                }
                val playlistMenuActions = rememberCollectionPlayMenuActions(
                    onPlayNext = {
                        if (songsInPlaylist.isNotEmpty()) playerViewModel.addSelectedAsNext(songsInPlaylist)
                    },
                    onAddToQueue = {
                        if (songsInPlaylist.isNotEmpty()) playerViewModel.addSelectedToQueue(songsInPlaylist)
                    },
                    onPlayLast = {
                        if (songsInPlaylist.isNotEmpty()) playerViewModel.addSelectedLast(songsInPlaylist)
                    },
                    onStartRadio = { startCollectionRadio(songsInPlaylist, currentPlaylist.name) },
                    onAddToPlaylist = { showCollectionPlaylistSheet = true }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(62.dp)
                        .padding(LocalScreenSideMargins.current)
                        .padding(horizontal = 20.dp)
                        .padding(bottom = playbackControlBottomPadding),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val playbackEnabled = !isSelectionMode && songsInPlaylist.isNotEmpty()
                    CollectionPlayActions(
                        onShuffle = {
                            if (songsInPlaylist.isNotEmpty()) {
                                playerViewModel.playSongsShuffled(
                                    songsToPlay = songsInPlaylist,
                                    queueName = currentPlaylist.name,
                                    playlistId = currentPlaylist.id,
                                    startAtZero = true,
                                )
                            }
                        },
                        playState = playlistPlayState,
                        onPlay = {
                            if (playlistPlayState != HeroPlayState.Idle) {
                                playerViewModel.playPause()
                            } else if (songsInPlaylist.isNotEmpty()) {
                                playerViewModel.playSongs(
                                    songsInPlaylist,
                                    songsInPlaylist.first(),
                                    currentPlaylist.name,
                                    currentPlaylist.id,
                                    startUnshuffled = true,
                                )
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
                            .padding(LocalScreenSideMargins.current)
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
                                .horizontalEdgeFades(8.dp, fadeStart = { showStartFade }, fadeEnd = { showEndFade })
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

                if (songsInPlaylist.isEmpty()) {
                    Box(Modifier
                        .fillMaxSize()
                        .weight(1f), Alignment.Center) {
                        Column(
                            modifier = Modifier.padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Filled.MusicOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Text(playlistEmptyTitle, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                            val emptyMessage = when {
                                isFolderPlaylist -> playlistEmptyFolder
                                isSmartPlaylist -> stringResource(R.string.presentation_batch_b_playlist_empty_smart_body)
                                else -> playlistEmptyAddHint
                            }
                            Text(
                                emptyMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (unavailableSongCount > 0) {
                                Spacer(Modifier.height(16.dp))
                                UnavailableSongsRow(unavailableSongCount, onRemoveUnavailable)
                            }
                        }
                    }
                } else PlaylistRowsScope {
                    val rows = rowsState.rows(rowsWindow)
                    // The rows the search found, or null while every row is shown.
                    val foundRows = remember(rows, searchHaystacks, searchQuery, isFiltering) {
                        if (!isFiltering) return@remember null
                        PlaylistSongSearch.filter(List(rows.size) { it }, searchQuery) { row ->
                            val song = rows.songAt(row)
                            searchHaystacks[song.id] ?: PlaylistSongSearch.haystackOf(song)
                        }
                    }
                    val shownRowCount = foundRows?.size ?: rows.size
                    fun rowAt(position: Int): Int = foundRows?.get(position) ?: position
                    val visibleSongs = remember(rows, foundRows) {
                        lazy(LazyThreadSafetyMode.NONE) {
                            (0 until shownRowCount).associate { rows.keyAt(rowAt(it)) to rows.songAt(rowAt(it)) }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                                .background(color = MaterialTheme.colorScheme.surfaceContainerHigh),
                            verticalArrangement = Arrangement.spacedBy(QueueRowGap),
                            contentPadding = LocalScreenSideMargins.current +
                                rememberScrollbarInset(listState, rowCount = shownRowCount, shown = 24.dp) +
                                DeferredPaddingValues(
                                    top = { 12.dp },
                                    bottom = {
                                        when {
                                            isSelectionMode -> listBottomPadding + DetailSongSelectionControlsHeight
                                            showSearchControl -> searchControlBottomPadding() + ExpandingSearchFabSize + 16.dp
                                            else -> listBottomPadding
                                        }
                                    }
                                )
                        ) {
                            if (isFiltering && shownRowCount == 0) {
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
                                count = shownRowCount,
                                key = { position -> rows.keyAt(rowAt(position)) },
                                contentType = { "playlist_song" }) { position ->
                                val row = rowAt(position)
                                val rowKey = rows.keyAt(row)
                                val song = rows.songAt(row)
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
                                    key = rowKey,
                                    // Drag indices refer to the full list, never to search results.
                                    enabled = !isFiltering,
                                ) { isDragging ->
                                    val scaleState = animateFloatAsState(
                                        if (isDragging) 1.05f else 1f,
                                        label = "scale"
                                    )

                                    SwipeToQueueBox(
                                        onSwipe = swipeToQueue?.let { { it(song) } },
                                        modifier = Modifier.fillMaxWidth(),
                                        // Swipes would fight selecting, reordering and removal.
                                        enabled = !isSelectionMode && !isReorderModeEnabled && !isRemoveModeEnabled
                                    ) { rowModifier ->
                                        QueuePlaylistSongItem(
                                            isFirst = position == 0,
                                            isLast = position == shownRowCount - 1,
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
                                                    selection.toggle(rowKey)
                                                } else {
                                                    playerViewModel.onSongListTapPlaySongs(
                                                        List(rows.size, rows::songAt),
                                                        song,
                                                        currentPlaylist.name,
                                                        currentPlaylist.id,
                                                        startIndex = row
                                                    )
                                                }
                                            },
                                            onLongClick = if (!isReorderModeEnabled && !isRemoveModeEnabled) {
                                                { selection.toggle(rowKey) }
                                            } else null,
                                            song = song,
                                            isCurrentSong = playbackUiState.isCurrentSong,
                                            isPlaying = playbackUiState.isPlaying,
                                            isDragging = isDragging,
                                            onRemoveClick = {
                                                if (isEditablePlaylist) {
                                                    rowsState.expectRemoval(rowKey)
                                                    playlistViewModel.removeSongFromPlaylist(
                                                        currentPlaylist.id,
                                                        song.id,
                                                        copy = (0 until row).count { rows.songAt(it).id == song.id }
                                                    )
                                                }
                                            },
                                            isFromPlaylist = true,
                                            selectionChecked = if (isSelectionMode) rowKey in selection.keys else null,
                                            isReorderModeEnabled = isReorderModeEnabled,
                                            isDragHandleVisible = isReorderModeEnabled && isEditablePlaylist,
                                            isRemoveButtonVisible = isRemoveModeEnabled && isEditablePlaylist,
                                            onMoreOptionsClick = stableOnMoreOptionsClick,
                                            dragHandle = {
                                                IconButton(
                                                    onClick = {},
                                                    modifier = Modifier
                                                        .draggableHandle(
                                                            enabled = rows.canMoveRows,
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
                            // Behind the songs, whose places in the list are their places in the playlist.
                            if (unavailableSongCount > 0 && !isFiltering) {
                                item(key = "unavailable_songs", contentType = "unavailable_songs") {
                                    UnavailableSongsRow(unavailableSongCount, onRemoveUnavailable)
                                }
                            }
                        }

                        ExpressiveScrollBar(
                            listState = listState,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 14.dp, top = 18.dp)
                                // Ends above the search control, never behind it.
                                .padding(
                                    DeferredPaddingValues {
                                        when {
                                            isSelectionMode -> selectionBottomPadding + DetailSongSelectionControlsHeight
                                            showSearchControl -> searchControlBottomPadding() + ExpandingSearchFabSize + 12.dp
                                            else -> selectionBottomPadding + if (hasCurrentSong) 4.dp else 0.dp
                                        }
                                    }
                                )
                        )
                        DetailSongSelectionControls(
                            selection = selection,
                            visibleSongs = { visibleSongs.value },
                            favoriteSongIds = favoriteIds,
                            playerViewModel = playerViewModel,
                            playlistViewModel = playlistViewModel,
                            cloudDownloadsViewModel = cloudDownloadsViewModel,
                            bottomBarHeight = bottomBarHeightDp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(LocalScreenSideMargins.current)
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
                        val playingEntryIndex by remember(rows, foundRows, playbackHighlightState) {
                            derivedStateOf {
                                val playingSongId = playbackHighlightState.value.currentSongId
                                (0 until shownRowCount).firstOrNull { rows.songAt(rowAt(it)).id == playingSongId } ?: -1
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
            onConfirm = { added, removed ->
                playlistViewModel.updateSongsInPlaylist(currentPlaylist.id, added, removed)
            },
            playerViewModel = playerViewModel
        )
    }
    if (showRemoveUnavailableDialog && currentPlaylist != null) {
        AppAlertDialog(
            onDismissRequest = { showRemoveUnavailableDialog = false },
            title = { Text(stringResource(R.string.playlist_unavailable_remove_title)) },
            text = { Text(stringResource(R.string.playlist_unavailable_remove_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val availableIds = songsInPlaylist.mapTo(HashSet()) { it.id }
                        playlistViewModel.updateSongsInPlaylist(
                            currentPlaylist.id,
                            added = emptyList(),
                            removed = currentPlaylist.songIds.filterNotTo(HashSet()) { it in availableIds }
                        )
                        showRemoveUnavailableDialog = false
                    }
                ) { Text(removeLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveUnavailableDialog = false }) {
                    Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }
    if (showPlaylistOptionsSheet && !isFolderPlaylist) {
        val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
        val sheetCloser = rememberSheetCloser(sheetState, onDismiss = { showPlaylistOptionsSheet = false })
        val homePin = remember(currentPlaylist?.id) { currentPlaylist?.id?.let(::homePinOfPlaylist) }

        AppModalBottomSheet(
            onDismissRequest = { showPlaylistOptionsSheet = false },
            sheetState = sheetState
        ) {
            // Scrolls so Delete stays reachable in landscape and at large font scales.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp)
            ) {
                SheetTitle(
                    text = playlistOptionsTitle,
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 4.dp)
                )
                currentPlaylist?.name?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
                SegmentedActionGroup(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
                ) {
                    SegmentedActionItem(
                        icon = painterResource(R.drawable.rounded_edit_24),
                        label = editPlaylistLabel,
                        onClick = { sheetCloser.close { showEditPlaylistDialog = true } }
                    )
                    if (homePin != null) HomePinActionItem(homePin)
                    SegmentedActionItem(
                        icon = painterResource(R.drawable.outline_graph_1_24),
                        label = setDefaultTransitionLabel,
                        onClick = {
                            sheetCloser.close {
                                navController.navigateSafely(Screen.EditTransition.createRoute(shownPlaylistId))
                            }
                        }
                    )
                    SegmentedActionItem(
                        icon = rememberVectorPainter(Icons.Rounded.GraphicEq),
                        label = playlistEqPresetLabel,
                        onClick = { sheetCloser.close { showPlaylistEqSheet = true } }
                    )
                    if (cloudSongsInPlaylist.isNotEmpty()) {
                        SegmentedActionItem(
                            icon = rememberVectorPainter(Icons.Rounded.CloudDownload),
                            label = downloadPlaylistLabel,
                            onClick = {
                                sheetCloser.close { cloudDownloadsViewModel.downloadSelected(cloudSongsInPlaylist) }
                            }
                        )
                    }
                    SegmentedActionItem(
                        icon = painterResource(R.drawable.rounded_attach_file_24),
                        label = exportPlaylistLabel,
                        onClick = {
                            val sanitizedName = PlaylistViewModel.sanitizeFileName(
                                currentPlaylist?.name ?: fallbackPlaylistName
                            )
                            sheetCloser.close { m3uExportLauncher.launch("$sanitizedName.m3u") }
                        }
                    )
                    // The server wouldn't let go of a read-only playlist.
                    if (!isReadOnlyServerPlaylist) {
                        SegmentedActionItem(
                            icon = painterResource(R.drawable.rounded_delete_24),
                            label = deletePlaylistLabel,
                            contentColor = MaterialTheme.colorScheme.error,
                            iconTint = MaterialTheme.colorScheme.error,
                            onClick = { sheetCloser.close { showDeleteConfirmation = true } }
                        )
                    }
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
            playlistId = shownPlaylistId,
            playlistName = currentPlaylist?.name,
            onDismiss = { showPlaylistEqSheet = false }
        )
    }

    if (currentPlaylist != null) {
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
        AppAlertDialog(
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
                            route = Screen.GenreDetail.createRoute(it),
                            patternToPop = Screen.GenreDetail.route
                        )
                    }
                    showSongInfoBottomSheet = false
                },
                onEditSong = { changes ->
                    playerViewModel.editSongMetadata(currentSong, changes)
                },
                removeFromListTrigger = {
                    playlistViewModel.removeSongFromPlaylist(shownPlaylistId, currentSong.id)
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
                isSortPending = option != currentSortOption
                playlistViewModel.sortPlaylistSongs(option)
            },
            onDirectionToggle = { option ->
                isSortPending = option != currentSortOption
                playlistViewModel.sortPlaylistSongs(option)
            },
            showViewToggle = false 
        )
    }
}


/** Not inlined like `Box`, so what [content] reads recomposes it and not the whole screen. */
@Composable
private fun PlaylistRowsScope(content: @Composable () -> Unit) = content()

/** Tells how many songs of the playlist the library doesn't have. [onRemove] is null when they can't be taken out. */
@Composable
private fun UnavailableSongsRow(count: Int, onRemove: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                pluralStringResource(R.plurals.playlist_unavailable_songs, count, count),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                stringResource(R.string.playlist_unavailable_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (onRemove != null) {
            TextButton(onClick = onRemove) {
                Text(stringResource(R.string.cd_remove), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun RenamePlaylistDialog(currentName: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var newName by remember { mutableStateOf(TextFieldValue(currentName)) }
    val renameTitle = stringResource(R.string.presentation_batch_b_rename_playlist_dialog_title)
    val newNameLabel = stringResource(R.string.presentation_batch_b_new_name)
    val renameAction = stringResource(R.string.action_rename)
    AppAlertDialog(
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
