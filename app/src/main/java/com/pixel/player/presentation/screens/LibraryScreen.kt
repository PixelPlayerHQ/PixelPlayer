@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.pixel.player.presentation.screens

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.text.TextAutoSize
import com.pixel.player.ui.theme.chosenTitleFontFace
import com.pixel.player.ui.theme.withTitleFont

import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.navigateSafelyReplacing

import android.os.Trace
import com.pixel.player.utils.traceSection
import android.text.format.Formatter
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.ui.zIndex
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material.icons.rounded.ViewModule
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.ToggleSegmentButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import com.pixel.player.ui.theme.ShapeCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import androidx.paging.compose.collectAsLazyPagingItems
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.ShimmerBox
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.FolderSource
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.presentation.components.LocalNavBarLayout
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.player.SecondaryOnPrimaryContainerAlpha
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.mainScreenBottomGradientLayer
import com.pixel.player.presentation.components.resolveMainScreenBottomGradientHeight
import com.pixel.player.presentation.components.resolveNavBarOccupiedHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.res.stringResource
import com.pixel.player.presentation.components.PlaylistArtCollage
import com.pixel.player.presentation.components.LikedSongsCustomOrderSheet
import com.pixel.player.presentation.components.PlaylistsCustomOrderSheet
import com.pixel.player.presentation.components.ReorderTabsSheet
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.components.CloudDownloadToasts
import com.pixel.player.presentation.components.EditMultipleSongsSheet
import com.pixel.player.presentation.components.SongInfoBottomSheet
import com.pixel.player.presentation.components.subcomps.LibraryActionRow
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.components.GenreMultiSelectionOptionSheet
import com.pixel.player.presentation.components.MultiSelectionBottomSheet
import com.pixel.player.presentation.components.PlaylistMultiSelectionBottomSheet
import com.pixel.player.presentation.components.DeletePlaylistsConfirmationDialog
import com.pixel.player.presentation.components.MergePlaylistsDialog
import com.pixel.player.presentation.components.PlaylistCreationTypeDialog
import com.pixel.player.presentation.components.subcomps.SelectionActionRow
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import com.pixel.player.presentation.viewmodel.PlayerUiState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel
import com.pixel.player.presentation.viewmodel.sharedPlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistUiState
import com.pixel.player.presentation.viewmodel.PlaylistCreation
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.viewmodel.SongInfoBottomSheetViewModel
import com.pixel.player.presentation.viewmodel.SmartMixTarget
import com.pixel.player.presentation.viewmodel.SmartMixViewModel
import com.pixel.player.presentation.components.CompactPlaylistGridCardPadding
import com.pixel.player.presentation.components.CompactPlaylistGridMinSize
import com.pixel.player.presentation.components.PlaylistGridCardPadding
import com.pixel.player.data.model.LibraryTabId
import com.pixel.player.data.model.toLibraryTabIdOrNull
import com.pixel.player.data.preferences.AlbumCardStyle
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.data.preferences.LibraryNavigationMode
import com.pixel.player.presentation.screens.search.components.GenreTypography
import com.pixel.player.ui.theme.LocalVariedAlbumTitles
import com.pixel.player.presentation.utils.SegmentedItemShapeDefaults
import com.pixel.player.presentation.utils.clipCardCornersFallback
import com.pixel.player.presentation.utils.endHalfShape
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.presentation.utils.seamlessSelectionScale
import com.pixel.player.presentation.utils.steadyLineHeight
import com.pixel.player.presentation.utils.startHalfShape
import com.pixel.player.presentation.viewmodel.LibraryViewModel
import com.pixel.player.presentation.selection.LibraryCategorySelection
import com.pixel.player.presentation.selection.appendDistinctSelection
import com.pixel.player.presentation.selection.effectiveLibraryStorageFilter
import com.pixel.player.presentation.selection.dragToSelect
import com.pixel.player.presentation.selection.rememberDragToSelectState
import com.pixel.player.presentation.selection.selectionIndex
import com.pixel.player.presentation.selection.toggleOrderedSelection
import com.pixel.player.utils.formatSongCount
import androidx.paging.compose.collectAsLazyPagingItems
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ButtonDefaults
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pixel.player.presentation.components.albumTitleMarquee
import com.pixel.player.presentation.screens.CreatePlaylistDialog
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.PlaylistContainer
import com.pixel.player.presentation.components.subcomps.PlayingEqIcon
import com.pixel.player.ui.theme.RoundedSans
import java.util.Locale
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.focus.focusModifier
import com.pixel.player.data.model.PlaylistShapeType
import kotlinx.coroutines.flow.first
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.LoadState
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.AdaptiveGridMaxColumns
import com.pixel.player.presentation.components.rememberScrollbarInset
import com.pixel.player.presentation.components.LibrarySortBottomSheet
import com.pixel.player.presentation.importer.PLAYLIST_FILE_MIME_TYPES
import com.pixel.player.presentation.library.KeepUnscrolledListAtTop
import com.pixel.player.presentation.library.LibraryScrollPositions
import com.pixel.player.presentation.library.LocalTabScrollPositions
import com.pixel.player.presentation.library.allSongs
import com.pixel.player.presentation.library.currentTabScrollPositions
import com.pixel.player.presentation.library.GRID
import com.pixel.player.presentation.library.rememberTabGridState
import com.pixel.player.presentation.library.rememberTabListState
import com.pixel.player.presentation.library.sortFolderSongs
import com.pixel.player.presentation.library.sortMusicFolders
import timber.log.Timber
import java.io.File
import kotlin.math.abs
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.rememberLastShown
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.components.rememberSheetCloser
import com.pixel.player.presentation.utils.rememberAcrossRecreation
import com.pixel.player.presentation.utils.rememberPickerLauncher
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel

val ListExtraBottomGap = 30.dp
val PlayerSheetCollapsedCornerRadius = 32.dp
private const val ENABLE_FOLDERS_SOURCE_TOGGLE = true
private const val ENABLE_FOLDERS_STORAGE_FILTER = false

/** Tabs whose header shows the quick source filter (all / cloud / downloaded / on-device). */
private fun LibraryTabId.hasStorageFilterButton(): Boolean = when (this) {
    LibraryTabId.SONGS, LibraryTabId.ALBUMS, LibraryTabId.ARTISTS, LibraryTabId.LIKED -> true
    LibraryTabId.FOLDERS -> ENABLE_FOLDERS_STORAGE_FILTER
    LibraryTabId.PLAYLISTS, LibraryTabId.GENRES -> false
}

private const val FOLDER_NAVIGATION_ROOT_KEY = "__folder_root__"
private const val FOLDER_LEVEL_SEPARATOR = '|'
private fun folderLevelKey(isPlaylistView: Boolean, path: String): String =
    "$isPlaylistView$FOLDER_LEVEL_SEPARATOR$path"
private const val FOLDER_NAVIGATION_FORWARD = 1
private const val FOLDER_NAVIGATION_BACKWARD = -1
private const val PULL_REFRESH_MIN_VISIBLE_MS = 900L
private const val PULL_REFRESH_MAX_VISIBLE_MS = 1_500L
private const val INLINE_SYNC_MIN_VISIBLE_MS = 600L

private val folderSongSortOptions: ImmutableList<SortOption> = SortOption.FOLDER_SONGS.toImmutableList()

private val LibraryTitleAutoSize =
    TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 40.sp, stepSize = 1.sp)

private data class LibraryScreenPlayerProjection(
    val currentFolder: MusicFolder? = null,
    val folderSourceRootPath: String = "",
    val folderSource: FolderSource = FolderSource.INTERNAL,
    val isFoldersPlaylistView: Boolean = false,
    val currentStorageFilter: StorageFilter = StorageFilter.ALL,
    val currentSongSortOption: SortOption = SortOption.SongTitleAZ,
    val currentAlbumSortOption: SortOption = SortOption.AlbumTitleAZ,
    val currentArtistSortOption: SortOption = SortOption.ArtistNameAZ,
    val currentFavoriteSortOption: SortOption = SortOption.LikedSongDateLiked,
    val currentFolderSortOption: SortOption = SortOption.FolderNameAZ,
    val currentFolderSongSortOption: SortOption = SortOption.FolderSongTitleAZ,
    val isAlbumsListView: Boolean = false,
    val albumCardStyle: AlbumCardStyle = AlbumCardStyle.FADE,
    val isPlaylistsGridView: Boolean = false,
    val isSdCardAvailable: Boolean = false,
    val musicFolders: ImmutableList<MusicFolder> = persistentListOf(),
    val isLoadingLibraryCategories: Boolean = true,
    val hideLocalMedia: Boolean = false
) {
    /** What the song, album, artist and Liked lists show: "Cloud only" overrides the chosen source. */
    val effectiveStorageFilter: StorageFilter
        get() = effectiveLibraryStorageFilter(currentStorageFilter, hideLocalMedia)
}

private fun PlayerUiState.toLibraryScreenProjection(): LibraryScreenPlayerProjection =
    LibraryScreenPlayerProjection(
        currentFolder = currentFolder,
        folderSourceRootPath = folderSourceRootPath,
        folderSource = folderSource,
        isFoldersPlaylistView = isFoldersPlaylistView,
        currentStorageFilter = currentStorageFilter,
        currentSongSortOption = currentSongSortOption,
        currentAlbumSortOption = currentAlbumSortOption,
        currentArtistSortOption = currentArtistSortOption,
        currentFavoriteSortOption = currentFavoriteSortOption,
        currentFolderSortOption = currentFolderSortOption,
        currentFolderSongSortOption = currentFolderSongSortOption,
        isAlbumsListView = isAlbumsListView,
        albumCardStyle = albumCardStyle,
        isPlaylistsGridView = isPlaylistsGridView,
        isSdCardAvailable = isSdCardAvailable,
        musicFolders = musicFolders,
        isLoadingLibraryCategories = isLoadingLibraryCategories,
        hideLocalMedia = hideLocalMedia
    )

@RequiresApi(Build.VERSION_CODES.R)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LibraryScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    cloudDownloadsViewModel: CloudDownloadsViewModel = hiltViewModel(),
    smartMixViewModel: SmartMixViewModel = hiltViewModel()
) {
    CloudDownloadToasts(cloudDownloadsViewModel)
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lastTabIndex by playerViewModel.lastLibraryTabIndexFlow.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val syncManager = playerViewModel.syncManager
    var isRefreshing by remember { mutableStateOf(false) }
    val isFetchingChanges by syncManager.isFetchingChanges
        .collectAsStateWithLifecycle(initialValue = false)
    val isSyncing by syncManager.isSyncing
        .collectAsStateWithLifecycle(initialValue = false)

    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    var playlistSheetSongs by remember { mutableStateOf<ImmutableList<Song>>(persistentListOf()) }
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val tabTitles by playerViewModel.libraryTabsFlow.collectAsStateWithLifecycle()
    val currentTabId by playerViewModel.currentLibraryTabId.collectAsStateWithLifecycle()
    // The header and the pager differ between the modes, so nothing is built before it is known.
    val libraryNavigationMode = playerViewModel.libraryNavigationMode.collectAsStateWithLifecycle().value ?: return
    val isCompactNavigation = libraryNavigationMode == LibraryNavigationMode.COMPACT_PILL
    val tabCount = tabTitles.size.coerceAtLeast(1)
    val normalizedLastTabIndex = positiveMod(lastTabIndex, tabCount)
    val compactInitialPage = remember(tabCount, normalizedLastTabIndex) {
        infinitePagerInitialPage(tabCount, normalizedLastTabIndex)
    }
    val pagerState = if (isCompactNavigation) {
        rememberPagerState(initialPage = compactInitialPage) { if (tabCount == 1) 1 else Int.MAX_VALUE }
    } else {
        rememberPagerState(initialPage = normalizedLastTabIndex) { tabCount }
    }
    // The pager keeps its page number when the tab list is edited, so it has to follow the tab.
    val pagerTabs = remember(pagerState) { Ref<ImmutableList<String>>() }
    SideEffect {
        val previousTabs = pagerTabs.value
        pagerTabs.value = tabTitles
        if (previousTabs != null && previousTabs != tabTitles) {
            pagerState.requestScrollToPage(
                pageAfterTabsChanged(pagerState.currentPage, previousTabs, tabTitles, isCompactNavigation)
            )
        }
    }
    val currentTabIndex by remember(pagerState, tabTitles, isCompactNavigation) {
        derivedStateOf {
            resolveTabIndex(
                page = pagerState.currentPage,
                tabCount = tabTitles.size,
                compactMode = isCompactNavigation
            )
        }
    }
    // The pager's tab, available in this frame. currentTabId only catches up after
    // onLibraryTabSelected runs, so header actions, selection and back read this one instead.
    val visibleCurrentTabId = resolveVisibleLibraryTabId(tabTitles, currentTabIndex, fallback = currentTabId)
    val isSortSheetVisible by playerViewModel.isSortingSheetVisible.collectAsStateWithLifecycle()
    val canNavigateBackInFolders by remember(playerViewModel) {
        playerViewModel.playerUiState
            .map { uiState -> uiState.currentFolder != null && uiState.folderBackGestureNavigationEnabled }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showPlaylistCreationTypeDialog by remember { mutableStateOf(false) }
    var createPlaylistOnServer by rememberSaveable { mutableStateOf(false) }
    var createPlaylistServerAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    val serverPlaylistAccounts by playlistViewModel.serverPlaylistAccounts.collectAsStateWithLifecycle()
    var createPlaylistOnJellyfin by rememberSaveable { mutableStateOf(false) }
    val canCreateServerPlaylists by playlistViewModel.canCreateServerPlaylists.collectAsStateWithLifecycle()
    val canCreateJellyfinPlaylists by playlistViewModel.canCreateJellyfinPlaylists.collectAsStateWithLifecycle()

    // Straight to the playlist editor unless a server could host the playlist instead.
    val openNewPlaylist: () -> Unit = {
        if (canCreateServerPlaylists || canCreateJellyfinPlaylists) {
            showPlaylistCreationTypeDialog = true
        } else {
            createPlaylistOnServer = false
            createPlaylistOnJellyfin = false
            showCreatePlaylistDialog = true
        }
    }

    val m3uImportLauncher = rememberPickerLauncher(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { playlistViewModel.importM3u(it) }
    }

    val scrollPositions = rememberSaveable(saver = LibraryScrollPositions.Saver) { LibraryScrollPositions() }
    var showReorderTabsSheet by remember { mutableStateOf(false) }
    /** The tab whose custom order is being changed. */
    var customOrderTab by remember { mutableStateOf<LibraryTabId?>(null) }
    var showTabSwitcherSheet by remember { mutableStateOf(false) }

    val multiSelectionState = playerViewModel.multiSelectionStateHolder
    val selectedSongs by multiSelectionState.selectedSongs.collectAsStateWithLifecycle()
    val isSelectionMode by multiSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    val selectedSongIds by multiSelectionState.selectedSongIds.collectAsStateWithLifecycle()
    var showMultiSelectionSheet by remember { mutableStateOf(false) }
    val categorySelection = rememberAcrossRecreation("library_selection") { LibraryCategorySelection() }
    var selectedAlbums by categorySelection.albums
    val selectedAlbumIds = remember(selectedAlbums) { selectedAlbums.map { it.id }.toSet() }
    val isAlbumSelectionMode = selectedAlbums.isNotEmpty()
    var selectedArtists by categorySelection.artists
    val selectedArtistIds = remember(selectedArtists) { selectedArtists.map { it.id }.toSet() }
    val isArtistSelectionMode = selectedArtists.isNotEmpty()
    var selectedGenres by categorySelection.genres
    val selectedGenreIds = remember(selectedGenres) { selectedGenres.mapTo(HashSet()) { it.id } }
    val isGenreSelectionMode = selectedGenres.isNotEmpty()
    var showGenreMultiSelectionSheet by remember { mutableStateOf(false) }
    val latestSelectedAlbums by rememberUpdatedState(selectedAlbums)
    val latestSelectedArtists by rememberUpdatedState(selectedArtists)
    var showBatchEditSheet by rememberAcrossRecreation("bulk_edit_open") { mutableStateOf(false) }

    // A bulk edit or deletion that has started clears the selection without dismissing the sheets.
    // They go with it, so that the next long press only selects a song.
    LaunchedEffect(isSelectionMode) {
        if (!isSelectionMode) {
            showMultiSelectionSheet = false
            showBatchEditSheet = false
        }
    }

    var songsShowLocateButton by remember { mutableStateOf(false) }
    var likedShowLocateButton by remember { mutableStateOf(false) }
    var foldersShowLocateButton by remember { mutableStateOf(false) }
    var songsLocateAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var likedLocateAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var foldersLocateAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingFoldersLocatePath by remember { mutableStateOf<String?>(null) }

    val onSongLongPress: (Song) -> Unit = remember(multiSelectionState, haptic) {
        { song -> 
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            multiSelectionState.toggleSelection(song) 
        }
    }

    val onSongSelectionToggle: (Song) -> Unit = remember(multiSelectionState) {
        { song -> multiSelectionState.toggleSelection(song) }
    }

    // Drag-to-select reads the holder directly: the collected selectedSongIds lag a frame behind
    // the long press that starts the drag.
    val currentSelectedSongIds: () -> Set<String> = remember(multiSelectionState) {
        { multiSelectionState.selectedSongIds.value }
    }

    val onSongDragSelectionChange: (List<Song>, List<Song>) -> Unit = remember(multiSelectionState) {
        { select, deselect -> multiSelectionState.applyDragSelection(select, deselect) }
    }

    val toggleAlbumSelection: (Album) -> Unit = remember(selectedAlbums, multiSelectionState) {
        { album ->
            // A changed category selection invalidates any songs resolved for an earlier snapshot.
            multiSelectionState.clearSelection()
            showMultiSelectionSheet = false
            selectedAlbums = toggleOrderedSelection(selectedAlbums, album, Album::id).toImmutableList()
        }
    }

    val onAlbumLongPress: (Album) -> Unit = remember(toggleAlbumSelection, haptic) {
        { album -> 
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            toggleAlbumSelection(album) 
        }
    }

    val onAlbumSelectionToggle: (Album) -> Unit = remember(toggleAlbumSelection) {
        { album -> toggleAlbumSelection(album) }
    }

    val getAlbumSelectionIndex: (Long) -> Int? = remember(selectedAlbums) {
        { albumId -> selectionIndex(selectedAlbums, albumId, Album::id) }
    }

    val toggleArtistSelection: (Artist) -> Unit = remember(selectedArtists, multiSelectionState) {
        { artist ->
            // A changed category selection invalidates any songs resolved for an earlier snapshot.
            multiSelectionState.clearSelection()
            showMultiSelectionSheet = false
            selectedArtists = toggleOrderedSelection(selectedArtists, artist, Artist::id).toImmutableList()
        }
    }

    val onArtistLongPress: (Artist) -> Unit = remember(toggleArtistSelection, haptic) {
        { artist ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            toggleArtistSelection(artist)
        }
    }

    val onArtistSelectionToggle: (Artist) -> Unit = remember(toggleArtistSelection) {
        { artist -> toggleArtistSelection(artist) }
    }

    val getArtistSelectionIndex: (Long) -> Int? = remember(selectedArtists) {
        { artistId -> selectionIndex(selectedArtists, artistId, Artist::id) }
    }

    // Genres resolve to their songs only when an action runs, so they skip the song selection.
    val toggleGenreSelection: (Genre) -> Unit = remember(selectedGenres) {
        { genre -> selectedGenres = toggleOrderedSelection(selectedGenres, genre, Genre::id).toImmutableList() }
    }

    val onGenreLongPress: (Genre) -> Unit = remember(toggleGenreSelection, haptic) {
        { genre ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            toggleGenreSelection(genre)
        }
    }

    val getGenreSelectionIndex: (String) -> Int? = remember(selectedGenres) {
        { genreId -> selectionIndex(selectedGenres, genreId, Genre::id) }
    }

    val presentResolvedCategorySongs: (List<Song>) -> Unit = remember(
        multiSelectionState,
        playerViewModel,
        context
    ) {
        { songs ->
            if (songs.isEmpty()) {
                playerViewModel.sendToast(context.getString(R.string.no_valid_songs))
            } else {
                multiSelectionState.replaceSelection(songs)
                showMultiSelectionSheet = true
            }
        }
    }

    val openSelectedAlbumActions: () -> Unit = remember(
        selectedAlbums,
        playerViewModel,
        scope,
        presentResolvedCategorySongs
    ) {
        {
            val selectionSnapshot = selectedAlbums.toList()
            val snapshotIds = selectionSnapshot.map(Album::id)
            scope.launch {
                runCatching {
                    playerViewModel.resolveAlbumSongsForBatchActions(selectionSnapshot)
                }.onSuccess { songs ->
                    if (latestSelectedAlbums.map(Album::id) == snapshotIds) {
                        presentResolvedCategorySongs(songs)
                    }
                }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        Timber.tag("LibrarySelection").e(error, "Unable to resolve selected albums")
                        playerViewModel.sendToast(context.getString(R.string.no_valid_songs))
                    }
            }
        }
    }

    val openSelectedArtistActions: () -> Unit = remember(
        selectedArtists,
        playerViewModel,
        scope,
        presentResolvedCategorySongs
    ) {
        {
            val selectionSnapshot = selectedArtists.toList()
            val snapshotIds = selectionSnapshot.map(Artist::id)
            scope.launch {
                runCatching {
                    playerViewModel.resolveArtistSongsForBatchActions(selectionSnapshot)
                }.onSuccess { songs ->
                    if (latestSelectedArtists.map(Artist::id) == snapshotIds) {
                        presentResolvedCategorySongs(songs)
                    }
                }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        Timber.tag("LibrarySelection").e(error, "Unable to resolve selected artists")
                        playerViewModel.sendToast(context.getString(R.string.no_valid_songs))
                    }
            }
        }
    }

    val playlistMultiSelectionState = playerViewModel.playlistSelectionStateHolder
    val selectedPlaylists by playlistMultiSelectionState.selectedPlaylists.collectAsStateWithLifecycle()
    val selectedPlaylistIds by playlistMultiSelectionState.selectedPlaylistIds.collectAsStateWithLifecycle()
    val isPlaylistSelectionMode by playlistMultiSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    var showPlaylistMultiSelectionSheet by remember { mutableStateOf(false) }
    var showMergePlaylistDialog by remember { mutableStateOf(false) }
    var pendingMergePlaylistIds by remember { mutableStateOf(emptyList<String>()) }
    var showDeletePlaylistConfirmation by remember { mutableStateOf(false) }
    var pendingDeletePlaylistIds by remember { mutableStateOf(emptyList<String>()) }

    val onPlaylistLongPress: (com.pixel.player.data.model.Playlist) -> Unit = remember(playlistMultiSelectionState, haptic) {
        { playlist ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            playlistMultiSelectionState.toggleSelection(playlist)
            Timber.tag("PlaylistMultiSelect").d("Toggled: ${playlist.name}, total selected: ${playlistMultiSelectionState.selectedPlaylists.value.size}")
        }
    }

    val onPlaylistSelectionToggle: (com.pixel.player.data.model.Playlist) -> Unit = remember(playlistMultiSelectionState) {
        { playlist -> playlistMultiSelectionState.toggleSelection(playlist) }
    }

    val stableOnMoreOptionsClick: (Song) -> Unit = remember {
        { song ->
            playerViewModel.selectSongForInfo(song)
            showSongInfoBottomSheet = true
        }
    }
    var isMinDelayActive by remember { mutableStateOf(false) }
    var refreshGeneration by remember { mutableStateOf(0) }

    val onRefresh: () -> Unit = remember(scope, syncManager) {
        {
            val currentRefreshGeneration = refreshGeneration + 1
            refreshGeneration = currentRefreshGeneration
            isMinDelayActive = true
            isRefreshing = true
            syncManager.incrementalSync()
            scope.launch {
                kotlinx.coroutines.delay(PULL_REFRESH_MIN_VISIBLE_MS)
                if (currentRefreshGeneration != refreshGeneration) return@launch
                isMinDelayActive = false
                val stillFetching = syncManager.isFetchingChanges.first()
                if (!stillFetching) {
                    isRefreshing = false
                    return@launch
                }

                val remainingVisibleMs =
                    (PULL_REFRESH_MAX_VISIBLE_MS - PULL_REFRESH_MIN_VISIBLE_MS)
                        .coerceAtLeast(0L)
                if (remainingVisibleMs > 0L) {
                    kotlinx.coroutines.delay(remainingVisibleMs)
                }
                if (currentRefreshGeneration != refreshGeneration) return@launch
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(isFetchingChanges) {
        if (!isFetchingChanges && !isMinDelayActive) {
            isRefreshing = false
        }
    }

    var inlineSyncVisible by remember { mutableStateOf(false) }
    var inlineSyncShownAt by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(isSyncing, isRefreshing) {
        if (isSyncing && !isRefreshing) {
            if (!inlineSyncVisible) {
                inlineSyncShownAt = System.currentTimeMillis()
                inlineSyncVisible = true
            }
        } else if (isRefreshing) {
            inlineSyncVisible = false
            inlineSyncShownAt = null
        } else if (inlineSyncVisible) {
            val shownAt = inlineSyncShownAt
            val elapsed = if (shownAt != null) {
                System.currentTimeMillis() - shownAt
            } else {
                INLINE_SYNC_MIN_VISIBLE_MS
            }
            val remaining = INLINE_SYNC_MIN_VISIBLE_MS - elapsed
            if (remaining > 0) {
                kotlinx.coroutines.delay(remaining)
            }
            inlineSyncVisible = false
            inlineSyncShownAt = null
        }
    }

    // "Library up to date" confirms a sync or pull-to-refresh that succeeded for a moment.
    var showLibraryUpToDate by remember { mutableStateOf(false) }
    var libraryWasBusy by remember { mutableStateOf(false) }
    val isLibraryBusy = inlineSyncVisible || isRefreshing
    LaunchedEffect(isLibraryBusy) {
        if (isLibraryBusy) {
            libraryWasBusy = true
            showLibraryUpToDate = false
        } else if (libraryWasBusy) {
            libraryWasBusy = false
            if (syncManager.hasLastSyncSucceeded()) {
                showLibraryUpToDate = true
                kotlinx.coroutines.delay(LIBRARY_UP_TO_DATE_VISIBLE_MS)
                showLibraryUpToDate = false
            }
        }
    }

    val hasSelectionInCurrentTab = when (visibleCurrentTabId) {
        LibraryTabId.PLAYLISTS -> isPlaylistSelectionMode
        LibraryTabId.ALBUMS -> isAlbumSelectionMode
        LibraryTabId.SONGS,
        LibraryTabId.LIKED,
        LibraryTabId.FOLDERS -> isSelectionMode
        LibraryTabId.ARTISTS -> isArtistSelectionMode
        LibraryTabId.GENRES -> isGenreSelectionMode
    }
    // "Select all" loads the whole list first. Leaving the selection or the tab meanwhile drops it.
    var selectAllJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(hasSelectionInCurrentTab, visibleCurrentTabId) {
        onDispose { selectAllJob?.cancel() }
    }
    val canHandleFolderBack = visibleCurrentTabId == LibraryTabId.FOLDERS &&
            canNavigateBackInFolders &&
            !isSortSheetVisible

    // The coordinator restores this callback as soon as the sheet stops handling back, even if
    // LibraryScreen has not recomposed yet. It also preserves player priority after late registration.
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = hasSelectionInCurrentTab || canHandleFolderBack
    ) {
        when {
            hasSelectionInCurrentTab -> {
                when (visibleCurrentTabId) {
                    LibraryTabId.PLAYLISTS -> {
                        playlistMultiSelectionState.clearSelection()
                        showPlaylistMultiSelectionSheet = false
                        showMergePlaylistDialog = false
                        pendingMergePlaylistIds = emptyList()
                        showDeletePlaylistConfirmation = false
                        pendingDeletePlaylistIds = emptyList()
                    }

                    LibraryTabId.ALBUMS -> {
                        selectedAlbums = persistentListOf()
                        multiSelectionState.clearSelection()
                        showMultiSelectionSheet = false
                    }

                    LibraryTabId.ARTISTS -> {
                        selectedArtists = persistentListOf()
                        multiSelectionState.clearSelection()
                        showMultiSelectionSheet = false
                    }

                    LibraryTabId.SONGS,
                    LibraryTabId.LIKED,
                    LibraryTabId.FOLDERS -> {
                        multiSelectionState.clearSelection()
                        showMultiSelectionSheet = false
                    }

                    LibraryTabId.GENRES -> {
                        selectedGenres = persistentListOf()
                        showGenreMultiSelectionSheet = false
                    }

                }
            }

            canHandleFolderBack -> {
                playerViewModel.navigateBackFolder()
            }
        }
    }

    val playlistCreation by playlistViewModel.playlistCreation.collectAsStateWithLifecycle()
    LaunchedEffect(playlistCreation) {
        val message = when (playlistCreation) {
            PlaylistCreation.IDLE, PlaylistCreation.SAVING -> return@LaunchedEffect
            PlaylistCreation.CREATED -> {
                showCreatePlaylistDialog = false
                R.string.toast_playlist_created
            }
            PlaylistCreation.FAILED -> R.string.playlist_create_failed
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        playlistViewModel.onPlaylistCreationShown()
    }

    // The tab the pager is on its way to, because the ones it only passes must not load. The tab
    // itself counts too: editing the tab list can put a different one at the same index.
    val latestTabTitles by rememberUpdatedState(tabTitles)
    LaunchedEffect(pagerState, isCompactNavigation, playerViewModel) {
        snapshotFlow {
            val index = resolveTabIndex(pagerState.targetPage, latestTabTitles.size, isCompactNavigation)
            index to latestTabTitles.getOrNull(index)
        }.collect { (index, _) ->
            traceSection("LibraryScreen.PageChangeTabLoad") {
                playerViewModel.onLibraryTabSelected(index)
            }
        }
    }

    // A selection belongs to the tab it was made in, also in the next instance of the activity.
    LaunchedEffect(visibleCurrentTabId) {
        if (categorySelection.tab == visibleCurrentTabId) return@LaunchedEffect
        categorySelection.tab = visibleCurrentTabId
        multiSelectionState.clearSelection()
        playlistMultiSelectionState.clearSelection()
        selectedAlbums = persistentListOf()
        selectedArtists = persistentListOf()
        selectedGenres = persistentListOf()
        showMultiSelectionSheet = false
        showPlaylistMultiSelectionSheet = false
        showGenreMultiSelectionSheet = false
    }

    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navBarLayout = LocalNavBarLayout.current
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val useNavigationRail = windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(navBarLayout, systemNavBarInset, useNavigationRail)
    val bottomGradientHeight = resolveMainScreenBottomGradientHeight(navBarLayout, useNavigationRail)

    val dm = LocalPixelPlayerDarkTheme.current

    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val gradientColorsDark = remember(primaryContainer) {
        listOf(primaryContainer.copy(alpha = 0.5f), Color.Transparent).toImmutableList()
    }
    val gradientColorsLight = remember(onPrimaryContainer) {
        listOf(onPrimaryContainer.copy(alpha = 0.2f), Color.Transparent).toImmutableList()
    }

    val gradientColors = if (dm) gradientColorsDark else gradientColorsLight

    val gradientBrush = remember(gradientColors) {
        Brush.verticalGradient(colors = gradientColors)
    }

    val currentTabTitle = visibleCurrentTabId.displayTitle()

    val headerContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)

    Scaffold(
        modifier = Modifier.background(brush = gradientBrush),
        topBar = {
            Column(
                modifier = Modifier.background(headerContainerColor)
            ) {
                TopAppBar(
                    title = {
                        if (isCompactNavigation) {
                            LibraryNavigationCompactTitle(
                                modifier = Modifier.padding(start = 2.dp),
                                title = currentTabTitle,
                                pageIndex = pagerState.currentPage,
                                onClick = {
                                    showTabSwitcherSheet = true
                                },
                                onSwipeToNext = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                },
                                onSwipeToPrevious = {
                                    scope.launch {
                                        if (pagerState.currentPage > 0) {
                                            pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                        }
                                    }
                                }
                            )
                        } else {
                            Text(
                                modifier = Modifier.padding(start = 8.dp),
                                text = stringResource(R.string.presentation_batch_d_library_title),
                                fontFamily = RoundedSans,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                // "Bibliothèque" is wider than a phone's top bar at 40 sp.
                                autoSize = LibraryTitleAutoSize,
                                lineHeight = 1.2.em,
                                letterSpacing = 1.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    },
                    actions = {
                        FilledIconButton(
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            onClick = {
                                navController.navigateSafely(Screen.AudioBookmarks.route)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bookmark,
                                contentDescription = stringResource(R.string.audio_bookmarks_cd_open)
                            )
                        }
                        FilledIconButton(
                            modifier = Modifier.padding(end = 14.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            onClick = {
                                navController.navigateSafely(Screen.Settings.route)
                            }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.rounded_settings_24),
                                contentDescription = stringResource(R.string.presentation_batch_d_open_settings_cd)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )
                if (!isCompactNavigation) {
                    val showTabIndicator = false
                    PrimaryScrollableTabRow(
                        selectedTabIndex = currentTabIndex,
                        containerColor = Color.Transparent,
                        edgePadding = 12.dp,
                        indicator = {
                            if (showTabIndicator) {
                                TabRowDefaults.PrimaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(selectedTabIndex = currentTabIndex),
                                    height = 3.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        divider = {}
                    ) {
                        tabTitles.forEachIndexed { index, rawId ->
                            val tabId = rawId.toLibraryTabIdOrNull() ?: LibraryTabId.SONGS
                            TabAnimation(
                                index = index,
                                title = tabId.storageKey,
                                selectedIndex = currentTabIndex,
                                onClick = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(
                                            targetPageForTabIndex(
                                                currentPage = pagerState.currentPage,
                                                targetTabIndex = index,
                                                tabCount = tabTitles.size,
                                                compactMode = isCompactNavigation
                                            )
                                        )
                                    }
                                }
                            ) {
                                Text(
                                    text = stringResource(tabId.titleRes)
                                        .uppercase(LocalConfiguration.current.locales[0]),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (currentTabIndex == index) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                        TabAnimation(
                            index = -1,
                            title = stringResource(R.string.presentation_batch_d_edit_library_tabs_cd),
                            selectedIndex = currentTabIndex,
                            onClick = { showReorderTabsSheet = true }
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = stringResource(R.string.presentation_batch_d_reorder_tabs_cd),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
                            )
                        }
                    }
                } else {
                    CompactLibraryPagerIndicator(
                        currentIndex = currentTabIndex,
                        pageCount = tabTitles.size,
                        modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)
                    )
                }
            }
        }
    ) { innerScaffoldPadding ->
        // Starts from the current state rather than defaults: coming back to Library with a
        // non-default sort or the albums list view would otherwise see a sort change and a
        // grid/list switch on the first frame and lose the saved scroll position.
        val playerUiState by remember(playerViewModel) {
            playerViewModel.playerUiState
                .map { uiState -> uiState.toLibraryScreenProjection() }
                .distinctUntilChanged()
        }.collectAsStateWithLifecycle(
            initialValue = remember(playerViewModel) {
                playerViewModel.playerUiState.value.toLibraryScreenProjection()
            }
        )
        val configuredSecondarySongSort by playerViewModel.secondarySongSortOption.collectAsStateWithLifecycle()
        val secondarySongSort = playerUiState.currentSongSortOption.resolveSecondarySongSort(configuredSecondarySongSort)
        val isLibraryContentEmpty by remember(playerViewModel) {
            playerViewModel.songCountFlow
                .map { songCount -> songCount == 0 }
                .distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = true)

        Box(
            modifier = Modifier
                .padding(top = innerScaffoldPadding.calculateTopPadding())
                .fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .background(color = headerContainerColor)
                    .fillMaxSize()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 0.dp, vertical = 0.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shape = LibrarySheetShape
                ) {
                    Column(Modifier.fillMaxSize()) {
                        val availableSortOptions by playerViewModel.availableSortOptions.collectAsStateWithLifecycle()
                        val sanitizedSortOptions = remember(availableSortOptions, currentTabId) {
                            val cleaned = availableSortOptions.filterIsInstance<SortOption>()
                            val ensured = if (cleaned.any { option ->
                                    option.storageKey == currentTabId.defaultSort.storageKey
                                }
                            ) {
                                cleaned
                            } else {
                                buildList {
                                    add(currentTabId.defaultSort)
                                    addAll(cleaned)
                                }
                            }

                            val distinctByKey = ensured.distinctBy { it.storageKey }
                            distinctByKey.ifEmpty { listOf(currentTabId.defaultSort) }.toImmutableList()
                        }

                        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
                        val visiblePlaylists = playlistUiState.playlists
                        val playablePlaylistIds = remember(visiblePlaylists, playlistUiState.previews) {
                            visiblePlaylists.filter { playlistUiState.previewOf(it).songCount > 0 }.map { it.id }
                        }
                        val hasCurrentSong by remember(playerViewModel) {
                            playerViewModel.stablePlayerState
                                .map { state -> state.currentSong != null && state.currentSong != Song.emptySong() }
                                .distinctUntilChanged()
                        }.collectAsStateWithLifecycle(initialValue = false)
                        val isShuffleEnabled by remember(playerViewModel) {
                            playerViewModel.stablePlayerState
                                .map { it.isShuffleEnabled }
                                .distinctUntilChanged()
                        }.collectAsStateWithLifecycle(initialValue = false)

                        val currentGenreSortOption by playerViewModel.currentGenreSortOption.collectAsStateWithLifecycle()
                        val currentSelectedSortOption: SortOption? = when (currentTabId) {
                            LibraryTabId.SONGS -> playerUiState.currentSongSortOption
                            LibraryTabId.ALBUMS -> playerUiState.currentAlbumSortOption
                            LibraryTabId.ARTISTS -> playerUiState.currentArtistSortOption
                            LibraryTabId.PLAYLISTS -> playlistUiState.currentPlaylistSortOption
                            LibraryTabId.LIKED -> playerUiState.currentFavoriteSortOption
                            LibraryTabId.FOLDERS -> playerUiState.currentFolderSortOption
                            LibraryTabId.GENRES -> currentGenreSortOption
                        }

                        val locateAction = when (visibleCurrentTabId) {
                            LibraryTabId.SONGS -> songsLocateAction
                            LibraryTabId.LIKED -> likedLocateAction
                            LibraryTabId.FOLDERS -> foldersLocateAction
                            else -> null
                        }
                        // A tab that reports the button without registering an action would show a dead button.
                        val showLocateButton = locateAction != null && when (visibleCurrentTabId) {
                            LibraryTabId.SONGS -> songsShowLocateButton
                            LibraryTabId.LIKED -> likedShowLocateButton
                            LibraryTabId.FOLDERS -> foldersShowLocateButton
                            else -> false
                        }

                        val onSortOptionChanged: (SortOption) -> Unit = remember(playerViewModel, playlistViewModel, currentTabId) {
                            { option ->
                                when (currentTabId) {
                                    LibraryTabId.SONGS -> playerViewModel.sortSongs(option)
                                    LibraryTabId.ALBUMS -> playerViewModel.sortAlbums(option)
                                    LibraryTabId.ARTISTS -> playerViewModel.sortArtists(option)
                                    LibraryTabId.PLAYLISTS -> playlistViewModel.sortPlaylists(option)
                                    LibraryTabId.LIKED -> playerViewModel.sortFavoriteSongs(option)
                                    LibraryTabId.FOLDERS -> playerViewModel.sortFolders(option)
                                    LibraryTabId.GENRES -> playerViewModel.sortGenres(option)
                                }
                            }
                        }

                        AnimatedContent(
                            targetState = hasSelectionInCurrentTab,
                            label = "ActionRowModeSwitch",
                            transitionSpec = {
                                (slideIntoContainer(SlideDirection.End) + fadeIn()) togetherWith
                                        (slideOutOfContainer(SlideDirection.End) + fadeOut())
                            },
                            modifier = Modifier
                                .padding(LocalScreenSideMargins.current)
                                .padding(
                                    top = 6.dp,
                                    start = 10.dp,
                                    end = 10.dp
                                )
                                .heightIn(min = 56.dp)
                        ) { inSelectionMode ->
                            if (inSelectionMode) {
                                if (visibleCurrentTabId == LibraryTabId.PLAYLISTS && isPlaylistSelectionMode) {
                                    SelectionActionRow(
                                        selectedCount = selectedPlaylists.size,
                                        onSelectAll = {
                                            playerViewModel.playlistSelectionStateHolder.selectAll(visiblePlaylists)
                                        },
                                        onDeselect = { playerViewModel.playlistSelectionStateHolder.clearSelection() },
                                        onOptionsClick = { showPlaylistMultiSelectionSheet = true }
                                    )
                                } else if (visibleCurrentTabId == LibraryTabId.ALBUMS && isAlbumSelectionMode) {
                                    SelectionActionRow(
                                        selectedCount = selectedAlbums.size,
                                        onSelectAll = {
                                            selectAllJob = scope.launch {
                                                runCatching { playerViewModel.getAlbumsForCurrentLibrarySelection() }
                                                    .onSuccess { albums ->
                                                        if (selectedAlbums.isNotEmpty()) {
                                                            multiSelectionState.clearSelection()
                                                            showMultiSelectionSheet = false
                                                            selectedAlbums = appendDistinctSelection(
                                                                current = selectedAlbums,
                                                                candidates = albums,
                                                                keyOf = Album::id
                                                            ).toImmutableList()
                                                        }
                                                    }
                                            }
                                        },
                                        onDeselect = {
                                            selectedAlbums = persistentListOf()
                                            multiSelectionState.clearSelection()
                                            showMultiSelectionSheet = false
                                        },
                                        onOptionsClick = openSelectedAlbumActions
                                    )
                                } else if (visibleCurrentTabId == LibraryTabId.ARTISTS && isArtistSelectionMode) {
                                    SelectionActionRow(
                                        selectedCount = selectedArtists.size,
                                        onSelectAll = {
                                            selectAllJob = scope.launch {
                                                runCatching { playerViewModel.getArtistsForCurrentLibrarySelection() }
                                                    .onSuccess { artists ->
                                                        if (latestSelectedArtists.isNotEmpty()) {
                                                            multiSelectionState.clearSelection()
                                                            showMultiSelectionSheet = false
                                                            selectedArtists = appendDistinctSelection(
                                                                current = latestSelectedArtists,
                                                                candidates = artists,
                                                                keyOf = Artist::id
                                                            ).toImmutableList()
                                                        }
                                                    }.onFailure { error ->
                                                        if (error is CancellationException) throw error
                                                        Timber.tag("LibrarySelection").e(error, "Unable to select all artists")
                                                    }
                                            }
                                        },
                                        onDeselect = {
                                            selectedArtists = persistentListOf()
                                            multiSelectionState.clearSelection()
                                            showMultiSelectionSheet = false
                                        },
                                        onOptionsClick = openSelectedArtistActions
                                    )
                                } else if (visibleCurrentTabId == LibraryTabId.GENRES && isGenreSelectionMode) {
                                    SelectionActionRow(
                                        selectedCount = selectedGenres.size,
                                        onSelectAll = {
                                            selectedGenres = appendDistinctSelection(
                                                current = selectedGenres,
                                                candidates = playerViewModel.libraryGenres.value?.genres.orEmpty(),
                                                keyOf = Genre::id
                                            ).toImmutableList()
                                        },
                                        onDeselect = {
                                            selectedGenres = persistentListOf()
                                            showGenreMultiSelectionSheet = false
                                        },
                                        onOptionsClick = { showGenreMultiSelectionSheet = true }
                                    )
                                } else {
                                    SelectionActionRow(
                                        selectedCount = selectedSongs.size,
                                        onSelectAll = {
                                            val tabId = visibleCurrentTabId
                                            selectAllJob?.cancel()
                                            selectAllJob = scope.launch {
                                                val songsToSelect = when (tabId) {
                                                    // The paged lists only hold the loaded window, so ask for every song.
                                                    LibraryTabId.LIKED -> playerViewModel.getSongsForCurrentFavoriteSelection()
                                                    LibraryTabId.SONGS -> playerViewModel.getSongsForCurrentLibrarySelection()
                                                    LibraryTabId.FOLDERS -> {
                                                        // Selection numbers follow the order the folder shows.
                                                        val state = playerViewModel.playerUiState.value
                                                        sortFolderSongs(
                                                            state.currentFolder?.songs ?: emptyList(),
                                                            state.currentFolderSongSortOption
                                                        )
                                                    }
                                                    else -> emptyList()
                                                }
                                                multiSelectionState.selectAllLoaded(songsToSelect)
                                            }
                                        },
                                        onDeselect = { multiSelectionState.clearSelection() },
                                        onOptionsClick = { showMultiSelectionSheet = true }
                                    )
                                }
                            } else {
                                LibraryActionRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = 4.dp),
                                    onMainActionClick = {
                                        when (visibleCurrentTabId) {
                                            LibraryTabId.LIKED -> playerViewModel.shuffleFavoriteSongs()
                                            LibraryTabId.ALBUMS -> playerViewModel.playRandomAlbum()
                                            LibraryTabId.ARTISTS -> playerViewModel.shuffleRandomArtist()
                                            LibraryTabId.GENRES -> playerViewModel.shuffleRandomGenre()
                                            LibraryTabId.PLAYLISTS ->
                                                playerViewModel.shuffleRandomPlaylist(playablePlaylistIds)
                                            else -> playerViewModel.shuffleAllSongs()
                                        }
                                    },
                                    showSortButton = sanitizedSortOptions.isNotEmpty(),
                                    showLocateButton = showLocateButton,
                                    onSortClick = { playerViewModel.showSortingSheet() },
                                    onLocateClick = { locateAction?.invoke() },
                                    // The Playlists FAB menu creates and imports playlists.
                                    isPlaylistTab = false,
                                    showMainActionButton = visibleCurrentTabId != LibraryTabId.PLAYLISTS ||
                                        playablePlaylistIds.isNotEmpty(),
                                    isFoldersTab = visibleCurrentTabId == LibraryTabId.FOLDERS && (!playerUiState.isFoldersPlaylistView || playerUiState.currentFolder != null),
                                    currentFolder = playerUiState.currentFolder,
                                    folderRootPath = playerUiState.folderSourceRootPath.ifBlank {
                                        Environment.getExternalStorageDirectory().path
                                    },
                                    folderRootLabel = stringResource(playerUiState.folderSource.labelRes),
                                    onFolderClick = { playerViewModel.navigateToFolder(it) },
                                    onFolderRootClick = { playerViewModel.navigateToFolderRoot() },
                                    onNavigateBack = { playerViewModel.navigateBackFolder() },
                                    isShuffleEnabled = isShuffleEnabled,
                                    // "Cloud only" leaves all server songs or the downloaded ones.
                                    showStorageFilterButton = visibleCurrentTabId.hasStorageFilterButton(),
                                    currentStorageFilter = playerUiState.effectiveStorageFilter,
                                    onStorageFilterClick = { playerViewModel.toggleStorageFilter() },
                                    showFolderPlayAllButton = visibleCurrentTabId == LibraryTabId.FOLDERS &&
                                        (playerUiState.currentFolder?.totalSongCount ?: 0) > 0,
                                    onFolderPlayAllClick = { playerViewModel.playOpenFolder() }
                                )
                            }
                        }

                        LibraryStatusChip(
                            // An empty library has no list that would show the refresh itself.
                            status = resolveLibraryStatus(
                                syncing = inlineSyncVisible || (isLibraryContentEmpty && isRefreshing),
                                recentlyFinished = showLibraryUpToDate
                            ),
                            syncManager = syncManager,
                            // Drawn above the pager that follows in this Column.
                            modifier = Modifier.zIndex(1f)
                        )

                        if (isSortSheetVisible && sanitizedSortOptions.isNotEmpty()) {
                            val currentSelectionKey = currentSelectedSortOption?.storageKey
                            val selectedOptionForSheet = sanitizedSortOptions.firstOrNull { option ->
                                option.storageKey == currentSelectionKey
                            }
                                ?: sanitizedSortOptions.firstOrNull { option ->
                                    option.storageKey == currentTabId.defaultSort.storageKey
                                }
                                ?: sanitizedSortOptions.first()


                            val isSongsTab = currentTabId == LibraryTabId.SONGS
                            val songSecondaryOptions = remember(selectedOptionForSheet.methodKey) {
                                SortOption.SONG_SECONDARY.filterNot {
                                    it.methodKey == selectedOptionForSheet.methodKey
                                }.toImmutableList()
                            }
                            val isAlbumTab = currentTabId == LibraryTabId.ALBUMS
                            val isFoldersTab = currentTabId == LibraryTabId.FOLDERS
                            // Playlist view opens folders as playlists, which sort their own songs.
                            val showsFolderSongs = isFoldersTab &&
                                (!playerUiState.isFoldersPlaylistView || playerUiState.currentFolder != null)
                            val isGenresTab = currentTabId == LibraryTabId.GENRES

                            LibrarySortBottomSheet(
                                title = stringResource(R.string.presentation_batch_d_sort_by),
                                options = sanitizedSortOptions,
                                selectedOption = selectedOptionForSheet,
                                onDismiss = { playerViewModel.hideSortingSheet() },
                                onOptionSelected = { option ->
                                    onSortOptionChanged(option)
                                    if (option.isCustomOrder) customOrderTab = currentTabId
                                },
                                onChangeCustomOrder = { customOrderTab = currentTabId },
                                onDirectionToggle = { option ->
                                    onSortOptionChanged(option)
                                },
                                secondaryOptions = when {
                                    showsFolderSongs -> folderSongSortOptions
                                    isSongsTab && secondarySongSort != null -> songSecondaryOptions
                                    else -> persistentListOf()
                                },
                                secondarySelectedOption = if (isSongsTab) secondarySongSort else playerUiState.currentFolderSongSortOption,
                                onSecondaryOptionSelected = { option ->
                                    if (isSongsTab) playerViewModel.setSecondarySongSortOption(option)
                                    else playerViewModel.sortFolderSongs(option)
                                },
                                onSecondaryDirectionToggle = { option ->
                                    if (isSongsTab) playerViewModel.setSecondarySongSortOption(option)
                                    else playerViewModel.sortFolderSongs(option)
                                },
                                primaryTargetLabel = stringResource(
                                    if (isSongsTab) R.string.sort_primary else R.string.library_tab_folders
                                ),
                                secondaryTargetLabel = stringResource(
                                    if (isSongsTab) R.string.sort_secondary else R.string.library_tab_songs
                                ),
                                initiallyShowSecondary = showsFolderSongs &&
                                    playerUiState.currentFolder?.songs?.isNotEmpty() == true,
                                advancedSortingEnabled = if (isSongsTab) secondarySongSort != null else null,
                                onAdvancedSortingChange = { enabled ->
                                    playerViewModel.setSecondarySongSortOption(
                                        if (enabled) songSecondaryOptions.firstOrNull() else null
                                    )
                                },
                                showViewToggle = isFoldersTab,
                                viewSectionTitle = stringResource(R.string.presentation_batch_d_view_section_view),
                                viewToggleLabel = stringResource(R.string.presentation_batch_d_playlist_view),
                                viewToggleChecked = playerUiState.isFoldersPlaylistView,
                                onViewToggleChange = { isChecked ->
                                    playerViewModel.setFoldersPlaylistView(isChecked)
                                },
                                viewToggleContent = if (isAlbumTab) {
                                    {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().height(48.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val isList = playerUiState.isAlbumsListView
                                            val primaryColor = MaterialTheme.colorScheme.tertiaryContainer
                                            val onPrimaryColor = MaterialTheme.colorScheme.onTertiaryContainer
                                            val surfaceColor = MaterialTheme.colorScheme.surfaceVariant
                                            val onSurfaceColor = MaterialTheme.colorScheme.onSurfaceVariant

                                            ToggleSegmentButton(
                                                modifier = Modifier.weight(1f),
                                                active = !isList,
                                                activeColor = MaterialTheme.colorScheme.primary,
                                                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                activeCornerRadius = 32.dp,
                                                onClick = { playerViewModel.setAlbumsListView(false) },
                                                text = stringResource(R.string.presentation_batch_d_view_grid),
                                                imageVector = Icons.Rounded.ViewModule
                                            )

                                            ToggleSegmentButton(
                                                modifier = Modifier.weight(1f),
                                                active = isList,
                                                activeColor = MaterialTheme.colorScheme.primary,
                                                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                activeCornerRadius = 32.dp,
                                                onClick = { playerViewModel.setAlbumsListView(true) },
                                                text = stringResource(R.string.presentation_batch_d_view_list),
                                                imageVector = Icons.AutoMirrored.Rounded.ViewList
                                            )
                                        }
                                        if (!playerUiState.isAlbumsListView) {
                                            Spacer(modifier = Modifier.height(12.dp))
                                            com.pixel.player.presentation.components.SheetSectionLabel(
                                                stringResource(R.string.album_card_style_title)
                                            )
                                            com.pixel.player.presentation.components.ConnectedToggleButtonRow(
                                                labels = AlbumCardStyle.entries.map { stringResource(it.labelRes) }.toImmutableList(),
                                                selectedIndex = playerUiState.albumCardStyle.ordinal,
                                                onSelect = { playerViewModel.setAlbumCardStyle(AlbumCardStyle.entries[it]) },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                } else if (isGenresTab) {
                                    {
                                        val isGenreGridView by playerViewModel.isGenreGridView.collectAsStateWithLifecycle()
                                        Row(
                                            modifier = Modifier.fillMaxWidth().height(48.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            ToggleSegmentButton(
                                                modifier = Modifier.weight(1f),
                                                active = isGenreGridView,
                                                activeColor = MaterialTheme.colorScheme.primary,
                                                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                activeCornerRadius = 32.dp,
                                                onClick = { playerViewModel.setGenreGridView(true) },
                                                text = stringResource(R.string.presentation_batch_d_view_grid),
                                                imageVector = Icons.Rounded.ViewModule
                                            )

                                            ToggleSegmentButton(
                                                modifier = Modifier.weight(1f),
                                                active = !isGenreGridView,
                                                activeColor = MaterialTheme.colorScheme.primary,
                                                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                activeCornerRadius = 32.dp,
                                                onClick = { playerViewModel.setGenreGridView(false) },
                                                text = stringResource(R.string.presentation_batch_d_view_list),
                                                imageVector = Icons.AutoMirrored.Rounded.ViewList
                                            )
                                        }
                                    }
                                } else null,
                                sourceToggleContent = if (isFoldersTab && ENABLE_FOLDERS_SOURCE_TOGGLE) {
                                    {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().height(48.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val isSdAvailable = playerUiState.isSdCardAvailable
                                            ToggleSegmentButton(
                                                modifier = Modifier.weight(1f),
                                                active = playerUiState.folderSource == FolderSource.INTERNAL,
                                                activeColor = MaterialTheme.colorScheme.primary,
                                                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                activeCornerRadius = 32.dp,
                                                onClick = { playerViewModel.setFoldersSource(FolderSource.INTERNAL) },
                                                text = stringResource(R.string.presentation_batch_d_storage_internal)
                                            )
                                            ToggleSegmentButton(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .alpha(if (isSdAvailable) 1f else 0.5f),
                                                active = playerUiState.folderSource == FolderSource.SD_CARD,
                                                activeColor = MaterialTheme.colorScheme.primary,
                                                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                activeCornerRadius = 32.dp,
                                                onClick = {
                                                    if (isSdAvailable) {
                                                        playerViewModel.setFoldersSource(FolderSource.SD_CARD)
                                                    }
                                                },
                                                text = stringResource(R.string.presentation_batch_d_storage_sd_card)
                                            )
                                        }
                                        if (!playerUiState.isSdCardAvailable) {
                                            Text(
                                                text = stringResource(R.string.presentation_batch_d_sd_card_unavailable),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(top = 8.dp, start = 2.dp)
                                            )
                                        }
                                    }
                                } else null,
                                extraContent = {
                                    if (currentTabId == LibraryTabId.PLAYLISTS || (isFoldersTab && playerUiState.isFoldersPlaylistView)) {
                                        com.pixel.player.presentation.components.SheetSectionLabel(
                                            stringResource(R.string.presentation_batch_d_view_section_layout)
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val isGrid = playerUiState.isPlaylistsGridView
                                            ToggleSegmentButton(
                                                modifier = Modifier.weight(1f),
                                                active = !isGrid,
                                                activeColor = MaterialTheme.colorScheme.primary,
                                                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                activeCornerRadius = 32.dp,
                                                onClick = { playerViewModel.setPlaylistsGridView(false) },
                                                text = stringResource(R.string.presentation_batch_d_view_list),
                                                imageVector = Icons.AutoMirrored.Rounded.ViewList
                                            )
                                            ToggleSegmentButton(
                                                modifier = Modifier.weight(1f),
                                                active = isGrid,
                                                activeColor = MaterialTheme.colorScheme.primary,
                                                inactiveColor = MaterialTheme.colorScheme.surfaceVariant,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                activeCornerRadius = 32.dp,
                                                onClick = { playerViewModel.setPlaylistsGridView(true) },
                                                text = stringResource(R.string.presentation_batch_d_view_grid),
                                                imageVector = Icons.Rounded.ViewModule
                                            )
                                        }
                                        if (playerUiState.isPlaylistsGridView) {
                                            val isCompact by playerViewModel.isPlaylistsGridCompact.collectAsStateWithLifecycle()
                                            Spacer(modifier = Modifier.height(8.dp))
                                            com.pixel.player.presentation.components.LibrarySheetToggleCard(
                                                label = stringResource(R.string.playlist_grid_compact),
                                                checked = isCompact,
                                                boxBackgroundColor = if (isCompact) {
                                                    MaterialTheme.colorScheme.tertiary
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                                },
                                                boxCornerRadius = if (isCompact) 18.dp else 50.dp,
                                                onCheckedChange = playerViewModel::setPlaylistsGridCompact
                                            )
                                        }
                                    }
                                    // Genres span every source, so "cloud only" would not change that tab.
                                    if (!isFoldersTab && !isGenresTab) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        com.pixel.player.presentation.components.SheetSectionLabel(
                                            stringResource(R.string.presentation_batch_d_cloud_sources_heading)
                                        )
                                        com.pixel.player.presentation.components.LibrarySheetToggleCard(
                                            label = stringResource(R.string.presentation_batch_d_cloud_only),
                                            checked = playerUiState.hideLocalMedia,
                                            boxBackgroundColor = if (playerUiState.hideLocalMedia)
                                                MaterialTheme.colorScheme.tertiary
                                            else
                                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                            boxCornerRadius = if (playerUiState.hideLocalMedia) 18.dp else 50.dp,
                                            onCheckedChange = { playerViewModel.setHideLocalMedia(it) }
                                        )
                                    }
                                }
                            )
                        }

                        Box(modifier = Modifier.fillMaxSize()) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 8.dp),
                                pageSpacing = 0.dp,
                                beyondViewportPageCount = 1,
                                key = { it }
                            ) { page ->
                                val tabIndex = resolveTabIndex(
                                    page = page,
                                    tabCount = tabTitles.size,
                                    compactMode = isCompactNavigation
                                )
                                val tabKey = tabTitles.getOrNull(tabIndex) ?: return@HorizontalPager
                                CompositionLocalProvider(LocalTabScrollPositions provides scrollPositions.of(tabKey)) {
                                    when (tabKey.toLibraryTabIdOrNull()) {
                                        LibraryTabId.SONGS -> {
                                            // Each tab collects its own paging flow, so pages the pager has disposed stop
                                            // collecting; the flows are cachedIn the view model, so a page that comes back
                                            // starts from the cached items.
                                            val allSongsLazyPagingItems = libraryViewModel.songsPagingFlow.collectAsLazyPagingItems()
                                            LibrarySongsTab(
                                                songs = allSongsLazyPagingItems,
                                                playerViewModel = playerViewModel,
                                                bottomBarHeight = bottomBarHeightDp,
                                                onMoreOptionsClick = stableOnMoreOptionsClick,
                                                isRefreshing = isRefreshing,
                                                onRefresh = {
                                                    onRefresh()
                                                    allSongsLazyPagingItems.refresh()
                                                },
                                                isSelectionMode = isSelectionMode,
                                                selectedSongIds = selectedSongIds,
                                                onSongLongPress = onSongLongPress,
                                                onSongSelectionToggle = onSongSelectionToggle,
                                                getSelectionIndex = playerViewModel.multiSelectionStateHolder::getSelectionIndex,
                                                currentSelectedSongIds = currentSelectedSongIds,
                                                onSongDragSelectionChange = onSongDragSelectionChange,
                                                onLocateCurrentSongVisibilityChanged = { songsShowLocateButton = it },
                                                onRegisterLocateCurrentSongAction = { songsLocateAction = it },
                                                sortOption = playerUiState.currentSongSortOption,
                                                secondarySortOption = secondarySongSort,
                                                storageFilter = playerUiState.effectiveStorageFilter,
                                                hasCurrentSong = hasCurrentSong
                                            )
                                        }
                                        LibraryTabId.ALBUMS -> {
                                            val albumsLazyPagingItems = libraryViewModel.albumsPagingFlow.collectAsLazyPagingItems()

                                            val stableOnAlbumClick: (Long) -> Unit = remember(navController) {
                                                { albumId: Long ->
                                                    navController.navigateSafelyReplacing(
                                                        route = Screen.AlbumDetail.createRoute(albumId),
                                                        patternToPop = Screen.AlbumDetail.route
                                                    )
                                                }
                                            }
                                            LibraryAlbumsTab(
                                                albums = albumsLazyPagingItems,
                                                isActivePage = pagerState.settledPage == page,
                                                playerViewModel = playerViewModel,
                                                bottomBarHeight = bottomBarHeightDp,
                                                isListView = playerUiState.isAlbumsListView,
                                                cardStyle = playerUiState.albumCardStyle,
                                                currentAlbumSortOption = playerUiState.currentAlbumSortOption,
                                                onAlbumClick = stableOnAlbumClick,
                                                isRefreshing = isRefreshing,
                                                onRefresh = onRefresh,
                                                isSelectionMode = isAlbumSelectionMode,
                                                selectedAlbumIds = selectedAlbumIds,
                                                onAlbumLongPress = onAlbumLongPress,
                                                onAlbumSelectionToggle = onAlbumSelectionToggle,
                                                getSelectionIndex = getAlbumSelectionIndex,
                                                storageFilter = playerUiState.effectiveStorageFilter
                                            )
                                        }

                                        LibraryTabId.ARTISTS -> {
                                            val artistsLazyPagingItems = libraryViewModel.artistsPagingFlow.collectAsLazyPagingItems()

                                            LibraryArtistsTab(
                                                artists = artistsLazyPagingItems,
                                                isActivePage = pagerState.settledPage == page,
                                                findImages = libraryViewModel::findArtistImages,
                                                playerViewModel = playerViewModel,
                                                bottomBarHeight = bottomBarHeightDp,
                                                currentArtistSortOption = playerUiState.currentArtistSortOption,
                                                onArtistClick = { artistId ->
                                                    navController.navigateSafelyReplacing(
                                                        route = Screen.ArtistDetail.createRoute(artistId),
                                                        patternToPop = Screen.ArtistDetail.route
                                                    )
                                                },
                                                isRefreshing = isRefreshing,
                                                onRefresh = onRefresh,
                                                isSelectionMode = isArtistSelectionMode,
                                                selectedArtistIds = selectedArtistIds,
                                                onArtistLongPress = onArtistLongPress,
                                                onArtistSelectionToggle = onArtistSelectionToggle,
                                                getSelectionIndex = getArtistSelectionIndex,
                                                storageFilter = playerUiState.effectiveStorageFilter
                                            )
                                        }

                                        LibraryTabId.PLAYLISTS -> {
                                            LibraryPlaylistsTab(
                                                playlistUiState = playlistUiState,
                                                filteredPlaylists = visiblePlaylists,
                                                navController = navController,
                                                playerViewModel = playerViewModel,
                                                bottomBarHeight = bottomBarHeightDp,
                                                isRefreshing = isRefreshing,
                                                onRefresh = onRefresh,
                                                isSelectionMode = isPlaylistSelectionMode,
                                                selectedPlaylistIds = selectedPlaylistIds,
                                                onPlaylistLongPress = onPlaylistLongPress,
                                                onPlaylistSelectionToggle = onPlaylistSelectionToggle,
                                                onPlaylistOptionsClick = { showPlaylistMultiSelectionSheet = true },
                                                isGridView = playerUiState.isPlaylistsGridView,
                                                onCreatePlaylist = openNewPlaylist
                                            )
                                        }

                                        LibraryTabId.LIKED -> {
                                            val favoritePagingItems = libraryViewModel.favoritesPagingFlow.collectAsLazyPagingItems()
                                            LibraryFavoritesTab(
                                                favoriteSongs = favoritePagingItems,
                                                playerViewModel = playerViewModel,
                                                bottomBarHeight = bottomBarHeightDp,
                                                onMoreOptionsClick = stableOnMoreOptionsClick,
                                                isRefreshing = isRefreshing,
                                                onRefresh = {
                                                    onRefresh()
                                                    favoritePagingItems.refresh()
                                                },
                                                isSelectionMode = isSelectionMode,
                                                selectedSongIds = selectedSongIds,
                                                onSongLongPress = onSongLongPress,
                                                onSongSelectionToggle = onSongSelectionToggle,
                                                getSelectionIndex = playerViewModel.multiSelectionStateHolder::getSelectionIndex,
                                                currentSelectedSongIds = currentSelectedSongIds,
                                                onSongDragSelectionChange = onSongDragSelectionChange,
                                                sortOption = playerUiState.currentFavoriteSortOption,
                                                onLocateCurrentSongVisibilityChanged = { likedShowLocateButton = it },
                                                onRegisterLocateCurrentSongAction = { likedLocateAction = it },
                                                storageFilter = playerUiState.effectiveStorageFilter,
                                                hasCurrentSong = hasCurrentSong
                                            )
                                        }

                                        LibraryTabId.FOLDERS -> {
                                            val folders = playerUiState.musicFolders
                                            val currentFolder = playerUiState.currentFolder
                                            val isLoading = playerUiState.isLoadingLibraryCategories
                                            val defaultFolderName = stringResource(R.string.presentation_batch_d_folder_name_fallback)

                                            LibraryFoldersTab(
                                                folders = folders,
                                                currentFolder = currentFolder,
                                                isLoading = isLoading,
                                                bottomBarHeight = bottomBarHeightDp,
                                                playerViewModel = playerViewModel,
                                                onNavigateBack = { playerViewModel.navigateBackFolder() },
                                                onFolderClick = { folderPath -> playerViewModel.navigateToFolder(folderPath) },
                                                onFolderAsPlaylistClick = { folder ->
                                                    navController.navigateSafelyReplacing(
                                                        route = Screen.PlaylistDetail.createRoute(
                                                            PlaylistViewModel.FOLDER_PLAYLIST_PREFIX + folder.path
                                                        ),
                                                        patternToPop = Screen.PlaylistDetail.route
                                                    )
                                                },
                                                onPlaySong = { song, queue ->
                                                    playerViewModel.onSongListTap(
                                                        song,
                                                        queue,
                                                        currentFolder?.name ?: defaultFolderName,
                                                        source = currentFolder?.let {
                                                            PlaybackQueueSource.Folder(it.path)
                                                        }
                                                    )
                                                },
                                                onMoreOptionsClick = stableOnMoreOptionsClick,
                                                isPlaylistView = playerUiState.isFoldersPlaylistView,
                                                isPlaylistGridView = playerUiState.isPlaylistsGridView,
                                                isPlaylistGridCompact = playerViewModel.isPlaylistsGridCompact
                                                    .collectAsStateWithLifecycle().value,
                                                currentSortOption = playerUiState.currentFolderSortOption,
                                                songSortOption = playerUiState.currentFolderSongSortOption,
                                                isRefreshing = isRefreshing,
                                                onRefresh = onRefresh,
                                                isSelectionMode = isSelectionMode,
                                                selectedSongIds = selectedSongIds,
                                                onSongLongPress = onSongLongPress,
                                                onSongSelectionToggle = onSongSelectionToggle,
                                                getSelectionIndex = playerViewModel.multiSelectionStateHolder::getSelectionIndex,
                                                currentSelectedSongIds = currentSelectedSongIds,
                                                onSongDragSelectionChange = onSongDragSelectionChange,
                                                onLocateCurrentSongVisibilityChanged = { foldersShowLocateButton = it },
                                                onRegisterLocateCurrentSongAction = { foldersLocateAction = it },
                                                pendingLocatePath = pendingFoldersLocatePath,
                                                onClearPendingLocate = { pendingFoldersLocatePath = null },
                                                onRequestCrossFolderLocate = { folderPath ->
                                                    pendingFoldersLocatePath = folderPath
                                                    playerViewModel.navigateToFolder(folderPath)
                                                }
                                            )
                                        }

                                        LibraryTabId.GENRES -> {
                                            val libraryGenres by playerViewModel.libraryGenres.collectAsStateWithLifecycle()
                                            val stableOnGenreClick: (Genre) -> Unit = remember(navController) {
                                                { genre: Genre ->
                                                    navController.navigateSafelyReplacing(
                                                        route = Screen.GenreDetail.createRoute(genre.id),
                                                        patternToPop = Screen.GenreDetail.route
                                                    )
                                                }
                                            }
                                            LibraryGenresTab(
                                                state = libraryGenres,
                                                playerViewModel = playerViewModel,
                                                bottomBarHeight = bottomBarHeightDp,
                                                onGenreClick = stableOnGenreClick,
                                                isRefreshing = isRefreshing,
                                                onRefresh = onRefresh,
                                                isSelectionMode = isGenreSelectionMode,
                                                selectedGenreIds = selectedGenreIds,
                                                onGenreLongPress = onGenreLongPress,
                                                onGenreSelectionToggle = toggleGenreSelection,
                                                getSelectionIndex = getGenreSelectionIndex
                                            )
                                        }

                                        null -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (bottomGradientHeight > 0.dp) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .height(bottomGradientHeight)
                        .mainScreenBottomGradientLayer(navBarLayout)
                        .background(
                            brush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.2f to Color.Transparent,
                                    0.8f to MaterialTheme.colorScheme.surfaceContainerLowest,
                                    1.0f to MaterialTheme.colorScheme.surfaceContainerLowest
                                )
                            )
                        )
                )
            }
            val playlistsFabSongPresent by remember(playerViewModel) {
                playerViewModel.stablePlayerState
                    .map { it.currentSong != null }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = false)
            val hasExportablePlaylists by remember(playlistViewModel) {
                playlistViewModel.uiState
                    .map { state -> state.playlists.isNotEmpty() }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = false)
            LibraryPlaylistsFabMenu(
                visible = visibleCurrentTabId == LibraryTabId.PLAYLISTS && !isPlaylistSelectionMode,
                backCoordinator = playerViewModel.playerSheetBackCoordinator,
                canExport = hasExportablePlaylists,
                onNewPlaylist = openNewPlaylist,
                onSmartMix = { smartMixViewModel.open(SmartMixTarget.Library) },
                onImportM3u = { m3uImportLauncher.launch(PLAYLIST_FILE_MIME_TYPES) },
                onImportList = { navController.navigateSafely(Screen.PlaylistImport.route) },
                onExportAll = {
                    playlistViewModel.exportPlaylistsAsM3u(playlistViewModel.uiState.value.playlists.map { it.id })
                },
                menuPadding = PaddingValues(
                    end = 4.dp,
                    // Beside the rail there is no bottom bar, but the gesture bar still is.
                    bottom = maxOf(bottomBarHeightDp, systemNavBarInset) +
                        if (playlistsFabSongPresent) MiniPlayerHeight else 0.dp
                )
            )
        }
    }



    PlaylistCreationTypeDialog(
        visible = showPlaylistCreationTypeDialog,
        onDismiss = { showPlaylistCreationTypeDialog = false },
        onManualSelected = {
            showPlaylistCreationTypeDialog = false
            createPlaylistOnServer = false
            createPlaylistOnJellyfin = false
            showCreatePlaylistDialog = true
        },
        onSmartMixSelected = {
            showPlaylistCreationTypeDialog = false
            smartMixViewModel.open(SmartMixTarget.Library)
        },
        onImportListSelected = {
            showPlaylistCreationTypeDialog = false
            navController.navigateSafely(Screen.PlaylistImport.route)
        },
        onServerSelected = if (canCreateServerPlaylists) {
            {
                showPlaylistCreationTypeDialog = false
                createPlaylistOnServer = true
                createPlaylistServerAccountId = null
                createPlaylistOnJellyfin = false
                showCreatePlaylistDialog = true
            }
        } else {
            null
        },
        serverAccounts = serverPlaylistAccounts.map { account ->
            account.id to stringResource(R.string.navidrome_accounts_source_badge, account.displayName, account.serverHost)
        },
        onServerAccountSelected = { accountId ->
            showPlaylistCreationTypeDialog = false
            createPlaylistOnServer = true
            createPlaylistServerAccountId = accountId
            createPlaylistOnJellyfin = false
            showCreatePlaylistDialog = true
        },
        onJellyfinSelected = if (canCreateJellyfinPlaylists) {
            {
                showPlaylistCreationTypeDialog = false
                createPlaylistOnServer = false
                createPlaylistOnJellyfin = true
                showCreatePlaylistDialog = true
            }
        } else {
            null
        }
    )

    CreatePlaylistDialog(
        visible = showCreatePlaylistDialog,
        isCreating = playlistCreation == PlaylistCreation.SAVING,
        onDismiss = { showCreatePlaylistDialog = false },
        onCreate = { name, imageUri, color, icon, songIds, cropScale, cropPanX, cropPanY, shapeType, d1, d2, d3, d4, smartRuleKey ->
            playlistViewModel.createPlaylist(
                name = name,
                coverImageUri = imageUri,
                coverColor = color,
                coverIcon = icon,
                songIds = songIds,
                cropScale = cropScale,
                cropPanX = cropPanX,
                cropPanY = cropPanY,
                isQueueGenerated = false,
                coverShapeType = shapeType,
                coverShapeDetail1 = d1,
                coverShapeDetail2 = d2,
                coverShapeDetail3 = d3,
                coverShapeDetail4 = d4,
                smartRuleKey = smartRuleKey,
                onServer = createPlaylistOnServer,
                onJellyfin = createPlaylistOnJellyfin,
                serverAccountId = createPlaylistServerAccountId
            )
        }
    )


    if (showSongInfoBottomSheet && selectedSongForInfo != null) {
        val currentSong = selectedSongForInfo
        val isFavorite = remember(currentSong?.id, favoriteIds) { derivedStateOf { currentSong?.let {
            favoriteIds.contains(
                it.id)
        } } }.value ?: false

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
                    playerViewModel.sendToast(context.getString(R.string.toast_added_to_queue))
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(currentSong)
                    showSongInfoBottomSheet = false
                    playerViewModel.sendToast(context.getString(R.string.toast_playing_next))
                },
                onAddToPlayList = {
                    playlistSheetSongs = persistentListOf(currentSong)
                    showPlaylistBottomSheet = true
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
                removeFromListTrigger = {},
                songInfoViewModel = hiltViewModel<SongInfoBottomSheetViewModel>()
            )
        }
    }

    if (showPlaylistBottomSheet) {
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = playlistSheetSongs,
            onDismiss = { showPlaylistBottomSheet = false },
            bottomBarHeight = bottomBarHeightDp,
            playerViewModel = playerViewModel,
        )
    }

    val clearResolvedCategorySelection: () -> Unit = {
        selectedAlbums = persistentListOf()
        selectedArtists = persistentListOf()
    }

    if (showGenreMultiSelectionSheet && selectedGenres.isNotEmpty()) {
        val noPlayableGenreSongsMessage = stringResource(R.string.player_no_playable_songs_in_genres)
        val clearGenreSelection = {
            selectedGenres = persistentListOf()
            showGenreMultiSelectionSheet = false
        }
        GenreMultiSelectionOptionSheet(
            selectedGenres = selectedGenres,
            onDismiss = { showGenreMultiSelectionSheet = false },
            onPlay = {
                playerViewModel.playSelectedGenres(selectedGenres)
                clearGenreSelection()
            },
            onPlayNext = {
                playerViewModel.addSelectedGenresAsNext(selectedGenres)
                clearGenreSelection()
            },
            onAddToQueue = {
                playerViewModel.addSelectedGenresToQueue(selectedGenres)
                clearGenreSelection()
            },
            onPlayLast = {
                playerViewModel.addSelectedGenresLast(selectedGenres)
                clearGenreSelection()
            },
            onAddToPlaylist = {
                val genresToResolve = selectedGenres
                clearGenreSelection()
                scope.launch {
                    val songs = playerViewModel.getSongsForGenres(genresToResolve)
                    if (songs.isNotEmpty()) {
                        playlistSheetSongs = songs.toImmutableList()
                        showPlaylistBottomSheet = true
                    } else {
                        playerViewModel.sendToast(noPlayableGenreSongsMessage)
                    }
                }
            }
        )
    }

    if (showMultiSelectionSheet && selectedSongs.isNotEmpty()) {
        MultiSelectionBottomSheet(
            selectedSongs = selectedSongs,
            favoriteSongIds = favoriteIds,
            onDismiss = { showMultiSelectionSheet = false },
            onPlayAll = {
                playerViewModel.playSelectedSongs(selectedSongs)
                clearResolvedCategorySelection()
                showMultiSelectionSheet = false
            },
            onAddToQueue = {
                playerViewModel.addSelectedToQueue(selectedSongs)
                clearResolvedCategorySelection()
                showMultiSelectionSheet = false
            },
            onPlayNext = {
                playerViewModel.addSelectedAsNext(selectedSongs)
                clearResolvedCategorySelection()
                showMultiSelectionSheet = false
            },
            onPlayLast = {
                playerViewModel.addSelectedLast(selectedSongs)
                clearResolvedCategorySelection()
                showMultiSelectionSheet = false
            },
            onAddToPlaylist = {
                playlistSheetSongs = selectedSongs
                clearResolvedCategorySelection()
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
                clearResolvedCategorySelection()
                showMultiSelectionSheet = false
            },
            onShareAll = {
                playerViewModel.shareSelectedAsZip(selectedSongs)
                clearResolvedCategorySelection()
                showMultiSelectionSheet = false
            },
            onDownloadAll = {
                cloudDownloadsViewModel.downloadSelected(selectedSongs)
                multiSelectionState.clearSelection()
                clearResolvedCategorySelection()
                showMultiSelectionSheet = false
            },
            onDeleteAll = { deleteActivity ->
                playerViewModel.deleteSelectedFromDevice(deleteActivity, selectedSongs) { deleted ->
                    if (deleted) clearResolvedCategorySelection()
                }
            },
            onHideAll = {
                playerViewModel.hideSongs(selectedSongs)
                clearResolvedCategorySelection()
            },
            onBatchEdit = {
                showMultiSelectionSheet = false
                showBatchEditSheet = true
            },
            homePin = remember(selectedAlbums) {
                selectedAlbums.singleOrNull()?.let { HomePin.Album(it.id) }
            }
        )
    }

    if (showPlaylistMultiSelectionSheet && selectedPlaylists.isNotEmpty()) {
        val activity = context as? android.app.Activity

        PlaylistMultiSelectionBottomSheet(
            selectedPlaylists = selectedPlaylists,
            onDismiss = {
                showPlaylistMultiSelectionSheet = false
            },
            onDeleteAll = {
                // Keep the selection until the deletion is confirmed, so Cancel leaves it as it was.
                pendingDeletePlaylistIds = selectedPlaylistIds.toList()
                showPlaylistMultiSelectionSheet = false
                showDeletePlaylistConfirmation = true
            },
            onExportAll = {
                playlistViewModel.exportPlaylistsAsM3u(selectedPlaylistIds.toList())
                showPlaylistMultiSelectionSheet = false
                playlistMultiSelectionState.clearSelection()
            },
            onMergeAll = {
                pendingMergePlaylistIds = selectedPlaylistIds.toList()
                showMergePlaylistDialog = true
                showPlaylistMultiSelectionSheet = false
            },
            onShareAll = {
                activity?.let {
                    playlistViewModel.shareSelectedPlaylistsAsZip(selectedPlaylistIds.toList(), it)
                }
                showPlaylistMultiSelectionSheet = false
                playlistMultiSelectionState.clearSelection()
            }
        )
    }

    if (showTabSwitcherSheet) {
        LibraryTabSwitcherSheet(
            tabs = tabTitles,
            currentIndex = currentTabIndex,
            onTabSelected = { index ->
                scope.launch {
                    pagerState.animateScrollToPage(
                        targetPageForTabIndex(
                            currentPage = pagerState.currentPage,
                            targetTabIndex = index,
                            tabCount = tabTitles.size,
                            compactMode = isCompactNavigation
                        )
                    )
                }
                showTabSwitcherSheet = false
            },
            onEditClick = {
                showTabSwitcherSheet = false
                showReorderTabsSheet = true
            },
            onDismiss = { showTabSwitcherSheet = false }
        )
    }

    when (customOrderTab) {
        LibraryTabId.PLAYLISTS -> PlaylistsCustomOrderSheet(
            playlistViewModel = playlistViewModel,
            playerViewModel = playerViewModel,
            onDismiss = { customOrderTab = null }
        )
        LibraryTabId.LIKED -> LikedSongsCustomOrderSheet(
            playerViewModel = playerViewModel,
            onDismiss = { customOrderTab = null }
        )
        else -> Unit
    }

    if (showReorderTabsSheet) {
        ReorderTabsSheet(
            tabs = tabTitles,
            onReorder = { newOrder ->
                playerViewModel.saveLibraryTabsOrder(newOrder)
            },
            onReset = {
                playerViewModel.resetLibraryTabsOrder()
            },
            onDismiss = { showReorderTabsSheet = false }
        )
    }

    if (showDeletePlaylistConfirmation && pendingDeletePlaylistIds.isNotEmpty()) {
        DeletePlaylistsConfirmationDialog(
            count = pendingDeletePlaylistIds.size,
            onConfirm = {
                playlistViewModel.deletePlaylistsInBatch(pendingDeletePlaylistIds)
                playlistMultiSelectionState.clearSelection()
                showDeletePlaylistConfirmation = false
                pendingDeletePlaylistIds = emptyList()
            },
            onDismiss = {
                showDeletePlaylistConfirmation = false
                pendingDeletePlaylistIds = emptyList()
            }
        )
    }

    if (showMergePlaylistDialog && pendingMergePlaylistIds.isNotEmpty()) {
        MergePlaylistsDialog(
            count = pendingMergePlaylistIds.size,
            onConfirm = { name ->
                playlistViewModel.mergePlaylistsIntoOne(pendingMergePlaylistIds, name)
                playlistMultiSelectionState.clearSelection()
                showMergePlaylistDialog = false
                pendingMergePlaylistIds = emptyList()
            },
            onDismiss = {
                showMergePlaylistDialog = false
                pendingMergePlaylistIds = emptyList()
            }
        )
    }

    EditMultipleSongsSheet(
        visible = showBatchEditSheet && selectedSongs.isNotEmpty(),
        songs = selectedSongs,
        onDismiss = { showBatchEditSheet = false },
        onSave = { songs, changes ->
            playerViewModel.saveBatchMetadata(songs, changes) {
                multiSelectionState.clearSelection()
                clearResolvedCategorySelection()
            }
        }
    )
}

@Composable
private fun CompactLibraryPagerIndicator(
    currentIndex: Int,
    pageCount: Int,
    modifier: Modifier = Modifier
) {
    if (pageCount <= 1) return

    val safeIndex = positiveMod(currentIndex, pageCount)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(pageCount) { index ->
            val selected = index == safeIndex
            val width by animateDpAsState(
                targetValue = if (selected) 22.dp else 10.dp,
                label = "LibraryCompactPagerIndicatorWidth"
            )
            val alpha by animateFloatAsState(
                targetValue = if (selected) 1f else 0.35f,
                label = "LibraryCompactPagerIndicatorAlpha"
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .height(4.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha))
            )
        }
    }
}

private const val LIBRARY_UP_TO_DATE_VISIBLE_MS = 1_800L

/**
 * Compact library header title. Measures the localized tab name and compresses it into the space
 * left by the header actions by animating the variable font width axis, weight, horizontal scale
 * and letter spacing, so long translations still fit on one line. Tapping opens the tab switcher,
 * swiping horizontally moves between tabs.
 */
@OptIn(ExperimentalTextApi::class)
@Composable
private fun LibraryNavigationCompactTitle(
    modifier: Modifier = Modifier,
    title: String,
    pageIndex: Int,
    onClick: () -> Unit,
    onSwipeToNext: () -> Unit,
    onSwipeToPrevious: () -> Unit
) {
    // The pages follow the finger, which moves right for the next one in right-to-left languages.
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Nudges the baseline so the title lines up with the header action buttons.
    val verticalOffset = 2.dp

    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    var availableWidthPx by remember { mutableIntStateOf(0) }

    val rondValue = 46f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .onSizeChanged { availableWidthPx = it.width }
            .pointerInput(onClick) {
                detectTapGestures(onTap = { onClick() })
            }
            .pointerInput(isRtl) {
                var totalDrag = 0f
                val swipeThresholdPx = 50.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { totalDrag = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        totalDrag += dragAmount
                        change.consume()
                    },
                    onDragEnd = {
                        val towardsNext = if (isRtl) totalDrag else -totalDrag
                        if (towardsNext > swipeThresholdPx) {
                            onSwipeToNext()
                        } else if (towardsNext < -swipeThresholdPx) {
                            onSwipeToPrevious()
                        }
                        totalDrag = 0f
                    },
                    onDragCancel = { totalDrag = 0f }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val availableWidth = if (availableWidthPx > 0) {
            with(density) { availableWidthPx.toDp() }
        } else {
            400.dp
        }

        val displayedTitle = remember(title) {
            title.replaceFirstChar { char ->
                if (char.isLowerCase()) char.titlecase(Locale.getDefault()) else char.toString()
            }
        }

        val baseTextStyle = remember {
            TextStyle(
                fontFamily = FontFamily(
                    Font(
                        resId = R.font.gflex_variable,
                        variationSettings = FontVariation.Settings(
                            FontVariation.weight(800),
                            FontVariation.width(LibraryCompactTitleWidthMax),
                            FontVariation.slant(-10f),
                            FontVariation.Setting("ROND", rondValue),
                            FontVariation.Setting("XTRA", 520f),
                            FontVariation.Setting("YOPQ", 90f),
                            FontVariation.Setting("YTLC", 505f)
                        )
                    )
                ),
                fontSize = 40.sp,
                lineHeight = 40.sp,
                letterSpacing = (-0.2).sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.None
                )
            )
        }.withTitleFont()

        val idealTextWidth = remember(displayedTitle, baseTextStyle) {
            with(density) {
                textMeasurer.measure(
                    text = AnnotatedString(displayedTitle),
                    style = baseTextStyle,
                    maxLines = 1,
                    softWrap = false
                ).size.width.toDp()
            }
        }

        val safetyPadding = 24.dp
        val maxAllowedWidth = (availableWidth - safetyPadding).coerceAtLeast(0.dp)

        val widthCompressionRatio = if (idealTextWidth.value > 0f) {
            (maxAllowedWidth.value / idealTextWidth.value).coerceIn(0f, 1f)
        } else {
            1f
        }

        // Keep a 10% margin of safety: font variation rounding can otherwise trip the ellipsis
        // before the text has actually run out of room.
        val conservativeRatio = (widthCompressionRatio * 0.9f).coerceIn(0f, 1f)

        val targetWidthAxis = if (conservativeRatio >= 0.3f) {
            LibraryCompactTitleWidthMin +
                    (LibraryCompactTitleWidthMax - LibraryCompactTitleWidthMin) *
                    ((conservativeRatio - 0.3f) / 0.7f)
        } else {
            LibraryCompactTitleWidthMin
        }
        val targetWeight = remember(conservativeRatio) {
            if (conservativeRatio < 0.3f) {
                val ratio = (conservativeRatio / 0.3f).coerceIn(0f, 1f)
                200 + (600 * ratio).toInt()
            } else {
                800
            }
        }

        // A chosen title font has one width, so a long name gets smaller instead of narrower.
        val chosenFontScale = if (chosenTitleFontFace() != null && idealTextWidth > 0.dp) {
            ((availableWidth - LibraryCompactTitlePadding) / idealTextWidth).coerceIn(0.35f, 1f)
        } else {
            null
        }

        val targetFontSize = remember(conservativeRatio, chosenFontScale) {
            if (chosenFontScale != null) {
                (40f * chosenFontScale).sp
            } else if (conservativeRatio < 0.4f) {
                val ratio = (conservativeRatio / 0.4f).coerceIn(0f, 1f)
                (14f + (26f * ratio)).sp
            } else {
                40.sp
            }
        }

        val targetScaleX = remember(conservativeRatio, chosenFontScale) {
            if (chosenFontScale == null && conservativeRatio < 0.3f) {
                0.5f + 0.5f * (conservativeRatio / 0.3f)
            } else {
                1f
            }
        }
        val targetLetterSpacing = remember(conservativeRatio, chosenFontScale) {
            if (chosenFontScale != null) {
                (-0.2f * chosenFontScale).sp
            } else if (conservativeRatio < 1f) {
                (-0.2 - (1.3 * (1f - conservativeRatio))).sp
            } else {
                (-0.2).sp
            }
        }

        val titleColor = MaterialTheme.colorScheme.onPrimaryContainer
        // Not animated: every width is a typeface of its own, made on the main thread.
        val quantizedWidthAxis = kotlin.math.round(targetWidthAxis)
        val variableFontFamily = remember(targetWeight, quantizedWidthAxis) {
            FontFamily(
                Font(
                    resId = R.font.gflex_variable,
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(targetWeight),
                        FontVariation.width(quantizedWidthAxis),
                        FontVariation.slant(-10f),
                        FontVariation.Setting("ROND", rondValue),
                        FontVariation.Setting("XTRA", 520f),
                        FontVariation.Setting("YOPQ", 90f),
                        FontVariation.Setting("YTLC", 505f)
                    )
                )
            )
        }
        val finalTextStyle = remember(
            variableFontFamily,
            targetFontSize,
            targetLetterSpacing,
            titleColor
        ) {
            TextStyle(
                fontFamily = variableFontFamily,
                fontSize = targetFontSize,
                lineHeight = targetFontSize,
                letterSpacing = targetLetterSpacing,
                color = titleColor,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.None
                )
            )
        }.withTitleFont()

        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { androidx.compose.ui.unit.IntOffset(0, verticalOffset.roundToPx()) }
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                AnimatedContent(
                    targetState = LibraryCompactTitle(pageIndex, displayedTitle, finalTextStyle, targetScaleX),
                    contentKey = { it.pageIndex to it.text },
                    transitionSpec = {
                        val towards = if (targetState.pageIndex >= initialState.pageIndex) {
                            SlideDirection.Start
                        } else {
                            SlideDirection.End
                        }
                        (slideIntoContainer(towards) + fadeIn(animationSpec = tween(220))) togetherWith
                            (slideOutOfContainer(towards) + fadeOut(animationSpec = tween(220)))
                    },
                    contentAlignment = Alignment.CenterStart,
                    label = "LibraryHeaderTitleAnimation"
                ) { shown ->
                    Text(
                        text = shown.text,
                        modifier = Modifier
                            .graphicsLayer {
                                this.scaleX = shown.scaleX
                                this.transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .padding(horizontal = 6.dp),
                        style = shown.style,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** A tab's name in the font that fits it, which it keeps while it slides out. */
private data class LibraryCompactTitle(
    val pageIndex: Int,
    val text: String,
    val style: TextStyle,
    val scaleX: Float
)

private const val LibraryCompactTitleWidthMin = 1f
private const val LibraryCompactTitleWidthMax = 100f

/** What surrounds the header title in its pill, and a little for rounding. */
private val LibraryCompactTitlePadding = 30.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTabSwitcherSheet(
    tabs: ImmutableList<String>,
    currentIndex: Int,
    onTabSelected: (Int) -> Unit,
    onEditClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            SheetTitle(
                text = stringResource(R.string.presentation_batch_d_library_tabs_sheet_title),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 4.dp)
            )
            Text(
                text = stringResource(R.string.presentation_batch_d_library_tabs_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp)
            )

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp)
            ) {
                itemsIndexed(
                    items = tabs,
                    key = { index, tab -> "$tab-$index" },
                    contentType = { _, _ -> "library_tab_item" }
                ) { index, rawId ->
                    val tabId = rawId.toLibraryTabIdOrNull() ?: return@itemsIndexed
                    LibraryTabGridItem(
                        tabId = tabId,
                        isSelected = index == currentIndex,
                        onClick = { sheetCloser.close { onTabSelected(index) } }
                    )
                }

                item(
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "reorder_tabs_action"
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp, max = 60.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { sheetCloser.close(onEditClick) },
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            ),
                            modifier = Modifier
                                .fillMaxHeight()
                                .align(Alignment.CenterEnd)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(stringResource(R.string.presentation_batch_d_reorder_tabs_label))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryTabGridItem(
    tabId: LibraryTabId,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val iconContainer = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer
    val textColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = containerColor,
        tonalElevation = if (isSelected) 6.dp else 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(iconContainer.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = tabId.iconRes()),
                    contentDescription = stringResource(tabId.titleRes),
                    tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            Text(
                text = tabId.displayTitle(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = textColor
            )
        }
    }
}

private fun positiveMod(value: Int, mod: Int): Int {
    if (mod <= 0) return 0
    return ((value % mod) + mod) % mod
}

internal fun infinitePagerInitialPage(tabCount: Int, selectedTabIndex: Int): Int {
    if (tabCount <= 1) return 0
    val midpoint = Int.MAX_VALUE / 2
    val aligned = midpoint - positiveMod(midpoint, tabCount)
    return aligned + positiveMod(selectedTabIndex, tabCount)
}

/**
 * The page that shows the tab of [currentPage] once [previousTabs] have become [tabs]. If that tab
 * is gone, the one that took its place.
 */
internal fun pageAfterTabsChanged(
    currentPage: Int,
    previousTabs: List<String>,
    tabs: List<String>,
    compactMode: Boolean
): Int {
    val previousIndex = resolveTabIndex(currentPage, previousTabs.size, compactMode)
    val index = tabs.indexOf(previousTabs.getOrNull(previousIndex)).takeIf { it >= 0 }
        ?: previousIndex.coerceAtMost(tabs.lastIndex).coerceAtLeast(0)
    return if (compactMode) infinitePagerInitialPage(tabs.size, index) else index
}

private fun resolveTabIndex(page: Int, tabCount: Int, compactMode: Boolean): Int {
    if (tabCount <= 0) return 0
    return if (compactMode) positiveMod(page, tabCount) else page.coerceIn(0, tabCount - 1)
}

/** The tab stored at [index], or [fallback] when the index or the stored identifier is unknown. */
internal fun resolveVisibleLibraryTabId(
    tabs: List<String>,
    index: Int,
    fallback: LibraryTabId
): LibraryTabId = tabs.getOrNull(index)?.toLibraryTabIdOrNull() ?: fallback

private fun targetPageForTabIndex(
    currentPage: Int,
    targetTabIndex: Int,
    tabCount: Int,
    compactMode: Boolean
): Int {
    if (tabCount <= 0) return 0
    val safeTarget = positiveMod(targetTabIndex, tabCount)
    if (!compactMode) return safeTarget

    val currentBase = currentPage - positiveMod(currentPage, tabCount)
    val candidate = currentBase + safeTarget
    val prevCandidate = candidate - tabCount
    val nextCandidate = candidate + tabCount

    return listOf(prevCandidate, candidate, nextCandidate)
        .minByOrNull { abs(it - currentPage) }
        ?: candidate
}

private fun LibraryTabId.iconRes(): Int = when (this) {
    LibraryTabId.SONGS -> R.drawable.rounded_music_note_24
    LibraryTabId.ALBUMS -> R.drawable.rounded_album_24
    LibraryTabId.ARTISTS -> R.drawable.rounded_artist_24
    LibraryTabId.PLAYLISTS -> R.drawable.rounded_playlist_play_24
    LibraryTabId.FOLDERS -> R.drawable.rounded_folder_24
    LibraryTabId.LIKED -> R.drawable.round_favorite_24
    LibraryTabId.GENRES -> R.drawable.rounded_category_24
}

@Composable
private fun LibraryTabId.displayTitle(): String = stringResource(titleRes)

internal fun resolveFolderNavigationDirection(initialPath: String?, targetPath: String?): Int =
    when {
        initialPath == targetPath -> FOLDER_NAVIGATION_FORWARD
        initialPath == null && targetPath != null -> FOLDER_NAVIGATION_FORWARD
        initialPath != null && targetPath == null -> FOLDER_NAVIGATION_BACKWARD
        initialPath != null && targetPath != null && isDescendantFolderPath(initialPath, targetPath) -> FOLDER_NAVIGATION_FORWARD
        initialPath != null && targetPath != null && isDescendantFolderPath(targetPath, initialPath) -> FOLDER_NAVIGATION_BACKWARD
        else -> FOLDER_NAVIGATION_FORWARD
    }

private fun isDescendantFolderPath(ancestorPath: String, candidatePath: String): Boolean {
    // These are Android storage paths, including when unit tests run on a Windows host.
    val normalizedAncestor = ancestorPath.trimEnd('/')
    val normalizedCandidate = candidatePath.trimEnd('/')
    if (normalizedAncestor == normalizedCandidate) return false
    return normalizedCandidate.startsWith("$normalizedAncestor/")
}

internal fun isSongParentInFolderScope(
    songParentPath: String?,
    currentFolderPath: String?,
    rootFolders: List<MusicFolder>
): Boolean {
    if (songParentPath == null) return false
    // The entry for songs directly in the storage root sits next to the folders in it.
    fun isStorageRootEntry(folderPath: String): Boolean =
        rootFolders.any { isDescendantFolderPath(folderPath, it.path) }
    fun containsSongParent(folderPath: String): Boolean =
        folderPath.trimEnd('/') == songParentPath.trimEnd('/') ||
            (isDescendantFolderPath(folderPath, songParentPath) && !isStorageRootEntry(folderPath))

    return currentFolderPath?.let(::containsSongParent)
        ?: rootFolders.any { containsSongParent(it.path) }
}

/**
 * The folder a navigation destination shows; [destinationPath] is null for the root. A destination
 * that is sliding out keeps [rememberedFolder], the folder it was opened for, instead of switching
 * to the one being navigated to.
 */
internal fun resolveFolderDestination(
    destinationPath: String?,
    currentFolder: MusicFolder?,
    rememberedFolder: MusicFolder?
): MusicFolder? = when {
    destinationPath == null -> null
    currentFolder?.path == destinationPath -> currentFolder
    else -> rememberedFolder
}

/** Whether the item at [index] is on screen, or null while the list has not been laid out yet. */
internal fun isLocateTargetVisible(visibleItems: List<LazyListItemInfo>, index: Int): Boolean? =
    if (visibleItems.isEmpty()) null else visibleItems.any { it.index == index }

@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryFoldersTab(
    folders: ImmutableList<MusicFolder>,
    currentFolder: MusicFolder?,
    isLoading: Boolean,
    onNavigateBack: () -> Unit,
    onFolderClick: (String) -> Unit,
    onFolderAsPlaylistClick: (MusicFolder) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    playerViewModel: PlayerViewModel,
    bottomBarHeight: Dp,
    onMoreOptionsClick: (Song) -> Unit,
    isPlaylistView: Boolean = false,
    isPlaylistGridView: Boolean = false,
    isPlaylistGridCompact: Boolean = false,
    currentSortOption: SortOption = SortOption.FolderNameAZ,
    songSortOption: SortOption = SortOption.FolderSongTitleAZ,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    isSelectionMode: Boolean = false,
    selectedSongIds: Set<String> = emptySet(),
    onSongLongPress: (Song) -> Unit = {},
    onSongSelectionToggle: (Song) -> Unit = {},
    getSelectionIndex: (String) -> Int? = { null },
    currentSelectedSongIds: () -> Set<String> = { emptySet() },
    onSongDragSelectionChange: (select: List<Song>, deselect: List<Song>) -> Unit = { _, _ -> },
    onLocateCurrentSongVisibilityChanged: (Boolean) -> Unit = {},
    onRegisterLocateCurrentSongAction: ((() -> Unit)?) -> Unit = {},
    pendingLocatePath: String? = null,
    onClearPendingLocate: () -> Unit = {},
    onRequestCrossFolderLocate: (String) -> Unit = {}
) {
    // Cleared once when the tab leaves; an outgoing folder destination must not clear the
    // locate state the incoming one has just registered.
    val visibilityCallback by rememberUpdatedState(onLocateCurrentSongVisibilityChanged)
    val registerActionCallback by rememberUpdatedState(onRegisterLocateCurrentSongAction)
    DisposableEffect(Unit) {
        onDispose {
            visibilityCallback(false)
            registerActionCallback(null)
        }
    }
    // Rows observe their own playback state; the tab itself only follows which song is current.
    // The seed is read once inside remember so the StateFlow is not read during composition.
    val initialCurrentSong = remember(playerViewModel) {
        playerViewModel.stablePlayerState.value.currentSong
    }
    val currentSong by remember(playerViewModel) {
        playerViewModel.stablePlayerState
            .map { it.currentSong }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initialCurrentSong)
    val hasCurrentSong = currentSong != null && currentSong != Song.emptySong()

    // Remembers where each level was scrolled to while a folder in it is open. A folder that was
    // left starts at its top the next time.
    val levelPositions = currentTabScrollPositions()
    val openPath = currentFolder?.path ?: FOLDER_NAVIGATION_ROOT_KEY
    LaunchedEffect(openPath) {
        levelPositions.forget { list ->
            val level = list.substringAfter(FOLDER_LEVEL_SEPARATOR)
            level != FOLDER_NAVIGATION_ROOT_KEY && level != openPath && !isDescendantFolderPath(level, openPath)
        }
    }

    AnimatedContent(
        targetState = Pair(isPlaylistView, openPath),
        label = "FolderNavigation",
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val direction = resolveFolderNavigationDirection(
                initialPath = initialState.second.takeUnless { it == FOLDER_NAVIGATION_ROOT_KEY },
                targetPath = targetState.second.takeUnless { it == FOLDER_NAVIGATION_ROOT_KEY }
            )
            val towards = if (direction == FOLDER_NAVIGATION_FORWARD) SlideDirection.Start else SlideDirection.End
            (slideIntoContainer(towards) + fadeIn()) togetherWith (slideOutOfContainer(towards) + fadeOut())
        }
    ) { (playlistMode, targetPath) ->
        val folderSortKey = "${currentSortOption.storageKey}|${songSortOption.storageKey}"
        // Each destination keeps its own list; only the one being navigated to drives the toolbar.
        // A sort chosen in a subfolder makes the places in the folders above it obsolete.
        val listState = rememberTabListState(list = folderLevelKey(playlistMode, targetPath), order = folderSortKey)
        val coroutineScope = rememberCoroutineScope()
        val isActiveDestination = targetPath == (currentFolder?.path ?: FOLDER_NAVIGATION_ROOT_KEY) &&
            playlistMode == isPlaylistView
        val requestCrossFolderLocate by rememberUpdatedState(onRequestCrossFolderLocate)
        var lastHandledFolderSortKey by remember { mutableStateOf(folderSortKey) }
        var pendingFolderSortScrollReset by remember { mutableStateOf(false) }

        val isRoot = targetPath == FOLDER_NAVIGATION_ROOT_KEY
        // Songs get their details only after the folder opened, so its newest version is kept.
        val destinationFolder = rememberLastShown(currentFolder?.takeIf { it.path == targetPath })
        val activeFolder = resolveFolderDestination(
            destinationPath = targetPath.takeUnless { isRoot },
            currentFolder = currentFolder,
            rememberedFolder = destinationFolder
        )
        val showPlaylistCards = playlistMode && activeFolder == null
        val itemsToShow = remember(showPlaylistCards, activeFolder?.subFolders, folders, currentSortOption) {
            val shownFolders = when {
                showPlaylistCards -> flattenFolders(folders)
                activeFolder != null -> activeFolder.subFolders
                else -> folders
            }
            sortMusicFolders(shownFolders, currentSortOption).toImmutableList()
        }

        val songsToShow = remember(activeFolder?.songs, songSortOption) {
            sortFolderSongs(activeFolder?.songs ?: emptyList(), songSortOption).toImmutableList()
        }
        // Uncached folder songs re-sort once their details load; an unscrolled folder stays at its top.
        KeepUnscrolledListAtTop(listState = listState, rows = songsToShow)
        val dragSelectState = rememberDragToSelectState<Song>()
        // Folder rows come first in the list and are not selectable.
        val dragSelectSongAt: (Int) -> Song? = remember(itemsToShow.size, songsToShow) {
            { index -> songsToShow.getOrNull(index - itemsToShow.size) }
        }
        val currentSongId = currentSong?.id
        val currentSongIndexInSongs = remember(songsToShow, currentSongId) {
            currentSongId?.let { songId -> songsToShow.indexOfFirst { it.id == songId } } ?: -1
        }
        val currentSongListIndex = remember(itemsToShow.size, currentSongIndexInSongs) {
            if (currentSongIndexInSongs < 0) -1 else itemsToShow.size + currentSongIndexInSongs
        }
        val songInCurrentFolder = currentSongIndexInSongs >= 0
        val currentSongParentPath: String? = remember(currentSong?.path) {
            currentSong?.path
                ?.takeIf { it.startsWith("/") }
                ?.let { File(it).parentFile?.absolutePath }
        }
        val canCrossFolderLocate = remember(
            playlistMode,
            songInCurrentFolder,
            currentSongParentPath,
            activeFolder?.path,
            folders
        ) {
            !playlistMode &&
                !songInCurrentFolder &&
                isSongParentInFolderScope(currentSongParentPath, activeFolder?.path, folders)
        }
        val locateCurrentSongAction: (() -> Unit)? = remember(
            songInCurrentFolder,
            canCrossFolderLocate,
            currentSongListIndex,
            listState,
            currentSongParentPath
        ) {
            when {
                songInCurrentFolder -> {
                    {
                        coroutineScope.launch {
                            listState.animateScrollToItem(currentSongListIndex)
                        }
                    }
                }
                canCrossFolderLocate && currentSongParentPath != null -> {
                    { requestCrossFolderLocate(currentSongParentPath) }
                }
                else -> null
            }
        }

        LaunchedEffect(isActiveDestination, locateCurrentSongAction) {
            if (!isActiveDestination) return@LaunchedEffect
            registerActionCallback(locateCurrentSongAction)
        }

        LaunchedEffect(folderSortKey) {
            if (folderSortKey == lastHandledFolderSortKey) return@LaunchedEffect
            lastHandledFolderSortKey = folderSortKey
            pendingFolderSortScrollReset = true
            listState.scrollToItem(0)
        }

        LaunchedEffect(itemsToShow, songsToShow, pendingFolderSortScrollReset) {
            if (!pendingFolderSortScrollReset) return@LaunchedEffect
            listState.scrollToItem(0)
            pendingFolderSortScrollReset = false
        }

        LaunchedEffect(
            isActiveDestination,
            targetPath,
            pendingLocatePath,
            currentSongListIndex,
            songsToShow
        ) {
            if (!isActiveDestination) return@LaunchedEffect
            val pending = pendingLocatePath ?: return@LaunchedEffect
            if (targetPath != pending) return@LaunchedEffect
            if (currentSongListIndex < 0) return@LaunchedEffect
            listState.animateScrollToItem(currentSongListIndex)
            onClearPendingLocate()
        }

        LaunchedEffect(isActiveDestination, currentSongListIndex, itemsToShow, songsToShow, listState, canCrossFolderLocate) {
            if (!isActiveDestination) return@LaunchedEffect
            if (canCrossFolderLocate) {
                visibilityCallback(true)
                return@LaunchedEffect
            }
            if (currentSongListIndex < 0 || songsToShow.isEmpty()) {
                visibilityCallback(false)
                return@LaunchedEffect
            }

            snapshotFlow { isLocateTargetVisible(listState.layoutInfo.visibleItemsInfo, currentSongListIndex) }
                .distinctUntilChanged()
                .collect { isVisible ->
                    // Unmeasured (null) keeps the button hidden instead of flashing it before layout.
                    visibilityCallback(isVisible == false)
                }
        }

        val shouldShowLoading = isLoading && itemsToShow.isEmpty() && songsToShow.isEmpty() && isRoot

        Column(modifier = Modifier.fillMaxSize()) {
            when {
                shouldShowLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                }

                itemsToShow.isEmpty() && songsToShow.isEmpty() -> {
                    LibraryExpressiveEmptyState(
                        tabId = LibraryTabId.FOLDERS,
                        storageFilter = StorageFilter.OFFLINE,
                        bottomBarHeight = bottomBarHeight,
                        onRescan = onRefresh
                    )
                }

                showPlaylistCards && isPlaylistGridView -> {
                    val foldersPullToRefreshState = rememberPullToRefreshState()
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = onRefresh,
                        state = foldersPullToRefreshState,
                        modifier = Modifier.fillMaxSize(),
                        indicator = {
                            PullToRefreshDefaults.LoadingIndicator(
                                state = foldersPullToRefreshState,
                                isRefreshing = isRefreshing,
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        }
                    ) {
                        FolderPlaylistGrid(
                            folders = itemsToShow,
                            gridState = rememberTabGridState(
                                list = "$GRID$FOLDER_LEVEL_SEPARATOR$targetPath",
                                order = folderSortKey
                            ),
                            hasCurrentSong = hasCurrentSong,
                            bottomBarHeight = bottomBarHeight,
                            isCompact = isPlaylistGridCompact,
                            onFolderClick = onFolderAsPlaylistClick
                        )
                    }
                }

                else -> {
                    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
                    val foldersPullToRefreshState = rememberPullToRefreshState()
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = onRefresh,
                        state = foldersPullToRefreshState,
                        modifier = Modifier.fillMaxSize(),
                        indicator = {
                            PullToRefreshDefaults.LoadingIndicator(
                                state = foldersPullToRefreshState,
                                isRefreshing = isRefreshing,
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        }
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                modifier = Modifier
                                    .padding(start = 12.dp)
                                    .padding(
                                        rememberScrollbarInset(
                                            listState,
                                            rowCount = itemsToShow.size + songsToShow.size,
                                            shown = 22.dp,
                                            hidden = 12.dp
                                        )
                                    )
                                    .fillMaxSize()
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
                                contentPadding = screenContentPadding(
                                    bottom = bottomBarHeight + MiniPlayerHeight + ListExtraBottomGap,
                                    top = 0.dp                            )
                            ) {
                                if (showPlaylistCards) {
                                    itemsIndexed(itemsToShow, key = { _, folder -> folder.path }, contentType = { _, _ -> "folder_card" }) { index, folder ->
                                        FolderPlaylistItem(
                                            folder = folder,
                                            onClick = { onFolderAsPlaylistClick(folder) },
                                            customShape = getSegmentedItemShape(index, itemsToShow.size)
                                        )
                                    }
                                } else {
                                    itemsIndexed(itemsToShow, key = { _, folder -> folder.path }, contentType = { _, _ -> "folder_list" }) { index, folder ->
                                        FolderListItem(
                                            folder = folder,
                                            onClick = { onFolderClick(folder.path) },
                                            customShape = getSegmentedItemShape(index, itemsToShow.size)
                                        )
                                    }
                                }

                                itemsIndexed(songsToShow, key = { _, song -> song.id }, contentType = { _, _ -> "song" }) { index, song ->
                                    LibraryPlaybackAwareSongItem(
                                        song = song,
                                        playbackHighlightState = playbackHighlightState,
                                        customShape = getSegmentedItemShape(index, songsToShow.size),
                                        onMoreOptionsClick = onMoreOptionsClick,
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
                                                onPlaySong(song, songsToShow)
                                            }
                                        }
                                    )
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
                                listState = listState
                            )
                        }
                    }
                }
            }

        }
    }
}

@Composable
fun FolderPlaylistItem(
    folder: MusicFolder,
    onClick: () -> Unit,
    customShape: androidx.compose.ui.graphics.Shape? = null
) {
    val previewSongs = remember(folder) { folder.allSongs().take(9).toImmutableList() }

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = customShape ?: SegmentedItemShapeDefaults.CardSingleShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlaylistArtCollage(
                songs = previewSongs,
                size = 48.dp,
                modifier = Modifier.size(48.dp)
            )

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    folder.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = RoundedSans),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    formatSongCount(folder.totalSongCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FolderPlaylistGrid(
    folders: List<MusicFolder>,
    gridState: LazyGridState,
    hasCurrentSong: Boolean,
    bottomBarHeight: Dp,
    isCompact: Boolean,
    onFolderClick: (MusicFolder) -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = if (isCompact) CompactPlaylistGridMinSize else 150.dp),
            state = gridState,
            modifier = Modifier
                .padding(start = 12.dp)
                .padding(
                    rememberScrollbarInset(
                        gridState,
                        rowCount = folders.size / AdaptiveGridMaxColumns,
                        shown = 22.dp,
                        hidden = 12.dp
                    )
                )
                .fillMaxSize()
                .clip(SegmentedItemShapeDefaults.LibraryContainerShape),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = screenContentPadding(bottom = bottomBarHeight + MiniPlayerHeight + ListExtraBottomGap)
        ) {
            items(folders, key = { it.path }, contentType = { "folder_grid_card" }) { folder ->
                FolderPlaylistGridItem(folder = folder, isCompact = isCompact, onClick = { onFolderClick(folder) })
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

@Composable
private fun FolderPlaylistGridItem(folder: MusicFolder, isCompact: Boolean, onClick: () -> Unit) {
    val previewSongs = remember(folder) { folder.allSongs().take(9).toImmutableList() }
    val nameStyle = (if (isCompact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium)
        .copy(fontFamily = RoundedSans)
    val cardPadding = if (isCompact) CompactPlaylistGridCardPadding else PlaylistGridCardPadding
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = SegmentedItemShapeDefaults.LibraryContainerShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(cardPadding)) {
            PlaylistArtCollage(
                songs = previewSongs,
                size = 160.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
            Spacer(modifier = Modifier.height(cardPadding))
            Text(
                folder.name,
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
                    formatSongCount(folder.totalSongCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
fun FolderListItem(
    folder: MusicFolder,
    onClick: () -> Unit,
    customShape: androidx.compose.ui.graphics.Shape? = null
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = customShape ?: SegmentedItemShapeDefaults.CardSingleShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(id = R.drawable.ic_folder),
                contentDescription = stringResource(R.string.presentation_batch_d_cd_folder),
                modifier = Modifier
                    .size(48.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, ShapeCache.expressiveClover)
                    .padding(8.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(folder.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(formatSongCount(folder.totalSongCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun flattenFolders(folders: List<MusicFolder>): List<MusicFolder> {
    return folders.flatMap { folder ->
        val current = if (folder.songs.isNotEmpty()) listOf(folder) else emptyList()
        current + flattenFolders(folder.subFolders)
    }
}

private val AlbumGridTargetSize = Size(384, 384)
private val AlbumListTargetSize = Size(256, 256)
private val LibrarySheetShape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
private val AlbumGridFallbackShape = RoundedCornerShape(20.dp)
private val ArtistListFallbackShape = RoundedCornerShape(18.dp)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun AlbumGridItemRedesigned(
    album: Album,
    albumColorSchemePairFlow: StateFlow<ColorSchemePair?>,
    cardStyle: AlbumCardStyle,
    onClick: () -> Unit,
    isLoading: Boolean = false,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    onLongPress: () -> Unit = {},
    onSelectionToggle: () -> Unit = {},
    customShape: androidx.compose.ui.graphics.Shape? = null,
    animateTitle: Boolean = false,
) {
    val cardColors = rememberAlbumCardColors(albumColorSchemePairFlow)
    val textHeight = albumCardTextHeight()
    val coverAspectRatio = cardStyle.coverAspectRatio
    val showsText = cardStyle != AlbumCardStyle.COVER_ONLY
    val cardShape = customShape ?: AlbumGridFallbackShape
    val selectionTransition = androidx.compose.animation.core.updateTransition(
        targetState = isSelected,
        label = "albumGridSelection"
    )
    val selectionScaleState = selectionTransition.animateFloat(
        transitionSpec = { tween(durationMillis = 220) },
        label = "albumGridSelectionScale"
    ) { selected -> if (selected) 0.985f else 1f }
    val selectionBorderWidth by selectionTransition.animateDp(
        transitionSpec = { tween(durationMillis = 220) },
        label = "albumGridSelectionBorder"
    ) { selected -> if (selected) 2.dp else 0.dp }

    if (isLoading) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
        ) {
            Column(
                modifier = Modifier.background(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = cardShape
                )
            ) {
                ShimmerBox(
                    modifier = Modifier
                        .aspectRatio(coverAspectRatio)
                        .fillMaxSize()
                )
                if (showsText) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(textHeight)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        ShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.8f)
                                .height(20.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        ShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.6f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        ShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.4f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }
        }
    } else {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isSelectionMode || isSelected) {
                        Modifier.seamlessSelectionScale { selectionScaleState.value }
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (isSelected) {
                        Modifier.border(
                            width = selectionBorderWidth,
                            color = MaterialTheme.colorScheme.primary,
                            shape = cardShape
                        )
                    } else {
                        Modifier
                    }
                )
                .clipCardCornersFallback(cardShape)
                .combinedClickable(
                    onClick = {
                        if (isSelectionMode) {
                            onSelectionToggle()
                        } else {
                            onClick()
                        }
                    },
                    onLongClick = onLongPress
                ),
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = Color.Transparent)
        ) {
            Box {
                Column(modifier = Modifier.albumCardBackground(cardColors, cardShape)) {
                    Box(contentAlignment = Alignment.BottomStart) {
                        SmartImage(
                            model = album.albumArtUriString,
                            contentDescription = if (showsText) {
                                stringResource(R.string.cd_album_art_for_title, album.title)
                            } else {
                                stringResource(
                                    R.string.album_card_cover_description,
                                    albumLabel(album.title),
                                    artistLabel(album.artist)
                                )
                            },
                            contentScale = ContentScale.Crop,
                            targetSize = AlbumGridTargetSize,
                            modifier = Modifier
                                .aspectRatio(coverAspectRatio)
                                .fillMaxSize()
                        )
                        if (cardStyle == AlbumCardStyle.FADE) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .aspectRatio(coverAspectRatio)
                                    .albumArtworkFade(cardColors, RectangleShape, downwards = true)
                            )
                        }
                    }
                    if (showsText) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(textHeight)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                albumLabel(album.title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = { cardColors.content },
                                modifier = Modifier.albumTitleMarquee(album.title, animateTitle),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(artistLabel(album.artist), style = MaterialTheme.typography.bodySmall, color = { cardColors.content.copy(alpha = 0.85f) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatSongCount(album.songCount), style = MaterialTheme.typography.bodySmall, color = { cardColors.content.copy(alpha = SecondaryOnPrimaryContainerAlpha) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                if (isSelectionMode && isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .size(28.dp)
                            .background(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = selectionIndex?.toString() ?: "✓",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ArtistListItem(
    artist: Artist,
    onClick: () -> Unit,
    isLoading: Boolean = false,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    onLongPress: () -> Unit = {},
    onSelectionToggle: () -> Unit = {},
    customShape: androidx.compose.ui.graphics.Shape? = null
) {
    val cardShape = customShape ?: ArtistListFallbackShape
    val selectionTransition = androidx.compose.animation.core.updateTransition(
        targetState = isSelected,
        label = "artistSelection"
    )
    val selectionScaleState = selectionTransition.animateFloat(
        transitionSpec = { tween(durationMillis = 200) },
        label = "artistSelectionScale"
    ) { selected -> if (selected) 0.99f else 1f }
    val selectionBorderWidth by selectionTransition.animateDp(
        transitionSpec = { tween(durationMillis = 200) },
        label = "artistSelectionBorder"
    ) { selected -> if (selected) 2.dp else 0.dp }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelectionMode || isSelected) {
                    Modifier.seamlessSelectionScale { selectionScaleState.value }
                } else {
                    Modifier
                }
            )
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = selectionBorderWidth,
                        color = MaterialTheme.colorScheme.primary,
                        shape = cardShape
                    )
                } else {
                    Modifier
                }
            )
            .clipCardCornersFallback(cardShape)
            .combinedClickable(
                enabled = !isLoading,
                onClick = {
                    if (isSelectionMode) onSelectionToggle() else onClick()
                },
                onLongClick = onLongPress
            ),
        shape = cardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 12.dp,
                        top = 12.dp,
                        end = if (isSelected) 54.dp else 12.dp,
                        bottom = 12.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLoading) {
                    ShimmerBox(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        ShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.6f)
                                .height(20.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        ShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.3f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        val artistImageUrl = artist.effectiveImageUrl
                        if (!artistImageUrl.isNullOrEmpty()) {
                            val context = LocalContext.current
                            val artistImageRequest = remember(context, artistImageUrl) {
                                ImageRequest.Builder(context)
                                    .data(artistImageUrl)
                                    .size(144, 144)
                                    .crossfade(true)
                                    .build()
                            }
                            AsyncImage(
                                model = artistImageRequest,
                                contentDescription = artistLabel(artist.name),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.rounded_artist_24),
                                contentDescription = stringResource(R.string.presentation_batch_d_cd_artist),
                                modifier = Modifier.padding(8.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(artistLabel(artist.name), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(formatSongCount(artist.songCount), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (isSelectionMode && isSelected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 14.dp)
                        .size(28.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = selectionIndex?.toString() ?: "✓",
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun AlbumListItem(
    album: Album,
    albumColorSchemePairFlow: StateFlow<ColorSchemePair?>,
    onClick: () -> Unit,
    isLoading: Boolean = false,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    onLongPress: () -> Unit = {},
    onSelectionToggle: () -> Unit = {},
    customShape: androidx.compose.ui.graphics.Shape? = null,
    animateTitle: Boolean = false,
) {
    val cardColors = rememberAlbumCardColors(albumColorSchemePairFlow)
    val rowHeight = albumRowHeight()
    val cardShape = remember(customShape) { customShape ?: RoundedCornerShape(16.dp) }
    // The artwork and the title panel are full-bleed pieces meeting at a straight seam.
    // Shape each piece to its half of the row instead of leaving both square and relying
    // on the card's clip for every outer corner: that clip can drop the end side when the
    // row is wrapped in another clip or layer (the list container clip, the selection
    // scale), which squared the title panel's corners while the artwork side stayed
    // rounded. The seam corners stay square, so no rounding appears beside the title.
    val artworkShape = remember(cardShape) {
        (cardShape as? RoundedCornerShape)?.startHalfShape() ?: RectangleShape
    }
    val titlePanelShape = remember(cardShape) {
        (cardShape as? RoundedCornerShape)?.endHalfShape() ?: RectangleShape
    }
    val selectionTransition = androidx.compose.animation.core.updateTransition(
        targetState = isSelected,
        label = "albumListSelection"
    )
    val selectionScaleState = selectionTransition.animateFloat(
        transitionSpec = { tween(durationMillis = 200) },
        label = "albumListSelectionScale"
    ) { selected -> if (selected) 0.99f else 1f }
    val selectionBorderWidth by selectionTransition.animateDp(
        transitionSpec = { tween(durationMillis = 200) },
        label = "albumListSelectionBorder"
    ) { selected -> if (selected) 2.dp else 0.dp }

    if (isLoading) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight)
                .clipCardCornersFallback(cardShape),
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                ShimmerBox(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .fillMaxHeight()
                        .clip(artworkShape)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.6f)
                            .height(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.4f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }
        }
    } else {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight)
                .then(
                    if (isSelectionMode || isSelected) {
                        Modifier.seamlessSelectionScale { selectionScaleState.value }
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (isSelected) {
                        Modifier.border(
                            width = selectionBorderWidth,
                            color = MaterialTheme.colorScheme.primary,
                            shape = cardShape
                        )
                    } else {
                        Modifier
                    }
                )
                .clipCardCornersFallback(cardShape)
                .combinedClickable(
                    onClick = {
                        if (isSelectionMode) {
                            onSelectionToggle()
                        } else {
                            onClick()
                        }
                    },
                    onLongClick = onLongPress
                ),
            shape = cardShape,
            colors = CardDefaults.cardColors(containerColor = Color.Transparent)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        // Shaped backstop behind both pieces, as in the grid item, so the
                        // seam and the outer corners are filled to the row shape even if
                        // a piece above is clipped short.
                        .albumCardBackground(cardColors, cardShape)
                ) {
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .fillMaxHeight()
                    ) {
                        SmartImage(
                            model = album.albumArtUriString,
                            contentDescription = stringResource(R.string.cd_album_art_for_title, album.title),
                            contentScale = ContentScale.Crop,
                            targetSize = AlbumListTargetSize,
                            shape = artworkShape,
                            modifier = Modifier.fillMaxSize()
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .albumArtworkFade(cardColors, artworkShape, downwards = false)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .albumCardBackground(cardColors, titlePanelShape)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            val variedTitles = LocalVariedAlbumTitles.current
                            val variableTextStyle = remember(album.id, album.title, variedTitles) {
                                GenreTypography.getGenreStyle(album.id.toString(), album.title, isVaried = variedTitles)
                                    .copy(fontSize = 22.sp)
                            }.withTitleFont()

                            Text(
                                albumLabel(album.title),
                                style = variableTextStyle,
                                color = { cardColors.content },
                                modifier = Modifier.albumTitleMarquee(album.title, animateTitle),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(
                                modifier = Modifier.height(4.dp)
                            )
                            Text(
                                artistLabel(album.artist),
                                style = MaterialTheme.typography.bodySmall,
                                color = { cardColors.content.copy(alpha = 0.85f) },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                formatSongCount(album.songCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = { cardColors.content.copy(alpha = SecondaryOnPrimaryContainerAlpha) },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (isSelectionMode && isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .background(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = selectionIndex?.toString() ?: "✓",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
