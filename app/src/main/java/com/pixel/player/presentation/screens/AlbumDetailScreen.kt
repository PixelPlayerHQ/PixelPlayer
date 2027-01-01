package com.pixel.player.presentation.screens

import com.pixel.player.ui.theme.withTitleFont

import com.pixel.player.presentation.components.rememberSwipeToQueue
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.navigateSafelyReplacing
import com.pixel.player.presentation.components.DetailHeroArtistChip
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
import com.pixel.player.presentation.components.rememberDetailHeroDock
import com.pixel.player.presentation.components.DetailHeroMenuAction
import com.pixel.player.presentation.components.expressive.rememberCollectionPlayMenuActions
import com.pixel.player.presentation.components.expressive.rememberCollectionRadioStarter
import com.pixel.player.presentation.screens.search.components.GenreTypography
import com.pixel.player.ui.theme.LocalVariedAlbumTitles
import com.pixel.player.presentation.utils.getSegmentedItemShape

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.ui.theme.LocalShowScrollbar
import com.pixel.player.ui.theme.withPresetSurfaces
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.presentation.components.CollapsingCoverBackdrop
import com.pixel.player.presentation.components.CollectionDownloadButton
import com.pixel.player.presentation.components.DetailTopBar
import com.pixel.player.presentation.components.HeroCoverOverlap
import com.pixel.player.presentation.components.detailScrollbarInset
import com.pixel.player.presentation.components.listOffsetPx
import com.pixel.player.presentation.components.rememberCollapsibleTopBarState
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.LocalNavBarLayout
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.ReportPageColor
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.SongInfoBottomSheet
import com.pixel.player.presentation.components.resolveNavBarOccupiedHeight
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.viewmodel.AlbumDetailViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.youtube.AlbumSearchLine
import com.pixel.player.presentation.youtube.CompleteAlbumViewModel
import com.pixel.player.presentation.youtube.YouTubeLoad
import com.pixel.player.presentation.youtube.messageRes
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.formatSongCount
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AlbumDetailScreen(
    albumId: String,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    viewModel: AlbumDetailViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    completeAlbumViewModel: CompleteAlbumViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playbackHighlightState = playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val isMiniPlayerVisible by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val swipeToQueue = rememberSwipeToQueue(playerViewModel)
    val completedOfflineUris by viewModel.completedOfflineUris.collectAsStateWithLifecycle()
    val excludedAlbumIds by viewModel.excludedAlbumIds.collectAsStateWithLifecycle()
    val albumArtist by viewModel.albumArtist.collectAsStateWithLifecycle()
    val isYouTubeOn by completeAlbumViewModel.isYouTubeOn.collectAsStateWithLifecycle()
    val isSearchingAlbum by completeAlbumViewModel.isSearching.collectAsStateWithLifecycle()
    var showAlbumPlaylistSheet by remember { mutableStateOf(false) }

    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val useNavigationRail = currentWindowAdaptiveInfoV2().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(LocalNavBarLayout.current, systemNavBarInset, useNavigationRail)
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    val isDarkTheme = LocalPixelPlayerDarkTheme.current
    val baseColorScheme = MaterialTheme.colorScheme
    val albumArtUri = uiState.album?.albumArtUriString?.takeIf { it.isNotBlank() }
    val albumColorSchemeFlow = remember(albumArtUri) {
        albumArtUri?.let { playerViewModel.themeStateHolder.getAlbumColorSchemeFlow(it) }
    }
    val albumColorSchemePair = albumColorSchemeFlow?.collectAsStateWithLifecycle()?.value
    val albumColorScheme = remember(albumColorSchemePair, isDarkTheme, baseColorScheme) {
        albumColorSchemePair?.let { pair -> if (isDarkTheme) pair.dark else pair.light }
            ?: baseColorScheme
    }.withPresetSurfaces()
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val density = LocalDensity.current
    val goBack = rememberBackAction(navController)
    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)
    CloseRemovedDetailPage(uiState.isRemoved, goBack)
    val resources = LocalResources.current
    LaunchedEffect(completeAlbumViewModel, resources) {
        completeAlbumViewModel.results.collect { result ->
            when (result) {
                is YouTubeLoad.Ready -> {
                    val browseId = result.value
                    if (browseId == null) {
                        playerViewModel.sendToast(resources.getString(R.string.youtube_album_not_found))
                    } else {
                        navController.navigateSafely(Screen.YouTubeCollection.createRoute(browseId))
                    }
                }
                is YouTubeLoad.Failed -> playerViewModel.sendToast(resources.getString(result.problem.messageRes))
                YouTubeLoad.Loading -> Unit
            }
        }
    }
    DisposableEffect(completeAlbumViewModel) { onDispose(completeAlbumViewModel::cancel) }
    val layoutMode = rememberDetailLayoutMode()
    val columnSidePadding = detailColumnSidePadding(layoutMode, windowWidth)

    MaterialTheme(
        colorScheme = albumColorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes
    ) {

        val listBottomPadding = (if (isMiniPlayerVisible) MiniPlayerHeight else 0.dp) + 96.dp

        when {
            uiState.album == null -> DetailPageStatus(
                error = uiState.error,
                onRetry = viewModel::retry,
                onBack = goBack
            )

            else -> {
                val album = uiState.album!!
                val songs = uiState.songs
                val immutableSongs = remember(songs) { songs.toImmutableList() }
                val cloudSongs = remember(songs) {
                    CloudOfflineRepository.downloadCandidates(songs)
                }
                val allCloudSongsDownloaded = remember(cloudSongs, completedOfflineUris) {
                    cloudSongs.isNotEmpty() && cloudSongs.all { it.contentUriString in completedOfflineUris }
                }
                val songsByDisc = remember(songs) {
                    songs.groupBy { it.discNumber ?: 1 }
                }
                val hasTrackNumbers = remember(songs) { songs.any { it.trackNumber > 0 } }
                val lazyListState = rememberLazyListState()
                // The genre most tracks share, split so "House; Electronic" counts as both.
                val albumGenre = remember(songs) {
                    GenreParser.dominantGenre(songs.map { it.genre })
                }
                val albumDurationMs = remember(songs) { songs.sumOf { it.duration } }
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
                            album.title,
                            startAtZero = true,
                            source = PlaybackQueueSource.Album(album.id)
                        )
                    }
                }
                val onHeroPlay: () -> Unit = {
                    if (heroPlayState == HeroPlayState.Idle) {
                        songs.firstOrNull()?.let { first ->
                            playerViewModel.showAndPlaySong(
                                first,
                                songs,
                                album.title,
                                source = PlaybackQueueSource.Album(album.id),
                                startUnshuffled = true
                            )
                        }
                    } else {
                        playerViewModel.playPause()
                    }
                }
                val startCollectionRadio = rememberCollectionRadioStarter(playerViewModel)
                val albumMixExclusionLabel = stringResource(
                    if (album.id in excludedAlbumIds) R.string.mix_include_album else R.string.mix_exclude_album
                )
                // Songs of a server don't count as the user's own on YouTube Music, so an album of
                // only those would show nothing to complete.
                val canComplete = remember(songs, isYouTubeOn) {
                    isYouTubeOn && songs.any { song ->
                        SongSource.of(song).let { it == SongSource.LOCAL || it == SongSource.YOUTUBE }
                    }
                }
                val completeAlbumLabel = stringResource(R.string.youtube_album_complete)
                val albumExtraActions = remember(
                    albumMixExclusionLabel, completeAlbumLabel, album, songs, canComplete
                ) {
                    buildList {
                        if (canComplete) {
                            add(
                                DetailHeroMenuAction(completeAlbumLabel, Icons.Rounded.LibraryAdd) {
                                    completeAlbumViewModel.search(album, songs)
                                }
                            )
                        }
                        add(
                            DetailHeroMenuAction(albumMixExclusionLabel, Icons.Rounded.Block) {
                                viewModel.toggleAlbumMixExclusion(album.id)
                            }
                        )
                    }
                }
                val albumMenuActions = rememberCollectionPlayMenuActions(
                    onPlayNext = { if (songs.isNotEmpty()) playerViewModel.addSelectedAsNext(songs) },
                    onAddToQueue = { if (songs.isNotEmpty()) playerViewModel.addSelectedToQueue(songs) },
                    onPlayLast = { if (songs.isNotEmpty()) playerViewModel.addSelectedLast(songs) },
                    onStartRadio = { startCollectionRadio(songs, album.title) },
                    onAddToPlaylist = { showAlbumPlaylistSheet = true },
                    extra = albumExtraActions
                )
                val albumHomePin = remember(album.id) { HomePin.Album(album.id) }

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

                val heroOverlapPx = with(density) { HeroCoverOverlap.toPx() }
                val listTopPadding = minTopBarHeight + 8.dp
                val listTopPaddingPx = with(density) { listTopPadding.toPx() }
                // Same per-album variable-font title as the album cards in the Library.
                val variedTitles = LocalVariedAlbumTitles.current
                val heroTitleStyle = remember(album.id, album.title, variedTitles) {
                    GenreTypography.getGenreStyle(album.id.toString(), album.title, isVaried = variedTitles)
                }.withTitleFont()
                val heroMetaLine = listOfNotNull(
                    albumGenre,
                    album.year.takeIf { it > 0 }?.toString()
                ).joinToString(" · ").ifBlank { null }
                // Drawn by the floating layer, with a same-sized placeholder in the list.
                val heroChip: @Composable () -> Unit = {
                    val artistName = album.albumArtist?.takeIf { it.isNotBlank() } ?: album.artist
                    DetailHeroArtistChip(
                        name = artistLabel(artistName),
                        imageUrl = albumArtist?.effectiveImageUrl,
                        onClick = albumArtist?.let { artist ->
                            {
                                navController.navigateSafelyReplacing(
                                    route = Screen.ArtistDetail.createRoute(artist.id),
                                    patternToPop = Screen.ArtistDetail.route
                                )
                            }
                        }
                    )
                }
                val showDownloadAction = cloudSongs.isNotEmpty()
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
                    // The bar keeps the download action on the right when the album has cloud songs.
                    collapsedTitleEndPadding = if (showDownloadAction) 88.dp else 24.dp,
                    titleStyle = heroTitleStyle
                )

                val onDownloadClick: () -> Unit = {
                    if (allCloudSongsDownloaded) viewModel.removeAlbumDownloads(cloudSongs)
                    else viewModel.downloadAlbum(cloudSongs)
                }
                val songItems: LazyListScope.(Dp) -> Unit = { scrollbarInset ->
                    if (isSearchingAlbum) {
                        item(key = "album_search", contentType = "album_search") {
                            AlbumSearchLine(
                                onCancel = completeAlbumViewModel::cancel,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                    if (songs.isNotEmpty()) {
                        item(key = "album_songs_summary", contentType = "detail_songs_summary") {
                            DetailSongsSummary(
                                songCount = songs.size,
                                durationMs = albumDurationMs,
                                modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp)
                            )
                        }
                    }
                    songsByDisc.forEach { (discNumber, discSongs) ->
                        if (songsByDisc.size > 1) {
                            item(key = "disc_header_$discNumber") {
                                Text(
                                    text = stringResource(R.string.disc_number_header, discNumber),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .padding(top = 16.dp, bottom = 8.dp, start = 8.dp)
                                )
                            }
                        }
                        itemsIndexed(
                            items = discSongs,
                            key = { _, song -> "album_song_${song.id}" },
                            contentType = { _, _ -> "album_song" }
                        ) { index, song ->
                            LibraryPlaybackAwareSongItem(
                                modifier = Modifier.padding(end = scrollbarInset),
                                song = song,
                                playbackHighlightState = playbackHighlightState,
                                customShape = getSegmentedItemShape(index, discSongs.size),
                                showAlbumArt = false,
                                trackNumber = song.trackNumber.takeIf { hasTrackNumbers },
                                onSwipeToQueue = swipeToQueue?.let { { it(song) } },
                                onMoreOptionsClick = {
                                    playerViewModel.selectSongForInfo(song)
                                    showSongInfoBottomSheet = true
                                },
                                onClick = {
                                    playerViewModel.onSongListTap(
                                        song,
                                        songs,
                                        album.title,
                                        source = PlaybackQueueSource.Album(album.id)
                                    )
                                }
                            )
                        }
                    }
                }

                ReportPageColor(MaterialTheme.colorScheme.surface)
                if (layoutMode == DetailLayoutMode.TwoPane) {
                    TwoPaneDetailLayout(
                        listState = lazyListState,
                        onBack = goBack,
                        artwork = { artworkModifier ->
                            SmartImage(
                                model = album.albumArtUriString,
                                contentDescription = stringResource(R.string.album_cover_for, album.title),
                                contentScale = ContentScale.Crop,
                                targetSize = Size(1024, 1024),
                                modifier = artworkModifier.clip(RoundedCornerShape(28.dp))
                            )
                        },
                        hero = {
                            MediaDetailHero(
                                title = albumLabel(album.title),
                                metaLine = heroMetaLine,
                                chip = heroChip,
                                onShuffle = onHeroShuffle,
                                onPlay = onHeroPlay,
                                playState = heroPlayState,
                                menuActions = albumMenuActions,
                                enabled = songs.isNotEmpty(),
                                titleStyle = heroTitleStyle,
                                homePin = albumHomePin
                            )
                        },
                        topEndAction = if (showDownloadAction) {
                            {
                                CollectionDownloadButton(
                                    allDownloaded = allCloudSongsDownloaded,
                                    downloadLabel = R.string.cloud_album_download,
                                    onClick = onDownloadClick
                                )
                            }
                        } else {
                            null
                        },
                        itemSpacing = 4.dp,
                        listContent = songItems
                    )
                } else Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            color = MaterialTheme.colorScheme.surface
                        )
                        .nestedScroll(topBarState.nestedScrollConnection)
                ) {
                    val isScrollbarEnabled = LocalShowScrollbar.current
                    val showScrollBar by remember(isScrollbarEnabled, topBarState) {
                        derivedStateOf {
                            isScrollbarEnabled && topBarState.collapseFraction > 0.95f &&
                                (lazyListState.canScrollForward || lazyListState.canScrollBackward)
                        }
                    }

                    // Artwork + gradient sit behind the list so the hero can ride up over the
                    // lower part of the image; only the bar (back button, collapsed title,
                    // download action) is drawn above the list.
                    CollapsingCoverBackdrop(topBarState) {
                        SmartImage(
                            model = album.albumArtUriString,
                            contentDescription = stringResource(R.string.album_cover_for, album.title),
                            contentScale = ContentScale.Crop,
                            targetSize = headerImageRequestSize,
                            allowHardware = true,
                            crossfadeDurationMillis = 0
                        )
                    }

                    val songRowInset = detailScrollbarInset
                    LazyColumn(
                        state = lazyListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .offset { IntOffset(0, topBarState.listOffsetPx(heroOverlapPx)) },
                        contentPadding = PaddingValues(
                            top = listTopPadding,
                            start = columnSidePadding,
                            // Only song rows make room for the scrollbar, so the hero stays centered.
                            end = columnSidePadding,
                            bottom = listBottomPadding
                        ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item(key = "album_hero", contentType = "album_hero") {
                            MediaDetailHero(
                                title = albumLabel(album.title),
                                metaLine = heroMetaLine,
                                chip = heroChip,
                                onShuffle = onHeroShuffle,
                                onPlay = onHeroPlay,
                                playState = heroPlayState,
                                menuActions = albumMenuActions,
                                enabled = songs.isNotEmpty(),
                                dock = heroDock,
                                titleStyle = heroTitleStyle,
                                homePin = albumHomePin
                            )
                        }
                        songItems(songRowInset)
                    }

                    if (showScrollBar) {
                        ExpressiveScrollBar(
                            listState = lazyListState,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(
                                    top = minTopBarHeight + DetailHeroPinnedActionsHeight + 4.dp,
                                    bottom = listBottomPadding
                                )
                        )
                    }

                    DetailTopBar(
                        title = albumLabel(album.title),
                        subtitle = "${artistLabel(album.artist)} • ${formatSongCount(songs.size)}",
                        state = topBarState,
                        dock = heroDock,
                        onBackClick = goBack,
                        titleEndPadding = if (showDownloadAction) 88.dp else 24.dp
                    ) {
                        if (showDownloadAction) {
                            CollectionDownloadButton(
                                allDownloaded = allCloudSongsDownloaded,
                                downloadLabel = R.string.cloud_album_download,
                                onClick = onDownloadClick,
                                modifier = Modifier.padding(end = 12.dp, top = 4.dp)
                            )
                        }
                    }

                    DetailHeroFloatingLayer(
                        title = albumLabel(album.title),
                        dock = heroDock,
                        listState = lazyListState,
                        onShuffle = onHeroShuffle,
                        onPlay = onHeroPlay,
                        menuActions = albumMenuActions,
                        playState = heroPlayState,
                        enabled = songs.isNotEmpty(),
                        titleStyle = heroTitleStyle,
                        metaLine = heroMetaLine,
                        chip = heroChip,
                        homePin = albumHomePin
                    )
                }

                if (showAlbumPlaylistSheet && immutableSongs.isNotEmpty()) {
                    val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
                    PlaylistBottomSheet(
                        playlistUiState = playlistUiState,
                        songs = immutableSongs,
                        onDismiss = { showAlbumPlaylistSheet = false },
                        bottomBarHeight = bottomBarHeightDp,
                        playerViewModel = playerViewModel
                    )
                }
            }
        }
        if (showSongInfoBottomSheet && selectedSongForInfo != null) {
            val currentSong = selectedSongForInfo
            val isFavorite = remember(currentSong?.id, favoriteIds) {
                derivedStateOf { currentSong?.let { favoriteIds.contains(it.id) } }
            }.value ?: false

            if (currentSong != null) {
                val removeFromListTrigger = remember(uiState.songs) {
                    {
                        viewModel.update(uiState.songs.filterNot { it.id == currentSong.id })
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
                        showPlaylistBottomSheet = true;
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
                        playerViewModel = playerViewModel
                    )
                }
            }
        }
    }
}
