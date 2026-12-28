package com.pixel.player.presentation.screens

import com.pixel.player.presentation.components.albumTitleMarquee
import com.pixel.player.presentation.components.rememberSwipeToQueue
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.navigateSafelyReplacing
import com.pixel.player.presentation.components.DetailHeroFloatingLayer
import com.pixel.player.presentation.components.DetailHeroPinnedActionsHeight
import com.pixel.player.presentation.components.DetailLayoutMode
import com.pixel.player.presentation.components.CloseRemovedDetailPage
import com.pixel.player.presentation.components.DetailPageStatus
import com.pixel.player.presentation.components.DetailSongsSummary
import com.pixel.player.presentation.components.TwoPaneDetailLayout
import com.pixel.player.presentation.components.detailColumnSidePadding
import com.pixel.player.presentation.components.rememberDetailLayoutMode
import com.pixel.player.presentation.components.HeroPlayState
import com.pixel.player.presentation.components.MediaDetailHero
import com.pixel.player.presentation.components.DetailHeroMenuAction
import com.pixel.player.presentation.components.ExpressiveDropdownMenu
import com.pixel.player.presentation.components.rememberDetailHeroDock
import com.pixel.player.presentation.components.expressive.rememberCollectionPlayMenuActions
import com.pixel.player.presentation.components.expressive.rememberCollectionRadioStarter
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.presentation.utils.SegmentedItemShapeDefaults
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.ui.theme.LocalShowScrollbar
import com.pixel.player.ui.theme.songGroupContainer
import com.pixel.player.ui.theme.withPresetSurfaces
import com.pixel.player.ui.theme.appCornerShape
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.presentation.components.CollapsingCoverBackdrop
import com.pixel.player.presentation.components.CollectionDownloadButton
import com.pixel.player.presentation.components.DetailTopBar
import com.pixel.player.presentation.components.HeroCoverOverlap
import com.pixel.player.presentation.components.detailScrollbarInset
import com.pixel.player.presentation.components.listOffsetPx
import com.pixel.player.presentation.components.rememberCollapsibleTopBarState
import com.pixel.player.presentation.components.DetailSongSelectionControls
import com.pixel.player.presentation.components.DetailSongSelectionControlsHeight
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.LocalNavBarLayout
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.components.ReportPageColor
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.SongInfoBottomSheet
import com.pixel.player.presentation.components.rememberArtworkTargetSize
import com.pixel.player.presentation.components.resolveNavBarOccupiedHeight
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.selection.DetailSongSelection
import com.pixel.player.presentation.viewmodel.ArtistDetailViewModel
import com.pixel.player.presentation.viewmodel.ArtistAlbumSection
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.collapseKey
import com.pixel.player.presentation.viewmodel.isAlbumSectionExpanded
import com.pixel.player.presentation.viewmodel.isAnyAlbumSectionExpanded
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.utils.formatSongCount
import kotlinx.coroutines.launch
import com.pixel.player.presentation.components.subcomps.EnhancedSongListItem
import com.pixel.player.presentation.utils.rememberAcrossRecreation
import com.pixel.player.presentation.utils.rememberPickerLauncher
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import androidx.compose.ui.layout.ContentScale
import coil.size.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.ImmutableList

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArtistDetailScreen(
    artistId: String,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: ArtistDetailViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Kept as State and read only by the album list and the expand-all button, so a header tap
    // does not recompose the whole screen.
    val albumExpansionOverrides = viewModel.albumExpansionOverrides.collectAsStateWithLifecycle()
    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val hasCurrentSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
    val completedOfflineUris by viewModel.completedOfflineUris.collectAsStateWithLifecycle()
    val selection = rememberAcrossRecreation("selection_$artistId") { DetailSongSelection<String>() }
    val isSelectionMode = selection.isActive
    val haptic = LocalHapticFeedback.current
    val goBack = rememberBackAction(navController)
    val onBack: () -> Unit = {
        if (selection.isActive) selection.clear() else goBack()
    }
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = isSelectionMode,
        onBack = selection::clear
    )
    
    CloseRemovedDetailPage(uiState.isRemoved, goBack)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { playerViewModel.sendToast(it) }
    }

    // Saved, because a scroll position is restored on the full list only.
    var isTransitionFinished by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        isTransitionFinished = true
    }

    val lazyListState = rememberLazyListState()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val swipeToQueue = rememberSwipeToQueue(playerViewModel)
    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPadding = MiniPlayerHeight + systemNavBarInset + 8.dp
    val selectionBottomPadding = if (hasCurrentSong) {
        listBottomPadding
    } else {
        systemNavBarInset + 8.dp
    }
    val useNavigationRail = currentWindowAdaptiveInfoV2().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(LocalNavBarLayout.current, systemNavBarInset, useNavigationRail)
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    var showArtistPlaylistSheet by remember { mutableStateOf(false) }
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val density = LocalDensity.current
    val layoutMode = rememberDetailLayoutMode()
    val columnSidePadding = detailColumnSidePadding(layoutMode, windowWidth)
    val isTwoPane = layoutMode == DetailLayoutMode.TwoPane
    val isDarkTheme = LocalPixelPlayerDarkTheme.current
    val baseColorScheme = MaterialTheme.colorScheme

    val artistColorSchemePair by viewModel.artistColorScheme.collectAsStateWithLifecycle()
    val artistColorScheme = remember(artistColorSchemePair, isDarkTheme, baseColorScheme) {
        artistColorSchemePair?.let { pair -> if (isDarkTheme) pair.dark else pair.light }
            ?: baseColorScheme
    }.withPresetSurfaces()

    val imagePickerLauncher = rememberPickerLauncher(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { viewModel.setCustomImage(it) }
    }

    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 64.dp + statusBarHeight
    val maxTopBarHeight = 300.dp

    val maxTopBarHeightPx = with(density) { maxTopBarHeight.toPx() }
    val headerImageRequestSize = remember(
        windowWidth,
        density.density,
        maxTopBarHeightPx
    ) {
        Size(
            width = with(density) { windowWidth.roundToPx() },
            height = maxTopBarHeightPx.roundToInt()
        )
    }

    val topBarState = rememberCollapsibleTopBarState(
        lazyListState = lazyListState,
        minHeight = minTopBarHeight,
        maxHeight = maxTopBarHeight,
        opensWhenPulled = true
    )

    MaterialTheme(
        colorScheme = artistColorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes
    ) {
    ReportPageColor(MaterialTheme.colorScheme.surface)
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        // The two-pane layout has no collapsing header to drive.
        Box(modifier = if (isTwoPane) Modifier else Modifier.nestedScroll(topBarState.nestedScrollConnection)) {
            when {
                uiState.artist == null -> DetailPageStatus(
                    error = uiState.error,
                    onRetry = viewModel::retry,
                    onBack = goBack
                )
                else -> {
                    val artist = uiState.artist!!
                    val songs = uiState.songs
                    val artistDurationMs = remember(songs) { songs.sumOf { it.duration } }
                    val albumSections = uiState.albumSections
                    val cloudSongs = remember(songs) { CloudOfflineRepository.downloadCandidates(songs) }
                    val allCloudSongsDownloaded = remember(cloudSongs, completedOfflineUris) {
                        cloudSongs.isNotEmpty() && cloudSongs.all { it.contentUriString in completedOfflineUris }
                    }
                    val downloadButton: (@Composable (Modifier) -> Unit)? = if (cloudSongs.isEmpty()) {
                        null
                    } else {
                        { buttonModifier ->
                            CollectionDownloadButton(
                                allDownloaded = allCloudSongsDownloaded,
                                downloadLabel = R.string.download_artist,
                                onClick = {
                                    if (allCloudSongsDownloaded) {
                                        viewModel.removeDownloads(cloudSongs)
                                    } else {
                                        viewModel.downloadSongs(cloudSongs)
                                    }
                                },
                                modifier = buttonModifier
                            )
                        }
                    }
                    val titleEndPadding = if (downloadButton == null) 88.dp else 136.dp
                    val heroOverlapPx = with(density) { HeroCoverOverlap.toPx() }
                    val listTopPadding = minTopBarHeight + 8.dp
                    val listTopPaddingPx = with(density) { listTopPadding.toPx() }
                    val heroDock = rememberDetailHeroDock(
                        heroTopPx = {
                            if (lazyListState.firstVisibleItemIndex == 0) {
                                topBarState.listOffsetPx(heroOverlapPx) + listTopPaddingPx -
                                    lazyListState.firstVisibleItemScrollOffset
                            } else {
                                null
                            }
                        },
                        // Docking starts once the header is collapsed and the list itself scrolls, so a
                        // list too short to scroll never leaves the title half-way.
                        dockStartHeroTopPx = listTopPaddingPx,
                        heroStartPadding = columnSidePadding,
                        collapsedBarBottom = minTopBarHeight,
                        hasBarSubtitle = true,
                        // The bar keeps the image menu on the right, beside the download action if there is one.
                        collapsedTitleEndPadding = titleEndPadding
                    )
                    val startCollectionRadio = rememberCollectionRadioStarter(playerViewModel)
                    val artistMenuActions = rememberCollectionPlayMenuActions(
                        onPlayNext = { if (songs.isNotEmpty()) playerViewModel.addSelectedAsNext(songs) },
                        onAddToQueue = { if (songs.isNotEmpty()) playerViewModel.addSelectedToQueue(songs) },
                        onPlayLast = { if (songs.isNotEmpty()) playerViewModel.addSelectedLast(songs) },
                        onStartRadio = { startCollectionRadio(songs, artist.name) },
                        onAddToPlaylist = { showArtistPlaylistSheet = true }
                    )
                    val songIdsInScope = remember(songs) { songs.mapTo(HashSet()) { it.id } }
                    val heroPlayState by remember(songIdsInScope, playbackHighlightState) {
                        derivedStateOf {
                            val highlight = playbackHighlightState.value
                            val currentSongId = highlight.currentSongId
                            when {
                                currentSongId == null || currentSongId !in songIdsInScope -> HeroPlayState.Idle
                                highlight.showPauseButton -> HeroPlayState.Playing
                                else -> HeroPlayState.Paused
                            }
                        }
                    }
                    val onHeroShuffle: () -> Unit = {
                        if (songs.isNotEmpty()) {
                            playerViewModel.playSongsShuffled(
                                songs,
                                artist.name,
                                startAtZero = true,
                                source = PlaybackQueueSource.Artist(artist.id)
                            )
                        }
                    }
                    val onHeroPlay: () -> Unit = {
                        if (heroPlayState == HeroPlayState.Idle) {
                            songs.firstOrNull()?.let { first ->
                                playerViewModel.showAndPlaySong(
                                    first,
                                    songs,
                                    artist.name,
                                    source = PlaybackQueueSource.Artist(artist.id),
                                    startUnshuffled = true
                                )
                            }
                        } else {
                            playerViewModel.playPause()
                        }
                    }
                    val visibleSections = remember(albumSections) { albumSections.filter { it.songs.isNotEmpty() } }
                    val visibleSectionKeys = remember(visibleSections) { visibleSections.map { it.collapseKey() } }
                    val albumCount = visibleSections.size
                    val albumCountLabel = pluralStringResource(R.plurals.detail_hero_album_count, albumCount, albumCount)
                    val albumsCollapsedByDefault = uiState.albumsCollapsedByDefault
                    val isSectionExpanded: (String) -> Boolean = remember(
                        albumExpansionOverrides, albumsCollapsedByDefault, albumCount
                    ) {
                        { sectionKey ->
                            isAlbumSectionExpanded(
                                key = sectionKey,
                                overrides = albumExpansionOverrides.value,
                                collapsedByDefault = albumsCollapsedByDefault,
                                sectionCount = albumCount
                            )
                        }
                    }
                    val displayedSongs = remember(isTransitionFinished) {
                        { section: ArtistAlbumSection ->
                            if (isTransitionFinished) section.songs else section.songs.take(5)
                        }
                    }
                    val visibleSongs = remember(visibleSections, visibleSectionKeys, isSectionExpanded, displayedSongs) {
                        derivedStateOf {
                            buildMap {
                                visibleSections.forEachIndexed { index, section ->
                                    if (isSectionExpanded(visibleSectionKeys[index])) {
                                        displayedSongs(section).forEach { song -> put(song.id, song) }
                                    }
                                }
                            }
                        }
                    }
                    val anySectionExpanded = remember(
                        albumExpansionOverrides,
                        visibleSectionKeys,
                        albumsCollapsedByDefault
                    ) {
                        derivedStateOf {
                            isAnyAlbumSectionExpanded(
                                sectionKeys = visibleSectionKeys,
                                overrides = albumExpansionOverrides.value,
                                collapsedByDefault = albumsCollapsedByDefault
                            )
                        }
                    }

                    val isScrollbarEnabled = LocalShowScrollbar.current
                    val showScrollBar by remember(isScrollbarEnabled, topBarState) {
                        derivedStateOf {
                            isScrollbarEnabled && topBarState.collapseFraction > 0.95f &&
                                (lazyListState.canScrollForward || lazyListState.canScrollBackward)
                        }
                    }

                    val selectionControlsPadding =
                        if (isSelectionMode) DetailSongSelectionControlsHeight else 0.dp
                    // One spec for every row, so an opening or closing album moves the rows below
                    // it as one block.
                    val sectionPlacement = tween<IntOffset>(durationMillis = 200)
                    val sectionItems: LazyListScope.(Dp) -> Unit = { scrollbarInset ->
                        if (songs.isNotEmpty()) {
                            item(key = "artist_songs_summary", contentType = "detail_songs_summary") {
                                Row(
                                    modifier = Modifier
                                        .animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = sectionPlacement)
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, bottom = 12.dp)
                                        .padding(end = scrollbarInset),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    DetailSongsSummary(
                                        songCount = songs.size,
                                        durationMs = artistDurationMs,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (albumCount > 1) {
                                        val anyExpanded = anySectionExpanded.value
                                        ArtistAlbumsExpandAllButton(
                                            anyExpanded = anyExpanded,
                                            onClick = { viewModel.setAllAlbumSectionsExpanded(!anyExpanded) }
                                        )
                                    }
                                }
                            }
                        }
                        visibleSections.forEachIndexed { index, section ->
                            val sectionKey = visibleSectionKeys[index]
                            val isFirstSection = index == 0
                            val isLastSection = index == visibleSections.lastIndex
                            val isExpanded = isSectionExpanded(sectionKey)
                            val sectionSongs = displayedSongs(section)

                            item(
                                key = "${sectionKey}_header",
                                contentType = "artist_section_header"
                            ) {
                                CollapsibleAlbumSectionHeader(
                                    modifier = Modifier
                                        .animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = sectionPlacement)
                                        .padding(end = scrollbarInset),
                                    section = section,
                                    isExpanded = isExpanded,
                                    isFirstSection = isFirstSection,
                                    isLastSection = isLastSection,
                                    onToggleExpanded = {
                                        viewModel.setAlbumSectionExpanded(sectionKey, !isExpanded)
                                    },
                                    onOpenAlbum = {
                                        if (section.albumId != 0L && section.albumId != -1L) {
                                            navController.navigateSafely(
                                                Screen.AlbumDetail.createRoute(section.albumId)
                                            )
                                        }
                                    },
                                    onPlayAlbum = {
                                        section.songs.firstOrNull()?.let { firstSong ->
                                            playerViewModel.showAndPlaySong(
                                                firstSong,
                                                section.songs,
                                                firstSong.album,
                                                source = PlaybackQueueSource.Album(section.albumId)
                                            )
                                        }
                                    }
                                )
                            }

                            if (isExpanded) {
                                item(
                                    key = "${sectionKey}_song_group_spacer",
                                    contentType = "artist_section_spacer"
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .animateItem(
                                                fadeInSpec = tween(durationMillis = 160),
                                                fadeOutSpec = tween(durationMillis = 120),
                                                placementSpec = sectionPlacement
                                            )
                                            .padding(end = scrollbarInset)
                                            .fillMaxWidth()
                                            .height(10.dp)
                                            .background(MaterialTheme.colorScheme.songGroupContainer)
                                    )
                                }

                                itemsIndexed(
                                    items = sectionSongs,
                                    key = { _, song -> "${sectionKey}_song_${song.id}" },
                                    contentType = { _, _ -> "artist_section_song" }
                                ) { songIndex, song ->
                                    val isCurrentSong by remember(song.id, playbackHighlightState) {
                                        derivedStateOf { playbackHighlightState.value.currentSongId == song.id }
                                    }
                                    val isSongPlaying by remember(song.id, playbackHighlightState) {
                                        derivedStateOf {
                                            val h = playbackHighlightState.value
                                            h.currentSongId == song.id && h.isPlaying
                                        }
                                    }
                                    ArtistAlbumSectionSongItem(
                                        modifier = Modifier
                                            .animateItem(
                                                fadeInSpec = tween(durationMillis = 180),
                                                fadeOutSpec = tween(durationMillis = 120),
                                                placementSpec = sectionPlacement
                                            )
                                            .padding(end = scrollbarInset),
                                        song = song,
                                        trackNumber = song.trackNumber.takeIf { section.hasTrackNumbers },
                                        songIndex = songIndex,
                                        songCount = section.songs.size,
                                        isLastSection = isLastSection,
                                        isCurrentSong = isCurrentSong,
                                        isPlaying = isSongPlaying,
                                        isSelected = song.id in selection.keys,
                                        isSelectionMode = isSelectionMode,
                                        onSelectSong = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selection.toggle(song.id)
                                        },
                                        onSongClick = {
                                            playerViewModel.onSongListTap(
                                                song,
                                                section.songs,
                                                artist.name,
                                                source = PlaybackQueueSource.Artist(artist.id)
                                            )
                                        },
                                        onSwipeToQueue = swipeToQueue?.let { { it(song) } },
                                        onMoreOptionsClick = {
                                            playerViewModel.selectSongForInfo(song)
                                            showSongInfoBottomSheet = true
                                        }
                                    )
                                }
                            }

                            item(
                                key = "${sectionKey}_footer",
                                contentType = "artist_section_footer"
                            ) {
                                // Album cards sit 4dp apart, as one segmented group.
                                Spacer(
                                    modifier = Modifier
                                        .animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = sectionPlacement)
                                        .height(if (isLastSection) 24.dp else 4.dp)
                                )
                            }
                        }
                    }

                    if (isTwoPane) {
                        TwoPaneDetailLayout(
                            listState = lazyListState,
                            onBack = onBack,
                            artwork = { artworkModifier ->
                                val imageUrl = uiState.effectiveImageUrl?.takeIf { it.isNotBlank() }
                                if (imageUrl != null) {
                                    SmartImage(
                                        model = imageUrl,
                                        contentDescription = artist.name,
                                        contentScale = ContentScale.Crop,
                                        targetSize = Size(1024, 1024),
                                        modifier = artworkModifier.clip(CircleShape)
                                    )
                                } else {
                                    MusicIconPattern(modifier = artworkModifier.clip(CircleShape))
                                }
                            },
                            hero = {
                                MediaDetailHero(
                                    title = artistLabel(artist.name),
                                    metaLine = albumCountLabel.takeIf { albumCount > 0 },
                                    onShuffle = onHeroShuffle,
                                    onPlay = onHeroPlay,
                                    playState = heroPlayState,
                                    menuActions = artistMenuActions,
                                    enabled = songs.isNotEmpty()
                                )
                            },
                            topEndAction = {
                                Row {
                                    downloadButton?.invoke(Modifier)
                                    ArtistImageMenuButton(
                                        hasCustomImage = !artist.customImageUri.isNullOrBlank(),
                                        onChangeImage = { imagePickerLauncher.launch("image/*") },
                                        onClearCustomImage = { viewModel.clearCustomImage() }
                                    )
                                }
                            },
                            extraBottomPadding = selectionControlsPadding,
                            listContent = sectionItems
                        )
                    } else {
                        // Artwork behind the list so the hero can ride up over its lower part.
                        CollapsingCoverBackdrop(topBarState) {
                            val imageUrl = uiState.effectiveImageUrl?.takeIf { it.isNotBlank() }
                            if (imageUrl != null) {
                                SmartImage(
                                    model = imageUrl,
                                    contentDescription = artist.name,
                                    contentScale = ContentScale.Crop,
                                    targetSize = headerImageRequestSize,
                                    allowHardware = true,
                                    crossfadeDurationMillis = 0
                                )
                            } else {
                                MusicIconPattern()
                            }
                        }

                        val albumCardInset = detailScrollbarInset
                        LazyColumn(
                            state = lazyListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .offset { IntOffset(0, topBarState.listOffsetPx(heroOverlapPx)) },
                            contentPadding = PaddingValues(
                                top = listTopPadding,
                                start = columnSidePadding,
                                // Only album cards make room for the scrollbar, so the hero stays centered.
                                end = columnSidePadding,
                                bottom = listBottomPadding + selectionControlsPadding
                            )
                        ) {
                            item(key = "artist_hero", contentType = "artist_hero") {
                                MediaDetailHero(
                                    title = artistLabel(artist.name),
                                    // Song count and total length live in the summary above the list.
                                    metaLine = albumCountLabel.takeIf { albumCount > 0 },
                                    onShuffle = onHeroShuffle,
                                    onPlay = onHeroPlay,
                                    playState = heroPlayState,
                                    menuActions = artistMenuActions,
                                    enabled = songs.isNotEmpty(),
                                    modifier = Modifier.padding(bottom = 8.dp),
                                    dock = heroDock
                                )
                            }
                            sectionItems(albumCardInset)
                        }

                        if (showScrollBar) {
                            ExpressiveScrollBar(
                                listState = lazyListState,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(
                                        top = minTopBarHeight + DetailHeroPinnedActionsHeight + 4.dp,
                                        bottom = listBottomPadding + selectionControlsPadding
                                    )
                            )
                        }

                        DetailTopBar(
                            title = artistLabel(artist.name),
                            subtitle = formatSongCount(songs.size),
                            state = topBarState,
                            dock = heroDock,
                            onBackClick = onBack,
                            titleEndPadding = titleEndPadding
                        ) {
                            downloadButton?.invoke(Modifier.padding(top = 4.dp))
                            ArtistImageMenuButton(
                                hasCustomImage = !artist.customImageUri.isNullOrBlank(),
                                onChangeImage = { imagePickerLauncher.launch("image/*") },
                                onClearCustomImage = { viewModel.clearCustomImage() },
                                modifier = Modifier.padding(end = 12.dp, top = 4.dp)
                            )
                        }

                        DetailHeroFloatingLayer(
                            title = artistLabel(artist.name),
                            dock = heroDock,
                            listState = lazyListState,
                            onShuffle = onHeroShuffle,
                            onPlay = onHeroPlay,
                            menuActions = artistMenuActions,
                            playState = heroPlayState,
                            enabled = songs.isNotEmpty(),
                            metaLine = albumCountLabel.takeIf { albumCount > 0 }
                        )
                    }
                    DetailSongSelectionControls(
                        selection = selection,
                        visibleSongs = { visibleSongs.value },
                        favoriteSongIds = favoriteIds,
                        playerViewModel = playerViewModel,
                        playlistViewModel = playlistViewModel,
                        bottomBarHeight = bottomBarHeightDp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = selectionBottomPadding)
                    )
                }
            }
        }
    }

    if (showArtistPlaylistSheet && uiState.songs.isNotEmpty()) {
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
        val artistSongs = remember(uiState.songs) { uiState.songs.toImmutableList() }
        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = artistSongs,
            onDismiss = { showArtistPlaylistSheet = false },
            bottomBarHeight = bottomBarHeightDp,
            playerViewModel = playerViewModel,
        )
    }

    if (showSongInfoBottomSheet && selectedSongForInfo != null) {
        val currentSong = selectedSongForInfo
        val isFavorite = remember(currentSong?.id, favoriteIds) {
            currentSong?.let { favoriteIds.contains(it.id) } ?: false
        }

        if (currentSong != null) {
            val removeFromListTrigger = remember(uiState.songs) {
                {
                    viewModel.removeSongFromAlbumSection(currentSong.id)
                }
            }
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
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(currentSong)
                    showSongInfoBottomSheet = false
                },
                onAddToPlayList = {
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
                removeFromListTrigger = removeFromListTrigger
            )
            if (showPlaylistBottomSheet) {
                val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

                PlaylistBottomSheet(
                    playlistUiState = playlistUiState,
                    songs = persistentListOf(currentSong),
                    onDismiss = { showPlaylistBottomSheet = false },
                    bottomBarHeight = bottomBarHeightDp,
                    playerViewModel = playerViewModel,
                )
            }
        }
    }
    }
}

private val SectionOuterCorner = 24.dp
private val SectionInnerCorner = 8.dp

/** "Collapse all" while any album shows its songs, "Expand all" once every album is collapsed. */
@Composable
private fun ArtistAlbumsExpandAllButton(
    anyExpanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val height = ButtonDefaults.ExtraSmallContainerHeight
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = height),
        contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = true)
    ) {
        Icon(
            imageVector = if (anyExpanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.iconSizeFor(height))
        )
        Spacer(modifier = Modifier.width(ButtonDefaults.iconSpacingFor(height)))
        Text(
            text = stringResource(
                if (anyExpanded) R.string.artist_page_collapse_all_albums else R.string.artist_page_expand_all_albums
            ),
            style = ButtonDefaults.textStyleFor(height),
            maxLines = 1
        )
    }
}

@Composable
private fun CollapsibleAlbumSectionHeader(
    section: ArtistAlbumSection,
    isExpanded: Boolean,
    isFirstSection: Boolean,
    isLastSection: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenAlbum: () -> Unit,
    modifier: Modifier = Modifier,
    onPlayAlbum: () -> Unit
) {
    val expandIconRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "ArtistAlbumExpandRotation"
    )
    val songCountText = formatSongCount(section.songs.size)
    val subtitle = remember(section.year, section.genre, songCountText) {
        // The genre goes last so a long one is what gets ellipsized, not the song count.
        listOfNotNull(
            section.year?.takeIf { it > 0 }?.toString(),
            songCountText,
            section.genre
        ).joinToString(" • ")
    }

    val containerColor = MaterialTheme.colorScheme.songGroupContainer
    // Album cards form one segmented group: only the group's outer corners stay round.
    val top = if (isFirstSection) SectionOuterCorner else SectionInnerCorner
    val bottom = when {
        isExpanded -> 0.dp
        isLastSection -> SectionOuterCorner
        else -> SectionInnerCorner
    }
    val shape = appCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val canOpenAlbum = section.albumId != 0L && section.albumId != -1L
            val openAlbumLabel = stringResource(
                R.string.presentation_batch_d_cd_open_album_title,
                section.title
            )
            SmartImage(
                model = section.albumArtUriString,
                contentDescription = if (canOpenAlbum) openAlbumLabel else section.title,
                targetSize = rememberArtworkTargetSize(52.dp),
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .then(
                        if (canOpenAlbum) {
                            Modifier.clickable(
                                role = Role.Button,
                                onClickLabel = openAlbumLabel,
                                onClick = onOpenAlbum
                            )
                        } else {
                            Modifier
                        }
                    )
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = albumLabel(section.title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.albumTitleMarquee(section.title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalIconButton(
                onClick = onPlayAlbum,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                )
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.presentation_batch_d_cd_play_title, section.title))
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (isExpanded) {
                    stringResource(R.string.presentation_batch_d_cd_collapse_title, section.title)
                } else {
                    stringResource(R.string.presentation_batch_d_cd_expand_title, section.title)
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer {
                    rotationZ = expandIconRotation
                }
            )
        }
    }
}

@Composable
private fun ArtistAlbumSectionSongItem(
    modifier: Modifier = Modifier,
    song: Song,
    trackNumber: Int?,
    songIndex: Int,
    songCount: Int,
    isLastSection: Boolean,
    isCurrentSong: Boolean,
    isPlaying: Boolean,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onSelectSong: () -> Unit,
    onSongClick: () -> Unit,
    onSwipeToQueue: (() -> Unit)?,
    onMoreOptionsClick: () -> Unit
) {
    val isLastSong = songIndex == songCount - 1

    val songItemShape = getSegmentedItemShape(
        index = songIndex,
        count = songCount,
        outerRadius = SegmentedItemShapeDefaults.CardOuterCornerRadius
    )

    val containerShape = if (isLastSong) {
        val bottom = if (isLastSection) SectionOuterCorner else SectionInnerCorner
        appCornerShape(bottomEnd = bottom, bottomStart = bottom)
    } else {
        RectangleShape
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.songGroupContainer, containerShape)
            .padding(horizontal = 8.dp)
    ) {
        Column {
            if (songIndex > 0) {
                Spacer(modifier = Modifier.height(4.dp))
            }

            EnhancedSongListItem(
                modifier = Modifier.fillMaxWidth(),
                song = song,
                isCurrentSong = isCurrentSong,
                isPlaying = isPlaying,
                isSelected = isSelected,
                isSelectionMode = isSelectionMode,
                onLongPress = onSelectSong,
                showAlbumArt = false,
                trackNumber = trackNumber,
                customShape = songItemShape,
                onSwipeToQueue = onSwipeToQueue,
                onMoreOptionsClick = { onMoreOptionsClick() },
                onClick = onSongClick
            )

            if (isLastSong) {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ArtistImageMenuButton(
    hasCustomImage: Boolean,
    onChangeImage: () -> Unit,
    onClearCustomImage: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showImageMenu by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        FilledIconButton(
            onClick = { showImageMenu = true },
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = stringResource(R.string.presentation_batch_d_edit_artist_image_cd)
            )
        }

        ExpressiveDropdownMenu(
            expanded = showImageMenu,
            onDismissRequest = { showImageMenu = false },
            actions = artistImageMenuActions(
                hasCustomImage = hasCustomImage,
                onChangeImage = onChangeImage,
                onClearCustomImage = onClearCustomImage
            )
        )
    }
}

@Composable
private fun MusicIconPattern(modifier: Modifier = Modifier) {
    val color1 = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.1f)
    val color2 = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)

    Box(modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer)) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = 76.dp, y = 72.dp)
                .size(60.dp)
                .graphicsLayer { rotationZ = -12f }
        )
        Icon(
            imageVector = Icons.Default.GraphicEq,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 4.dp, y = 78.dp)
                .size(50.dp)
                .graphicsLayer { rotationZ = 18f }
        )
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 4.dp, y = (-70).dp)
                .size(70.dp)
                .graphicsLayer { rotationZ = 12f }
        )
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(x = 14.dp, y = (-6).dp)
                .size(60.dp)
                .graphicsLayer { rotationZ = 14f }
        )
        Icon(
            imageVector = Icons.Rounded.SurroundSound,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(x = (-24).dp, y = 32.dp)
                .size(80.dp)
                .graphicsLayer { rotationZ = 10f }
        )
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null, tint = color1,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = (-18).dp, y = (-138).dp)
                .size(45.dp)
                .graphicsLayer { rotationZ = -18f }
        )
        Icon(
            imageVector = Icons.Rounded.Headphones,
            contentDescription = null, tint = color2,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = 72.dp, y = 34.dp)
                .size(45.dp)
                .graphicsLayer { rotationZ = -8f }
        )
    }
}

@Composable
private fun artistImageMenuActions(
    hasCustomImage: Boolean,
    onChangeImage: () -> Unit,
    onClearCustomImage: () -> Unit
): ImmutableList<DetailHeroMenuAction> {
    val changePhoto = stringResource(R.string.presentation_batch_d_change_photo)
    val resetToDefault = stringResource(R.string.presentation_batch_d_reset_to_default)
    return remember(hasCustomImage, changePhoto, resetToDefault, onChangeImage, onClearCustomImage) {
        val changePhotoAction = DetailHeroMenuAction(changePhoto, Icons.Rounded.AddAPhoto, onChangeImage)
        if (hasCustomImage) {
            persistentListOf(
                changePhotoAction,
                DetailHeroMenuAction(resetToDefault, Icons.Rounded.Delete, onClearCustomImage)
            )
        } else {
            persistentListOf(changePhotoAction)
        }
    }
}
