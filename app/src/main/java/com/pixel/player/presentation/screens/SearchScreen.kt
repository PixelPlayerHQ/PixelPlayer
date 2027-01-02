package com.pixel.player.presentation.screens

import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.navigateSafelyReplacing

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DockedSearchBar
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.PlaylistPreview
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.SearchHistoryItem
import com.pixel.player.data.model.SearchResultItem
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.pixel.player.presentation.components.SmartImageListTargetSize
import com.pixel.player.presentation.components.SongInfoBottomSheet
import com.pixel.player.presentation.components.albumTitleMarquee
import com.pixel.player.presentation.utils.rememberAcrossRecreation
import com.pixel.player.presentation.viewmodel.PlayerUiState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.SearchResults
import com.pixel.player.presentation.viewmodel.sharedPlayerViewModel
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.ui.theme.appCornerShape
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import com.pixel.player.R
import com.pixel.player.data.diagnostics.AdvancedPerformanceDiagnostics
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.presentation.components.DelayedLoadingIndicator
import com.pixel.player.presentation.components.MergePlaylistsDialog
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.LocalNavBarLayout
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.PlaylistCover
import com.pixel.player.presentation.components.playlistCoverSongs
import com.pixel.player.presentation.components.DeferredPaddingValues
import com.pixel.player.presentation.components.rememberLastShown
import com.pixel.player.presentation.components.rememberSwipeToQueue
import com.pixel.player.presentation.components.mainScreenBottomGradientLayer
import com.pixel.player.presentation.components.resolveMainScreenBottomGradientHeight
import com.pixel.player.presentation.components.scrolledTopFade
import com.pixel.player.presentation.components.resolveNavBarOccupiedHeight
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.screens.search.components.GenreCategoriesGrid
import com.pixel.player.presentation.selection.dragToSelect
import com.pixel.player.presentation.selection.rememberDragToSelectState
import com.pixel.player.presentation.viewmodel.PlaybackHighlightState
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.youtube.YouTubeDiscoverRequests
import com.pixel.player.presentation.youtube.YouTubeScopeSwitch
import com.pixel.player.presentation.youtube.YouTubeSearchContent
import com.pixel.player.presentation.youtube.YouTubeSearchViewModel
import com.pixel.player.utils.formatSongCount
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.pixel.player.data.model.Genre
import com.pixel.player.presentation.components.AlbumMultiSelectionOptionSheet
import com.pixel.player.presentation.components.CloudDownloadToasts
import com.pixel.player.presentation.components.EditMultipleSongsSheet
import com.pixel.player.presentation.components.GenreMultiSelectionOptionSheet
import com.pixel.player.presentation.components.MultiSelectionBottomSheet
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.components.PlaylistMultiSelectionBottomSheet
import com.pixel.player.presentation.components.DeletePlaylistsConfirmationDialog
import com.pixel.player.presentation.components.subcomps.SelectionActionRow
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import androidx.compose.runtime.State
import androidx.compose.ui.unit.Dp

private data class SearchUiSlice(
    val selectedSearchFilter: SearchFilterType,
    val searchHistory: ImmutableList<SearchHistoryItem>
)

private fun PlayerUiState.toSearchUiSlice() = SearchUiSlice(selectedSearchFilter, searchHistory)

/** What is under the search field. */
private enum class SearchContent { GENRES, HISTORY, RESULTS }

/** What is under the filter chips. A search that is not done yet shows [LOADING], never [EMPTY]. */
private enum class SearchResultsContent { LOADING, EMPTY, LIST }

private data class ShownSearch(
    val query: String,
    val results: SearchResults,
    val content: SearchResultsContent
)

private const val MAX_ALBUM_MULTI_SELECTION = 6

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    paddingValues: PaddingValues,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    navController: NavHostController,
    onSearchBarActiveChange: (Boolean) -> Unit = {},
    cloudDownloadsViewModel: CloudDownloadsViewModel = hiltViewModel()
) {
    val searchScreenEnteredAt = remember { android.os.SystemClock.elapsedRealtime() }
    LaunchedEffect(playerViewModel) {
        playerViewModel.loadSearchHistory()
    }
    var searchQuery by rememberSaveable { mutableStateOf(playerViewModel.searchQuery) }
    val statusBarTopInset = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()
    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navBarLayout = LocalNavBarLayout.current
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val useNavigationRail = windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(navBarLayout, systemNavBarInset, useNavigationRail)
    val bottomGradientHeight = resolveMainScreenBottomGradientHeight(navBarLayout, useNavigationRail)
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    var playlistSheetSongs by remember { mutableStateOf<ImmutableList<Song>>(persistentListOf()) }
    CloudDownloadToasts(cloudDownloadsViewModel)
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Song selection is shared with the library through the player view model.
    val multiSelectionState = playerViewModel.multiSelectionStateHolder
    val selectedSongs by multiSelectionState.selectedSongs.collectAsStateWithLifecycle()
    val isSongSelectionMode by multiSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    val selectedSongIds by multiSelectionState.selectedSongIds.collectAsStateWithLifecycle()
    var showMultiSelectionSheet by remember { mutableStateOf(false) }
    var showBatchEditSheet by rememberAcrossRecreation("bulk_edit_open") { mutableStateOf(false) }

    // A bulk edit or deletion that has started clears the selection without dismissing the sheets.
    // They go with it, so that the next long press only selects a song.
    LaunchedEffect(isSongSelectionMode) {
        if (!isSongSelectionMode) {
            showMultiSelectionSheet = false
            showBatchEditSheet = false
        }
    }

    var selectedAlbums by rememberAcrossRecreation("selected_albums") {
        mutableStateOf<ImmutableList<Album>>(persistentListOf())
    }
    val selectedAlbumIds = remember(selectedAlbums) { selectedAlbums.mapTo(HashSet()) { it.id } }
    val isAlbumSelectionMode = selectedAlbums.isNotEmpty()
    var showAlbumMultiSelectionSheet by remember { mutableStateOf(false) }

    val playlistSelectionState = playerViewModel.playlistSelectionStateHolder
    val selectedPlaylists by playlistSelectionState.selectedPlaylists.collectAsStateWithLifecycle()
    val isPlaylistSelectionMode by playlistSelectionState.isSelectionMode.collectAsStateWithLifecycle()
    val selectedPlaylistIds by playlistSelectionState.selectedPlaylistIds.collectAsStateWithLifecycle()
    var showPlaylistMultiSelectionSheet by remember { mutableStateOf(false) }
    var showDeletePlaylistConfirmation by remember { mutableStateOf(false) }
    var pendingDeletePlaylistIds by remember { mutableStateOf(emptyList<String>()) }
    var pendingMergePlaylistIds by remember { mutableStateOf(emptyList<String>()) }

    var selectedGenres by rememberAcrossRecreation("selected_genres") {
        mutableStateOf<ImmutableList<Genre>>(persistentListOf())
    }
    val selectedGenreIds = remember(selectedGenres) { selectedGenres.mapTo(HashSet()) { it.id } }
    val isGenreSelectionMode = selectedGenres.isNotEmpty()
    var showGenreMultiSelectionSheet by remember { mutableStateOf(false) }

    val anySelectionMode =
        isSongSelectionMode || isPlaylistSelectionMode || isAlbumSelectionMode || isGenreSelectionMode

    // Back clears the selection before leaving Search.
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = anySelectionMode
    ) {
        multiSelectionState.clearSelection()
        playlistSelectionState.clearSelection()
        selectedAlbums = persistentListOf()
        selectedGenres = persistentListOf()
    }

    val showMaxAlbumsToast: () -> Unit = {
        playerViewModel.sendToast(
            context.getString(R.string.presentation_batch_d_max_albums_selection, MAX_ALBUM_MULTI_SELECTION)
        )
    }
    val toggleAlbumSelection: (Album) -> Unit = { album ->
        when {
            album.id in selectedAlbumIds ->
                selectedAlbums = selectedAlbums.filterNot { it.id == album.id }.toImmutableList()
            selectedAlbums.size >= MAX_ALBUM_MULTI_SELECTION -> showMaxAlbumsToast()
            else -> selectedAlbums = (selectedAlbums + album).toImmutableList()
        }
    }
    val toggleGenreSelection: (Genre) -> Unit = { genre ->
        selectedGenres = if (genre.id in selectedGenreIds) {
            selectedGenres.filterNot { it.id == genre.id }.toImmutableList()
        } else {
            (selectedGenres + genre).toImmutableList()
        }
    }
    val searchUiState by remember(playerViewModel) {
        playerViewModel.playerUiState
            .map { it.toSearchUiSlice() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(playerViewModel) { playerViewModel.playerUiState.value.toSearchUiSlice() }
    )
    val currentFilter = searchUiState.selectedSearchFilter
    val searchHistory = searchUiState.searchHistory
    // Null while loading.
    val genres by playerViewModel.loadedGenres.collectAsStateWithLifecycle()
    // Outside the animated content, so a search doesn't reset the place in the genre grid.
    val genreGridState = rememberLazyGridState()
    // Read in the rows only: a song change concerns two of them, not the whole screen.
    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val playlistUiStateHolder = playlistViewModel.uiState.collectAsStateWithLifecycle()
    val favoriteSongIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val searchInputFocusRequester = remember { FocusRequester() }
    var isSearchFieldFocused by remember { mutableStateOf(false) }
    // Closed with Back, until the field is typed in, tapped or focused anew.
    var isHistoryClosed by remember { mutableStateOf(false) }
    val searchContent = when {
        searchQuery.isNotBlank() -> SearchContent.RESULTS
        isSearchFieldFocused && !isHistoryClosed && searchHistory.isNotEmpty() && !isGenreSelectionMode ->
            SearchContent.HISTORY
        else -> SearchContent.GENRES
    }
    val searchFieldInteractionSource = remember { MutableInteractionSource() }
    LaunchedEffect(searchFieldInteractionSource) {
        searchFieldInteractionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) isHistoryClosed = false
        }
    }

    // Back goes from the recent searches to the genres before leaving Search. Clearing the focus
    // is not enough for that: outside touch mode, which typing on a hardware keyboard ends, the
    // system gives it straight back to the field. There the field keeps it.
    val inputModeManager = LocalInputModeManager.current
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = searchContent == SearchContent.HISTORY && !anySelectionMode
    ) {
        isHistoryClosed = true
        if (inputModeManager.inputMode == InputMode.Touch) focusManager.clearFocus()
    }

    LaunchedEffect(Unit) {
        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.UI,
            name = "search_screen_entered",
        )
        onSearchBarActiveChange(false)
        withFrameNanos { }
        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
            type = AdvancedPerformanceDiagnostics.EventTypes.UI,
            name = "search_screen_first_frame",
        ) {
            mapOf(
                "durationMs" to
                    (android.os.SystemClock.elapsedRealtime() - searchScreenEnteredAt).toString(),
                "genreCount" to genres.orEmpty().size.toString(),
            )
        }
    }

    LaunchedEffect(playerViewModel, keyboardController) {
        playerViewModel.searchNavDoubleTapEvents.collect {
            delay(40L)
            isHistoryClosed = false
            searchInputFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    // A filter change re-runs the query inside the search holder, so only the query restarts it.
    LaunchedEffect(searchQuery) {
        playerViewModel.performSearch(searchQuery)
    }
    val handleSongMoreOptionsClick: (Song) -> Unit = { song ->
        playerViewModel.selectSongForInfo(song)
        showSongInfoBottomSheet = true
    }

    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)

    val onResultSelected: () -> Unit = {
        // A field that keeps focus opens the keyboard again whenever the app comes back.
        focusManager.clearFocus()
        if (searchQuery.isNotBlank()) {
            playerViewModel.onSearchQuerySubmitted(searchQuery)
        }
    }

    // Asks YouTube for nothing before its content below is shown.
    val youTubeViewModel: YouTubeSearchViewModel = hiltViewModel()
    val isYouTubeEnabled by youTubeViewModel.isEnabled.collectAsStateWithLifecycle()
    val isYouTubeScope by youTubeViewModel.isYouTubeScope.collectAsStateWithLifecycle()
    // Outside the animated content, like the genre grid's.
    val discoverListState = rememberLazyListState()
    val setYouTubeScope: (Boolean) -> Unit = { youTube ->
        if (youTube) {
            // The actions for a selection leave with the library's results.
            multiSelectionState.clearSelection()
            playlistSelectionState.clearSelection()
            selectedAlbums = persistentListOf()
            selectedGenres = persistentListOf()
        }
        youTubeViewModel.setYouTubeScope(youTube)
    }
    YouTubeDiscoverRequests {
        searchQuery = ""
        playerViewModel.updateSearchQuery("")
        focusManager.clearFocus()
        setYouTubeScope(true)
    }

    val searchbarCornerRadius = 28.dp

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
    val colorScheme = MaterialTheme.colorScheme
    val bottomGradientBrush = remember(colorScheme.surfaceContainerLowest) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.Transparent,
                0.2f to Color.Transparent,
                0.8f to colorScheme.surfaceContainerLowest,
                1.0f to colorScheme.surfaceContainerLowest
            )
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            onSearchBarActiveChange(false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {

        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(LocalScreenSideMargins.current)
                    .padding(start = 24.dp, top = statusBarTopInset + 12.dp, end = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val searchBarInputFieldColors = SearchBarDefaults.inputFieldColors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary
                )

                Box(
                    Modifier
                        .weight(1f)
                        .background(color = Color.Transparent)
                ) {
                    DockedSearchBar(
                        inputField = {
                            SearchBarDefaults.InputField(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchInputFocusRequester)
                                    .onFocusChanged {
                                        isSearchFieldFocused = it.hasFocus
                                        if (!it.hasFocus) isHistoryClosed = false
                                    },
                                interactionSource = searchFieldInteractionSource,
                                query = searchQuery,
                                onQueryChange = {
                                    isHistoryClosed = false
                                    searchQuery = it
                                    playerViewModel.updateSearchQuery(it)
                                },
                                onSearch = { query ->
                                    if (query.isNotBlank()) {
                                        playerViewModel.onSearchQuerySubmitted(query)
                                    }
                                    keyboardController?.hide()
                                },
                                expanded = false,
                                onExpandedChange = {},
                                placeholder = {
                                    Text(
                                        stringResource(
                                            if (isYouTubeScope) R.string.youtube_search_placeholder else R.string.search_placeholder
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = stringResource(R.string.cd_search_icon),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                },
                                trailingIcon = {
                                    if (searchQuery.isNotBlank()) {
                                        IconButton(
                                            onClick = {
                                                searchQuery = ""
                                                playerViewModel.updateSearchQuery("")
                                            },
                                            shapes = IconButtonDefaults.shapes(),
                                            colors = IconButtonDefaults.iconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f)
                                            )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = stringResource(R.string.cd_clear_search_query),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                },
                                colors = searchBarInputFieldColors
                            )
                        },
                        expanded = false,
                        onExpandedChange = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(searchbarCornerRadius)),
                        colors = SearchBarDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            dividerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            inputFieldColors = searchBarInputFieldColors
                        ),
                        content = {}
                    )
                }

                FilledIconButton(
                    modifier = Modifier.padding(bottom = 2.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    onClick = { navController.navigateSafely(Screen.Settings.route) },
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(
                        painter = painterResource(R.drawable.rounded_settings_24),
                        contentDescription = stringResource(R.string.presentation_batch_d_open_settings_cd)
                    )
                }
            }

            if (isYouTubeEnabled == true) {
                YouTubeScopeSwitch(
                    isYouTubeScope = isYouTubeScope,
                    onScopeChange = setYouTubeScope,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(LocalScreenSideMargins.current)
                        .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 4.dp)
                )
            }

            val recentSearches: @Composable () -> Unit = {
                // Clearing the history empties the list at once, before it has left.
                SearchHistoryList(
                    historyItems = rememberLastShown(searchHistory.takeIf { it.isNotEmpty() }) ?: searchHistory,
                    onHistoryClick = { query ->
                        searchQuery = query
                        playerViewModel.updateSearchQuery(query)
                        playerViewModel.onSearchQuerySubmitted(query)
                        focusManager.clearFocus()
                    },
                    onHistoryDelete = playerViewModel::deleteSearchHistoryItem,
                    onClearAllHistory = playerViewModel::clearSearchHistory
                )
            }
            val motionScheme = MaterialTheme.motionScheme
            val modeSlideDistance = with(LocalDensity.current) { 32.dp.roundToPx() }
            Crossfade(
                targetState = isYouTubeScope,
                animationSpec = motionScheme.defaultEffectsSpec(),
                label = "search_scope_fade"
            ) { showsYouTube ->
                if (showsYouTube) {
                    YouTubeSearchContent(
                        // While it fades out, the field belongs to the library already.
                        query = rememberLastShown(searchQuery.takeIf { isYouTubeScope }).orEmpty(),
                        viewModel = youTubeViewModel,
                        playerViewModel = playerViewModel,
                        navController = navController,
                        playbackHighlightState = playbackHighlightState,
                        discoverListState = discoverListState,
                        recentSearches = if (searchContent == SearchContent.HISTORY) recentSearches else null,
                        onSongOptions = handleSongMoreOptionsClick,
                        onResultSelected = onResultSelected
                    )
                } else {
                    // Collected here, because the search runs for as long as someone looks at its results.
                    val searchResults by playerViewModel.searchResults.collectAsStateWithLifecycle()
                    AnimatedContent(
                        targetState = searchContent,
                        transitionSpec = {
                            // Results come in from below, browsing comes back from above.
                            val slideFrom = when (SearchContent.RESULTS) {
                                targetState -> modeSlideDistance
                                initialState -> -modeSlideDistance
                                else -> 0
                            }
                            val enter = fadeIn(motionScheme.defaultEffectsSpec()) +
                                slideInVertically(motionScheme.defaultSpatialSpec()) { slideFrom }
                            val exit = fadeOut(motionScheme.fastEffectsSpec()) +
                                slideOutVertically(motionScheme.defaultSpatialSpec()) { -slideFrom }
                            (enter togetherWith exit).using(SizeTransform(clip = false))
                        },
                        label = "search_mode_transition"
                    ) { content ->
                        if (content == SearchContent.HISTORY) {
                            recentSearches()
                        } else if (content == SearchContent.GENRES) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                AnimatedVisibility(visible = isGenreSelectionMode) {
                                    SelectionActionRow(
                                        selectedCount = selectedGenres.size,
                                        onSelectAll = { genres?.let { selectedGenres = it } },
                                        onDeselect = { selectedGenres = persistentListOf() },
                                        onOptionsClick = { showGenreMultiSelectionSheet = true },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(LocalScreenSideMargins.current)
                                            .padding(horizontal = 16.dp, vertical = 6.dp)
                                    )
                                }
                                Box(modifier = Modifier.fillMaxSize()) {
                                    val loadedGenres = genres
                                    if (loadedGenres == null) {
                                        DelayedLoadingIndicator(Modifier.align(Alignment.Center))
                                    } else GenreCategoriesGrid(
                                        genres = loadedGenres,
                                        gridState = genreGridState,
                                        onGenreClick = { genre ->
                                            Timber.tag("SearchScreen")
                                                .d("Genre clicked: ${genre.name} (ID: ${genre.id})")
                                            navController.navigateSafely(Screen.GenreDetail.createRoute(genre.id))
                                        },
                                        playerViewModel = playerViewModel,
                                        modifier = Modifier
                                            .padding(top = 12.dp)
                                            .scrolledTopFade(genreGridState, MaterialTheme.colorScheme.background),
                                        isSelectionMode = isGenreSelectionMode,
                                        selectedGenreIds = selectedGenreIds,
                                        onGenreLongPress = { genre ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            toggleGenreSelection(genre)
                                        },
                                        onGenreSelectionToggle = toggleGenreSelection,
                                        getSelectionIndex = { genreId ->
                                            val idx = selectedGenres.indexOfFirst { it.id == genreId }
                                            if (idx >= 0) idx + 1 else null
                                        }
                                    )
                                }
                            }
                        } else {
                            val currentSearch = ShownSearch(
                                query = searchQuery,
                                results = searchResults,
                                content = when {
                                    searchResults.items.isNotEmpty() -> SearchResultsContent.LIST
                                    searchResults.query == searchQuery.trim() && searchResults.filter == currentFilter ->
                                        SearchResultsContent.EMPTY
                                    else -> SearchResultsContent.LOADING
                                }
                            )
                            // Clearing the query empties the results at once, before they have left.
                            val shownSearch =
                                rememberLastShown(currentSearch.takeIf { searchContent == SearchContent.RESULTS }) ?: currentSearch
                            Column(modifier = Modifier.fillMaxSize()) {
                                val resultSelectionCount = when {
                                    isSongSelectionMode -> selectedSongs.size
                                    isPlaylistSelectionMode -> selectedPlaylists.size
                                    isAlbumSelectionMode -> selectedAlbums.size
                                    else -> 0
                                }
                                SearchResultsHeader(
                                    showSelectionActions = resultSelectionCount > 0,
                                    modifier = Modifier.fillMaxWidth(),
                                    filterChips = {
                                        SearchFilterRow(
                                            filters = SearchFilterType.entries,
                                            currentFilter = currentFilter,
                                            labelRes = ::searchFilterLabelRes,
                                            onFilterChange = playerViewModel::updateSearchFilter
                                        )
                                    }
                                ) {
                                    SelectionActionRow(
                                        selectedCount = resultSelectionCount,
                                        onSelectAll = {
                                            when {
                                                isSongSelectionMode -> multiSelectionState.selectAll(
                                                    searchResults.items.filterIsInstance<SearchResultItem.SongItem>().map { it.song }
                                                )
                                                isPlaylistSelectionMode -> playlistSelectionState.selectAll(
                                                    searchResults.items.filterIsInstance<SearchResultItem.PlaylistItem>().map { it.playlist }
                                                )
                                                isAlbumSelectionMode -> {
                                                    val remaining = MAX_ALBUM_MULTI_SELECTION - selectedAlbums.size
                                                    if (remaining <= 0) {
                                                        showMaxAlbumsToast()
                                                    } else {
                                                        val toAdd = searchResults.items
                                                            .filterIsInstance<SearchResultItem.AlbumItem>()
                                                            .map { it.album }
                                                            .filterNot { it.id in selectedAlbumIds }
                                                            .take(remaining)
                                                        selectedAlbums = (selectedAlbums + toAdd).toImmutableList()
                                                    }
                                                }
                                            }
                                        },
                                        onDeselect = {
                                            multiSelectionState.clearSelection()
                                            playlistSelectionState.clearSelection()
                                            selectedAlbums = persistentListOf()
                                        },
                                        onOptionsClick = {
                                            when {
                                                isSongSelectionMode -> showMultiSelectionSheet = true
                                                isPlaylistSelectionMode -> showPlaylistMultiSelectionSheet = true
                                                isAlbumSelectionMode -> showAlbumMultiSelectionSheet = true
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(LocalScreenSideMargins.current)
                                            .padding(vertical = 4.dp, horizontal = 24.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 16.dp)
                                ) {
                                    Crossfade(
                                        targetState = shownSearch.content,
                                        animationSpec = motionScheme.defaultEffectsSpec(),
                                        label = "search_results_fade"
                                    ) { resultsContent ->
                                        // What fades out stays as it was, without the next search's text or rows.
                                        val search = rememberLastShown(shownSearch.takeIf { it.content == resultsContent })
                                            ?: return@Crossfade
                                        when (resultsContent) {
                                            SearchResultsContent.LOADING -> Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(top = 48.dp),
                                                contentAlignment = Alignment.TopCenter
                                            ) {
                                                DelayedLoadingIndicator()
                                            }

                                            SearchResultsContent.EMPTY -> EmptySearchResults(
                                                searchQuery = search.query,
                                                colorScheme = colorScheme
                                            )

                                            SearchResultsContent.LIST -> SearchResultsList(
                                                results = search.results,
                                                searchQuery = search.query,
                                                playerViewModel = playerViewModel,
                                                onItemSelected = onResultSelected,
                                                playbackHighlightState = playbackHighlightState,
                                                playlistPreviewOf = { playlistUiStateHolder.value.previewOf(it) },
                                                onSongMoreOptionsClick = handleSongMoreOptionsClick,
                                                navController = navController,
                                                isSongSelectionMode = isSongSelectionMode,
                                                selectedSongIds = selectedSongIds,
                                                getSongSelectionIndex = multiSelectionState::getSelectionIndex,
                                                onSongLongPress = { song ->
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    multiSelectionState.toggleSelection(song)
                                                },
                                                currentSelectedSongIds = multiSelectionState.selectedSongIds::value,
                                                onSongDragSelectionChange = multiSelectionState::applyDragSelection,
                                                bottomBarHeight = bottomBarHeightDp,
                                                isAlbumSelectionMode = isAlbumSelectionMode,
                                                selectedAlbumIds = selectedAlbumIds,
                                                getAlbumSelectionIndex = { albumId ->
                                                    val idx = selectedAlbums.indexOfFirst { it.id == albumId }
                                                    if (idx >= 0) idx + 1 else null
                                                },
                                                onAlbumLongPress = { album ->
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    toggleAlbumSelection(album)
                                                },
                                                onAlbumSelectionToggle = toggleAlbumSelection,
                                                isPlaylistSelectionMode = isPlaylistSelectionMode,
                                                selectedPlaylistIds = selectedPlaylistIds,
                                                getPlaylistSelectionIndex = playlistSelectionState::getSelectionIndex,
                                                onPlaylistLongPress = { playlist ->
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    playlistSelectionState.toggleSelection(playlist)
                                                },
                                                onPlaylistSelectionToggle = playlistSelectionState::toggleSelection
                                            )
                                        }
                                    }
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
                    .background(brush = bottomGradientBrush)
            )
        }
    }

    if (showSongInfoBottomSheet && selectedSongForInfo != null) {
        val currentSong = selectedSongForInfo
        val isFavorite = remember(currentSong?.id, favoriteSongIds) {
            derivedStateOf {
                currentSong?.let { favoriteSongIds.contains(it.id) }
            }
        }.value ?: false
        val removeFromListTrigger = remember(currentSong) {
            {
                searchQuery = "$searchQuery "
            }
        }

        if (currentSong != null) {
            SongInfoBottomSheet(
                song = currentSong,
                isFavorite = isFavorite,
                removeFromListTrigger = removeFromListTrigger,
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
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(currentSong)
                    showSongInfoBottomSheet = false
                },
                onAddToPlayList = {
                    playlistSheetSongs = persistentListOf(currentSong)
                    showPlaylistBottomSheet = true
                },
                onDeleteFromDevice = playerViewModel::deleteFromDevice,
                onNavigateToAlbum = {
                    songPages.openAlbum(currentSong)
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtist = {
                    songPages.openArtist(currentSong)
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtistById = { artistId ->
                    songPages.openArtist(currentSong, artistId)
                    showSongInfoBottomSheet = false
                },
                onNavigateToGenre = {
                    currentSong.genre?.let {
                        navController.navigateSafely(Screen.GenreDetail.createRoute(it))
                    }
                    showSongInfoBottomSheet = false
                },
                onEditSong = { changes ->
                    playerViewModel.editSongMetadata(currentSong, changes)
                },
            )
        }
    }

    if (showPlaylistBottomSheet && playlistSheetSongs.isNotEmpty()) {
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = playlistSheetSongs,
            onDismiss = {
                showPlaylistBottomSheet = false
                playlistSheetSongs = persistentListOf()
            },
            bottomBarHeight = bottomBarHeightDp,
            playerViewModel = playerViewModel,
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
            onPlayLast = {
                playerViewModel.addSelectedLast(selectedSongs)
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
            onHideAll = { playerViewModel.hideSongs(selectedSongs) },
            onLibraryChange = multiSelectionState::clearSelection,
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

    if (showAlbumMultiSelectionSheet && selectedAlbums.isNotEmpty()) {
        AlbumMultiSelectionOptionSheet(
            selectedAlbums = selectedAlbums,
            maxSelection = MAX_ALBUM_MULTI_SELECTION,
            onDismiss = { showAlbumMultiSelectionSheet = false },
            onPlay = {
                playerViewModel.playSelectedAlbums(selectedAlbums)
                selectedAlbums = persistentListOf()
                showAlbumMultiSelectionSheet = false
            },
            onPlayNext = {
                playerViewModel.addSelectedAlbumsAsNext(selectedAlbums)
                selectedAlbums = persistentListOf()
                showAlbumMultiSelectionSheet = false
            },
            onAddToQueue = {
                playerViewModel.addSelectedAlbumsToQueue(selectedAlbums)
                selectedAlbums = persistentListOf()
                showAlbumMultiSelectionSheet = false
            },
            onPlayLast = {
                playerViewModel.addSelectedAlbumsLast(selectedAlbums)
                selectedAlbums = persistentListOf()
                showAlbumMultiSelectionSheet = false
            },
            onAddToPlaylist = {
                val albums = selectedAlbums
                selectedAlbums = persistentListOf()
                showAlbumMultiSelectionSheet = false
                scope.launch {
                    val songs = playerViewModel.getSongsForAlbums(albums)
                    if (songs.isNotEmpty()) {
                        playlistSheetSongs = songs.toImmutableList()
                        showPlaylistBottomSheet = true
                    } else {
                        playerViewModel.sendToast(context.getString(R.string.player_no_playable_songs_in_albums))
                    }
                }
            }
        )
    }

    if (showPlaylistMultiSelectionSheet && selectedPlaylists.isNotEmpty()) {
        val activity = context as? android.app.Activity

        PlaylistMultiSelectionBottomSheet(
            selectedPlaylists = selectedPlaylists,
            onDismiss = { showPlaylistMultiSelectionSheet = false },
            onDeleteAll = {
                // Keep the selection until the deletion is confirmed, so Cancel leaves it as it was.
                pendingDeletePlaylistIds = selectedPlaylistIds.toList()
                showPlaylistMultiSelectionSheet = false
                showDeletePlaylistConfirmation = true
            },
            onExportAll = {
                playlistViewModel.exportPlaylistsAsM3u(selectedPlaylistIds.toList())
                showPlaylistMultiSelectionSheet = false
                playlistSelectionState.clearSelection()
            },
            onMergeAll = {
                // Like deleting, merging keeps the selection until it is confirmed.
                pendingMergePlaylistIds = selectedPlaylistIds.toList()
                showPlaylistMultiSelectionSheet = false
            },
            onShareAll = {
                activity?.let {
                    playlistViewModel.shareSelectedPlaylistsAsZip(selectedPlaylistIds.toList(), it)
                }
                showPlaylistMultiSelectionSheet = false
                playlistSelectionState.clearSelection()
            }
        )
    }

    if (showDeletePlaylistConfirmation && pendingDeletePlaylistIds.isNotEmpty()) {
        DeletePlaylistsConfirmationDialog(
            count = pendingDeletePlaylistIds.size,
            onConfirm = {
                playlistViewModel.deletePlaylistsInBatch(pendingDeletePlaylistIds)
                playlistSelectionState.clearSelection()
                showDeletePlaylistConfirmation = false
                pendingDeletePlaylistIds = emptyList()
            },
            onDismiss = {
                showDeletePlaylistConfirmation = false
                pendingDeletePlaylistIds = emptyList()
            }
        )
    }

    if (pendingMergePlaylistIds.isNotEmpty()) {
        MergePlaylistsDialog(
            count = pendingMergePlaylistIds.size,
            onConfirm = { name ->
                playlistViewModel.mergePlaylistsIntoOne(pendingMergePlaylistIds, name)
                playlistSelectionState.clearSelection()
                pendingMergePlaylistIds = emptyList()
            },
            onDismiss = { pendingMergePlaylistIds = emptyList() }
        )
    }

    if (showGenreMultiSelectionSheet && selectedGenres.isNotEmpty()) {
        GenreMultiSelectionOptionSheet(
            selectedGenres = selectedGenres,
            onDismiss = { showGenreMultiSelectionSheet = false },
            onPlay = {
                playerViewModel.playSelectedGenres(selectedGenres)
                selectedGenres = persistentListOf()
                showGenreMultiSelectionSheet = false
            },
            onPlayNext = {
                playerViewModel.addSelectedGenresAsNext(selectedGenres)
                selectedGenres = persistentListOf()
                showGenreMultiSelectionSheet = false
            },
            onAddToQueue = {
                playerViewModel.addSelectedGenresToQueue(selectedGenres)
                selectedGenres = persistentListOf()
                showGenreMultiSelectionSheet = false
            },
            onPlayLast = {
                playerViewModel.addSelectedGenresLast(selectedGenres)
                selectedGenres = persistentListOf()
                showGenreMultiSelectionSheet = false
            },
            onAddToPlaylist = {
                val genresToResolve = selectedGenres
                selectedGenres = persistentListOf()
                showGenreMultiSelectionSheet = false
                scope.launch {
                    val songs = playerViewModel.getSongsForGenres(genresToResolve)
                    if (songs.isNotEmpty()) {
                        playlistSheetSongs = songs.toImmutableList()
                        showPlaylistBottomSheet = true
                    } else {
                        playerViewModel.sendToast(context.getString(R.string.player_no_playable_songs_in_genres))
                    }
                }
            }
        )
    }
}

/** Turns continuous playback from search on or off; a long press explains what it does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchContinuousPlaybackToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val haptic = LocalHapticFeedback.current
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = {
            RichTooltip(title = { Text(stringResource(R.string.search_continuous_playback)) }) {
                Text(stringResource(R.string.search_continuous_playback_description))
            }
        },
        // Stays until dismissed: the explanation takes longer to read than a tooltip normally shows.
        state = rememberTooltipState(isPersistent = true)
    ) {
        FilledTonalIconToggleButton(
            checked = checked,
            onCheckedChange = { enabled ->
                haptic.performHapticFeedback(
                    if (enabled) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
                )
                onCheckedChange(enabled)
            },
            shapes = IconButtonDefaults.toggleableShapes()
        ) {
            Icon(
                imageVector = Icons.Rounded.AllInclusive,
                contentDescription = stringResource(R.string.search_continuous_playback)
            )
        }
    }
}

@Composable
fun SearchResultSectionHeader(
    title: String,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)
                .semantics { heading() }
        )
        trailingContent?.invoke()
    }
}

/** List padding that leaves room for the keyboard, or for the navigation bar and mini player it covers. */
@Composable
internal fun searchListPadding(top: Dp = 0.dp): PaddingValues {
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    val systemBars = WindowInsets.systemBars
    val sideMargins = LocalScreenSideMargins.current
    return remember(top, density, keyboard, systemBars, sideMargins) {
        sideMargins + DeferredPaddingValues(
            top = { top },
            bottom = {
                with(density) {
                    maxOf(
                        keyboard.getBottom(this).toDp() + 8.dp,
                        MiniPlayerHeight + systemBars.getBottom(this).toDp() + 94.dp
                    )
                }
            }
        )
    }
}

@Composable
private fun SearchHistoryList(
    historyItems: ImmutableList<SearchHistoryItem>,
    onHistoryClick: (String) -> Unit,
    onHistoryDelete: (String) -> Unit,
    onClearAllHistory: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(LocalScreenSideMargins.current)
                .padding(vertical = 8.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.recent_searches),
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            TextButton(onClick = onClearAllHistory) {
                Text(stringResource(R.string.clear_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = searchListPadding()
        ) {
            items(historyItems, key = { "history_${it.id ?: it.query}" }, contentType = { "search_history" }) { item ->
                SearchHistoryListItem(
                    item = item,
                    onHistoryClick = onHistoryClick,
                    onHistoryDelete = onHistoryDelete
                )
            }
        }
    }
}

@Composable
private fun SearchHistoryListItem(
    item: SearchHistoryItem,
    onHistoryClick: (String) -> Unit,
    onHistoryDelete: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onHistoryClick(item.query) }
            .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = item.query,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = { onHistoryDelete(item.query) }) {
            Icon(
                imageVector = Icons.Rounded.DeleteForever,
                contentDescription = stringResource(R.string.cd_delete_search_history_item),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    }
}


@Composable
fun EmptySearchResults(searchQuery: String, colorScheme: ColorScheme) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        ExpressiveEmptyState(
            icon = rememberVectorPainter(Icons.Rounded.Search),
            title = stringResource(R.string.search_no_results_for_query, searchQuery),
            body = stringResource(R.string.search_try_different_or_filters),
            containerColor = colorScheme.tertiaryContainer,
            iconTint = colorScheme.onTertiaryContainer
        )
    }
}


@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun SearchResultsList(
    results: SearchResults,
    searchQuery: String,
    playerViewModel: PlayerViewModel,
    onItemSelected: () -> Unit,
    playbackHighlightState: State<PlaybackHighlightState>,
    playlistPreviewOf: (Playlist) -> PlaylistPreview,
    onSongMoreOptionsClick: (Song) -> Unit,
    navController: NavHostController,
    isSongSelectionMode: Boolean = false,
    selectedSongIds: Set<String> = emptySet(),
    getSongSelectionIndex: (String) -> Int? = { null },
    onSongLongPress: (Song) -> Unit = {},
    currentSelectedSongIds: () -> Set<String> = { emptySet() },
    onSongDragSelectionChange: (select: List<Song>, deselect: List<Song>) -> Unit = { _, _ -> },
    bottomBarHeight: Dp = 0.dp,
    isAlbumSelectionMode: Boolean = false,
    selectedAlbumIds: Set<Long> = emptySet(),
    getAlbumSelectionIndex: (Long) -> Int? = { null },
    onAlbumLongPress: (Album) -> Unit = {},
    onAlbumSelectionToggle: (Album) -> Unit = {},
    isPlaylistSelectionMode: Boolean = false,
    selectedPlaylistIds: Set<String> = emptySet(),
    getPlaylistSelectionIndex: (String) -> Int? = { null },
    onPlaylistLongPress: (Playlist) -> Unit = {},
    onPlaylistSelectionToggle: (Playlist) -> Unit = {}
) {
    val localDensity = LocalDensity.current
    val continuousPlayback by playerViewModel.searchContinuousPlayback.collectAsStateWithLifecycle()
    val swipeToQueue = rememberSwipeToQueue(playerViewModel)
    val hasCurrentSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()

    // The kinds of results come one after the other, the one with the best match first.
    val groupedResults = remember(results) {
        results.items.groupBy { item ->
            when (item) {
                is SearchResultItem.SongItem -> SearchFilterType.SONGS
                is SearchResultItem.AlbumItem -> SearchFilterType.ALBUMS
                is SearchResultItem.ArtistItem -> SearchFilterType.ARTISTS
                is SearchResultItem.PlaylistItem -> SearchFilterType.PLAYLISTS
            }
        }
    }
    val sectionOrder = remember(groupedResults) { groupedResults.keys.toList() }
    // The results of another search, or with other sections, get a fresh scroll state and
    // open at the top, where the best match is. The old state would keep the previous first visible
    // item in place: going from Albums back to All opened at the Albums header, songs hidden above
    // it. A section can also appear while the same search stays open, above what is shown.
    val listState = rememberSaveable(results.query, results.filter, sectionOrder, saver = LazyListState.Saver) {
        LazyListState()
    }
    val songResultsQueue = remember(groupedResults) {
        buildList {
            groupedResults[SearchFilterType.SONGS]
                ?.forEach { item ->
                    val song = (item as? SearchResultItem.SongItem)?.song ?: return@forEach
                    add(song)
                }
        }
    }
    val trimmedQuery = searchQuery.trim()
    val searchQueueName = if (trimmedQuery.isNotEmpty()) {
        stringResource(R.string.search_queue_name, trimmedQuery)
    } else {
        stringResource(R.string.search_queue_name_unnamed)
    }
    val onSongResultClick = remember(playerViewModel, onItemSelected, songResultsQueue, searchQueueName) {
        { song: Song ->
            val playbackQueue = if (songResultsQueue.any { it.id == song.id }) {
                songResultsQueue
            } else {
                listOf(song)
            }
            playerViewModel.onSearchSongTap(song, playbackQueue, searchQueueName)
            onItemSelected()
        }
    }

    // Says so below the songs, because playing or selecting all of them takes only the listed ones.
    val isSongListCut = groupedResults[SearchFilterType.SONGS]?.let { it.size >= results.filter.songLimit } == true

    val dragSelectState = rememberDragToSelectState<Song>()
    // Section headers, albums, artists and playlists share the list with the songs but are not
    // selectable, so each list index maps to its song, if any.
    val dragSelectRows = remember(groupedResults, isSongListCut) {
        buildList<Song?> {
            sectionOrder.forEach { filterType ->
                val itemsForSection = groupedResults[filterType].orEmpty()
                if (itemsForSection.isNotEmpty()) {
                    add(null)
                    itemsForSection.forEach { add((it as? SearchResultItem.SongItem)?.song) }
                    if (filterType == SearchFilterType.SONGS && isSongListCut) add(null)
                }
            }
        }
    }
    val dragSelectSongAt: (Int) -> Song? = remember(dragSelectRows) {
        { index -> dragSelectRows.getOrNull(index) }
    }
    val keyboard = WindowInsets.ime
    // The keyboard, when open, covers the navigation bar and the mini player.
    val dragSelectBottomInset: () -> Dp = {
        maxOf(
            with(localDensity) { keyboard.getBottom(this).toDp() },
            if (hasCurrentSong) bottomBarHeight + MiniPlayerHeight else bottomBarHeight
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .scrolledTopFade(listState, MaterialTheme.colorScheme.background)
            .clip(
                RoundedCornerShape(
                    topStart = 28.dp,
                    topEnd = 28.dp
                )
            )
            .dragToSelect(
                state = dragSelectState,
                listState = listState,
                itemAt = dragSelectSongAt,
                itemKey = Song::id,
                selectedKeys = currentSelectedSongIds,
                onSelectionChange = onSongDragSelectionChange,
                bottomInset = dragSelectBottomInset
            ),
        state = listState,
        contentPadding = searchListPadding(top = 8.dp)
    ) {
        sectionOrder.forEach { filterType ->
            val itemsForSection = groupedResults[filterType] ?: emptyList()

            if (itemsForSection.isNotEmpty()) {
                item(key = "header_${filterType.name}", contentType = "search_section_header") {
                    SearchResultSectionHeader(
                        title = stringResource(searchFilterLabelRes(filterType)),
                        trailingContent = if (filterType == SearchFilterType.SONGS) {
                            {
                                SearchContinuousPlaybackToggle(
                                    checked = continuousPlayback,
                                    onCheckedChange = playerViewModel::setSearchContinuousPlayback
                                )
                            }
                        } else {
                            null
                        }
                    )
                }

                items(
                    count = itemsForSection.size,
                    key = { index ->
                        val item = itemsForSection[index]
                        when (item) {
                            is SearchResultItem.SongItem -> "song_${item.song.id}"
                            is SearchResultItem.AlbumItem -> "album_${item.album.id}"
                            is SearchResultItem.ArtistItem -> "artist_${item.artist.id}"
                            is SearchResultItem.PlaylistItem -> "playlist_${item.playlist.id}_${index}"
                        }
                    },
                    contentType = { index ->
                        when (itemsForSection[index]) {
                            is SearchResultItem.SongItem -> "search_song"
                            is SearchResultItem.AlbumItem -> "search_album"
                            is SearchResultItem.ArtistItem -> "search_artist"
                            is SearchResultItem.PlaylistItem -> "search_playlist"
                        }
                    }
                ) { index ->
                    val item = itemsForSection[index]
                    Box(modifier = Modifier.padding(bottom = 12.dp)) {
                        when (item) {
                            is SearchResultItem.SongItem -> {
                                LibraryPlaybackAwareSongItem(
                                    song = item.song,
                                    playbackHighlightState = playbackHighlightState,
                                    onMoreOptionsClick = onSongMoreOptionsClick,
                                    onClick = { onSongResultClick(item.song) },
                                    isSelected = item.song.id in selectedSongIds,
                                    selectionIndex = getSongSelectionIndex(item.song.id),
                                    isSelectionMode = isSongSelectionMode,
                                    onLongPress = {
                                        onSongLongPress(item.song)
                                        dragSelectState.onItemLongPressed(item.song)
                                    },
                                    onSwipeToQueue = swipeToQueue?.let { { it(item.song) } }
                                )
                            }

                            is SearchResultItem.AlbumItem -> {
                                val onPlayClick = remember(item.album, playerViewModel, onItemSelected) {
                                    {
                                        Timber.tag("SearchScreen")
                                            .d("Album clicked: ${item.album.title}")
                                        playerViewModel.playAlbum(item.album)
                                        onItemSelected()
                                    }
                                }
                                val onOpenClick = remember(
                                    item.album,
                                    playerViewModel, onItemSelected
                                ) {
                                    {
                                        navController.navigateSafelyReplacing(
                                            route = Screen.AlbumDetail.createRoute(item.album.id),
                                            patternToPop = Screen.AlbumDetail.route
                                        )
                                        onItemSelected()
                                    }
                                }
                                SearchResultAlbumItem(
                                    album = item.album,
                                    onPlayClick = onPlayClick,
                                    onOpenClick = onOpenClick,
                                    isSelected = item.album.id in selectedAlbumIds,
                                    selectionIndex = getAlbumSelectionIndex(item.album.id),
                                    isSelectionMode = isAlbumSelectionMode,
                                    onLongPress = { onAlbumLongPress(item.album) },
                                    onSelectionToggle = { onAlbumSelectionToggle(item.album) }
                                )
                            }

                            is SearchResultItem.ArtistItem -> {
                                val onPlayClick = remember(item.artist, playerViewModel, onItemSelected) {
                                    {
                                        Timber.tag("SearchScreen")
                                            .d("Artist clicked: ${item.artist.name}")
                                        playerViewModel.playArtist(item.artist)
                                        onItemSelected()
                                    }
                                }
                                val onOpenClick = remember(
                                    item.artist,
                                    playerViewModel, onItemSelected
                                ) {
                                    {
                                        navController.navigateSafelyReplacing(
                                            route = Screen.ArtistDetail.createRoute(item.artist.id),
                                            patternToPop = Screen.ArtistDetail.route
                                        )
                                        onItemSelected()
                                    }
                                }
                                SearchResultArtistItem(
                                    artist = item.artist,
                                    onPlayClick = onPlayClick,
                                    onOpenClick = onOpenClick
                                )
                            }

                            is SearchResultItem.PlaylistItem -> {
                                val preview = playlistPreviewOf(item.playlist)
                                val playlistSongs = playlistCoverSongs(preview, playerViewModel)
                                val emptyPlaylistMessage = stringResource(R.string.presentation_batch_b_playlist_empty_title)
                                val coroutineScope = rememberCoroutineScope()
                                val onPlayClick: () -> Unit = {
                                    coroutineScope.launch {
                                        val songs = playerViewModel.getSongs(item.playlist.songIds)
                                        if (songs.isNotEmpty()) {
                                            playerViewModel.playSongs(
                                                songs,
                                                songs.first(),
                                                item.playlist.name,
                                                startUnshuffled = true
                                            )
                                        } else {
                                            playerViewModel.sendToast(emptyPlaylistMessage)
                                        }
                                        onItemSelected()
                                    }
                                }
                                val onOpenClick = remember(
                                    item.playlist,
                                    playerViewModel, onItemSelected
                                ) {
                                    {
                                        navController.navigateSafely(Screen.PlaylistDetail.createRoute(item.playlist.id))
                                        onItemSelected()
                                    }
                                }
                                SearchResultPlaylistItem(
                                    playlist = item.playlist,
                                    songCount = preview.songCount,
                                    playlistSongs = playlistSongs,
                                    onPlayClick = onPlayClick,
                                    onOpenClick = onOpenClick,
                                    isSelected = item.playlist.id in selectedPlaylistIds,
                                    selectionIndex = getPlaylistSelectionIndex(item.playlist.id),
                                    isSelectionMode = isPlaylistSelectionMode,
                                    onLongPress = { onPlaylistLongPress(item.playlist) },
                                    onSelectionToggle = { onPlaylistSelectionToggle(item.playlist) }
                                )
                            }
                        }
                    }
                }

                if (filterType == SearchFilterType.SONGS && isSongListCut) {
                    item(key = "songs_limited", contentType = "search_songs_limited") {
                        Text(
                            text = stringResource(R.string.search_songs_limited, itemsForSection.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SearchResultAlbumItem(
    album: Album,
    onOpenClick: () -> Unit,
    onPlayClick: () -> Unit,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    isSelectionMode: Boolean = false,
    onLongPress: () -> Unit = {},
    onSelectionToggle: () -> Unit = {}
) {
    val itemShape = appCornerShape(26.dp)

    val selectionScale = animateSelectionScale(isSelected)
    val selectionBorderWidth by animateSelectionBorderWidth(isSelected)

    Card(
        shape = itemShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier
            .fillMaxWidth()
            .searchResultSelection(
                shape = itemShape,
                scale = selectionScale,
                borderWidth = selectionBorderWidth,
                borderColor = MaterialTheme.colorScheme.primary,
                isSelected = isSelected,
                isSelectionMode = isSelectionMode,
                onClick = onOpenClick,
                onLongPress = onLongPress,
                onSelectionToggle = onSelectionToggle
            )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmartImage(
                    model = album.albumArtUriString,
                    contentDescription = stringResource(R.string.cd_album_art_of, album.title),
                    targetSize = SmartImageListTargetSize,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(itemShape)
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = albumLabel(album.title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.albumTitleMarquee(album.title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = artistLabel(album.artist),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledIconButton(
                    onClick = onPlayClick,
                    modifier = Modifier.size(40.dp),
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f),
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.cd_play_album), modifier = Modifier.size(24.dp))
                }
            }
            if (isSelectionMode && isSelected) {
                SearchSelectionBadge(
                    selectionIndex = selectionIndex,
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
        }
    }
}

@Composable
fun SearchResultArtistItem(
    artist: Artist,
    onOpenClick: () -> Unit,
    onPlayClick: () -> Unit
) {
    val itemShape = appCornerShape(26.dp)

    Card(
        onClick = onOpenClick,
        shape = itemShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!artist.effectiveImageUrl.isNullOrBlank()) {
                SmartImage(
                    model = artist.effectiveImageUrl,
                    contentDescription = stringResource(R.string.cd_artist_format, artist.name),
                    targetSize = SmartImageListTargetSize,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                )
            } else {
                Icon(
                    painter = painterResource(id = R.drawable.rounded_artist_24),
                    contentDescription = stringResource(R.string.cd_artist_icon),
                    modifier = Modifier
                        .size(56.dp)
                        .background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape)
                        .padding(12.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = artistLabel(artist.name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatSongCount(artist.songCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledIconButton(
                onClick = onPlayClick,
                modifier = Modifier.size(40.dp),
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f),
                    contentColor = MaterialTheme.colorScheme.onTertiary
                )
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.cd_play_artist), modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
fun SearchResultPlaylistItem(
    playlist: Playlist,
    songCount: Int,
    playlistSongs: ImmutableList<Song>?,
    onOpenClick: () -> Unit,
    onPlayClick: () -> Unit,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    isSelectionMode: Boolean = false,
    onLongPress: () -> Unit = {},
    onSelectionToggle: () -> Unit = {}
) {
    val itemShape = appCornerShape(26.dp)

    val selectionScale = animateSelectionScale(isSelected)
    val selectionBorderWidth by animateSelectionBorderWidth(isSelected)

    Card(
        shape = itemShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier
            .fillMaxWidth()
            .searchResultSelection(
                shape = itemShape,
                scale = selectionScale,
                borderWidth = selectionBorderWidth,
                borderColor = MaterialTheme.colorScheme.primary,
                isSelected = isSelected,
                isSelectionMode = isSelectionMode,
                onClick = onOpenClick,
                onLongPress = onLongPress,
                onSelectionToggle = onSelectionToggle
            )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaylistCover(
                    playlist = playlist,
                    playlistSongs = playlistSongs,
                    size = 56.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = playlist.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatSongCount(songCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledIconButton(
                    onClick = onPlayClick,
                    modifier = Modifier.size(40.dp),
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.cd_play_playlist), modifier = Modifier.size(24.dp))
                }
            }
            if (isSelectionMode && isSelected) {
                SearchSelectionBadge(
                    selectionIndex = selectionIndex,
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
        }
    }
}

@Composable
private fun animateSelectionScale(isSelected: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (isSelected) 0.98f else 1f,
    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    label = "searchSelectionScale"
)

@Composable
private fun animateSelectionBorderWidth(isSelected: Boolean): State<Dp> = animateDpAsState(
    targetValue = if (isSelected) 2.dp else 0.dp,
    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    label = "searchSelectionBorder"
)

private fun Modifier.searchResultSelection(
    shape: Shape,
    scale: State<Float>,
    borderWidth: Dp,
    borderColor: Color,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onSelectionToggle: () -> Unit
): Modifier = this
    .graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
    .then(if (isSelected) Modifier.border(borderWidth, borderColor, shape) else Modifier)
    .clip(shape)
    .combinedClickable(
        onClick = if (isSelectionMode) onSelectionToggle else onClick,
        onLongClick = onLongPress
    )

@Composable
private fun SearchSelectionBadge(
    selectionIndex: Int?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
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

/** The filter chips in one scrolling row, which keeps the selected chip in view. */
@Composable
internal fun <T : Enum<T>> SearchFilterRow(
    filters: List<T>,
    currentFilter: T,
    labelRes: (T) -> Int,
    onFilterChange: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val scrollSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(currentFilter) {
        // The selected chip gains a check icon; its new width is only known after the next layout.
        withFrameNanos { }
        val index = currentFilter.ordinal
        fun selectedChip() = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        if (selectedChip() == null) listState.scrollToItem(index)
        val chip = selectedChip() ?: return@LaunchedEffect
        val layoutInfo = listState.layoutInfo
        val contentWidth = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
        // Centred, so the chips on both sides stay reachable; the row stops at its ends.
        listState.animateScrollBy(chip.offset + (chip.size - contentWidth) / 2f, scrollSpec)
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = LocalScreenSideMargins.current + PaddingValues(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(filters, key = { it.name }, contentType = { "search_filter" }) { filter ->
            SearchFilterChip(
                label = stringResource(labelRes(filter)),
                selected = filter == currentFilter,
                onClick = { onFilterChange(filter) }
            )
        }
    }
}

@Composable
private fun SearchFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    ToggleButton(
        checked = selected,
        onCheckedChange = { onClick() },
        colors = ToggleButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            checkedContainerColor = MaterialTheme.colorScheme.primary,
            checkedContentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.rounded_check_circle_24),
                contentDescription = stringResource(R.string.presentation_batch_g_cd_selected),
                modifier = Modifier.size(FilterChipDefaults.IconSize)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(label)
    }
}

/**
 * The filter chips above the search results, or the selection actions in their place while
 * results are selected.
 *
 * The header keeps the height of the taller of the two either way: a header that changed height
 * as a long press started a selection would move the results under the finger, so the drag that
 * follows the long press would start on another row. Both stay composed so both can be measured;
 * only the one shown is placed, so the other is neither drawn nor reachable by touch, focus or
 * accessibility.
 */
@Composable
internal fun SearchResultsHeader(
    showSelectionActions: Boolean,
    filterChips: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    selectionActions: @Composable () -> Unit,
) {
    Layout(
        contents = listOf(filterChips, selectionActions),
        modifier = modifier,
    ) { (chipMeasurables, actionMeasurables), constraints ->
        val childConstraints = constraints.copy(minHeight = 0)
        val chips = chipMeasurables.map { it.measure(childConstraints) }
        val actions = actionMeasurables.map { it.measure(childConstraints) }
        val all = chips + actions
        val width = (all.maxOfOrNull { it.width } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (all.maxOfOrNull { it.height } ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            val shown = if (showSelectionActions) actions else chips
            shown.forEach { it.placeRelative(x = 0, y = (height - it.height) / 2) }
        }
    }
}

private fun searchFilterLabelRes(filterType: SearchFilterType): Int = when (filterType) {
    SearchFilterType.ALL -> R.string.search_filter_all
    SearchFilterType.SONGS -> R.string.library_tab_songs
    SearchFilterType.ALBUMS -> R.string.library_tab_albums
    SearchFilterType.ARTISTS -> R.string.library_tab_artists
    SearchFilterType.PLAYLISTS -> R.string.library_tab_playlists
    SearchFilterType.LYRICS -> R.string.lyrics
}
