package com.pixel.player.presentation.screens

import com.pixel.player.ui.theme.withTitleFont

import com.pixel.player.presentation.navigation.navigateSafely

import android.content.Intent
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeExtendedFloatingActionButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.CollagePattern
import com.pixel.player.data.preferences.HomeSection
import com.pixel.player.data.youtube.YouTubeStation
import com.pixel.player.presentation.components.AlbumArtCollage
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.collage.HomeCollageWideRowPadding
import com.pixel.player.presentation.components.collage.HomeCollageWideWeight
import com.pixel.player.presentation.components.collage.homeCollageHeight
import com.pixel.player.presentation.components.collage.homeCollagePadding
import com.pixel.player.presentation.components.collage.homeCollageSideBySide
import com.pixel.player.presentation.components.collage.homeWindowWidth
import com.pixel.player.presentation.components.BetaInfoBottomSheet
import com.pixel.player.presentation.components.DailyMixSection
import com.pixel.player.presentation.components.HomeGradientTopBar
import com.pixel.player.presentation.components.HomeOptionsBottomSheet
import com.pixel.player.presentation.components.LocalNavBarLayout
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.SmartMixEntry
import com.pixel.player.presentation.components.ContinueListeningCard
import com.pixel.player.presentation.components.HomeMediaCarousel
import com.pixel.player.presentation.components.HomeMediaItem
import com.pixel.player.presentation.components.JumpBackInMinItems
import com.pixel.player.presentation.components.buildJumpBackInItems
import com.pixel.player.presentation.viewmodel.JumpBackInViewModel
import androidx.compose.runtime.Immutable
import com.pixel.player.presentation.components.WhatsNewDialog
import com.pixel.player.presentation.components.WholeWordAutoSize
import com.pixel.player.presentation.components.whatsNewAnchorBounds
import com.pixel.player.presentation.components.RecentlyAddedSection
import com.pixel.player.presentation.components.RecentlyPlayedSection
import com.pixel.player.presentation.components.RecentlyPlayedSectionMinSongsToShow
import com.pixel.player.presentation.components.RecentlyPlayedSongOptionsSheet
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.StatsOverviewCard
import com.pixel.player.presentation.components.mainScreenBottomGradientLayer
import com.pixel.player.presentation.components.resolveMainScreenBottomGradientHeight
import com.pixel.player.presentation.model.RecentlyPlayedSongUiModel
import com.pixel.player.presentation.model.collectRecentlyPlayedSongIds
import com.pixel.player.presentation.model.mapRecentlyPlayedSongs
import com.pixel.player.presentation.components.subcomps.PlayingEqIcon
import com.pixel.player.presentation.navigation.MusicPage
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.open
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.components.StreamingProviderSheet
import com.pixel.player.presentation.recap.RecapHomeCard
import com.pixel.player.presentation.utils.collectSliceAsState
import com.pixel.player.presentation.viewmodel.HomeCollageSettings
import com.pixel.player.presentation.viewmodel.HomePinsViewModel
import com.pixel.player.presentation.viewmodel.HomeSectionsViewModel
import com.pixel.player.presentation.viewmodel.HomeStatsOverviewState
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.RecapEntryViewModel
import com.pixel.player.presentation.viewmodel.SmartMixTarget
import com.pixel.player.presentation.viewmodel.SmartMixViewModel
import com.pixel.player.presentation.viewmodel.StatsViewModel
import com.pixel.player.presentation.viewmodel.StreamingProviderLoginViewModel
import com.pixel.player.presentation.viewmodel.sharedPlayerViewModel
import com.pixel.player.presentation.youtube.YouTubeStationEvents
import com.pixel.player.presentation.youtube.YouTubeStationsSection
import com.pixel.player.presentation.youtube.YouTubeStationsViewModel
import com.pixel.player.presentation.youtube.openYouTubeDiscover
import com.pixel.player.presentation.youtube.rememberPlayingQueueName
import com.pixel.player.ui.theme.ExpTitleTypography
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.pixel.player.ui.theme.ShapeCache
import com.pixel.player.ui.theme.appCornerShape
import androidx.compose.ui.res.stringResource
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.components.rememberSheetCloser
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel

private const val HomeLoadingPlaceholderMinDurationMillis = 1200L
private const val HomeScrollRestoreGraceMillis = 1_500L
private const val HomeRecentlyPlayedMaxSongs = 64
private const val ContinueListeningItemKey = "continue_listening"

/** A Home song a long press opened options for, with the queue that playing it from there uses. */
private data class HomeSongOptions(
    val song: Song,
    val queueSongs: ImmutableList<Song>,
    val queueName: String,
    /** Play builds the full library queue, as tapping a Home library preview does. */
    val playFromLibrary: Boolean = false
)

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    navController: NavController,
    paddingValuesParent: PaddingValues,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel(),
    smartMixViewModel: SmartMixViewModel = hiltViewModel(),
    onOpenSidebar: () -> Unit
) {
    val statsViewModel: StatsViewModel = hiltViewModel()
    val recapEntryViewModel: RecapEntryViewModel = hiltViewModel()
    val homeSectionsViewModel: HomeSectionsViewModel = hiltViewModel()
    // Null until the settings are read. Nothing below is collected for a section that is hidden.
    val sections by homeSectionsViewModel.sections.collectAsStateWithLifecycle()
    val showsYourMix = sections?.shows(HomeSection.YOUR_MIX) == true
    val showsStations = sections?.shows(HomeSection.STATIONS) == true
    val showsRecap = sections?.shows(HomeSection.RECAP) == true
    val showsContinueListening = sections?.shows(HomeSection.CONTINUE_LISTENING) == true
    val showsPinned = sections?.shows(HomeSection.PINNED) == true
    val showsDailyMix = sections?.shows(HomeSection.DAILY_MIX) == true
    val showsJumpBackIn = sections?.shows(HomeSection.JUMP_BACK_IN) == true
    val showsRecentlyPlayed = sections?.shows(HomeSection.RECENTLY_PLAYED) == true
    val showsRecentlyAdded = sections?.shows(HomeSection.RECENTLY_ADDED) == true
    val showsStats = sections?.shows(HomeSection.LISTENING_STATS) == true

    val collageSettings by playerViewModel.homeCollageSettings.collectIf(showsYourMix) { HomeCollageSettings() }
    // Your Mix falls back to the songs of Daily Mix and Recently added.
    val dailyMixSongs by playerViewModel.dailyMixSongs
        .collectIf(showsYourMix || showsDailyMix) { persistentListOf<Song>() }
    val curatedYourMixSongs by playerViewModel.yourMixSongs.collectIf(showsYourMix) { persistentListOf<Song>() }
    val homeMixPreviewSongs by playerViewModel.homeMixPreviewSongs
        .collectIf(showsYourMix || showsRecentlyAdded) { persistentListOf<Song>() }
    val isPlayerSheetExpanded by playerViewModel.sheetState.collectSliceAsState { it == PlayerSheetState.EXPANDED }
    val lifecycleOwner = LocalLifecycleOwner.current

    val usesFallbackHomeMix = remember(curatedYourMixSongs, dailyMixSongs) {
        curatedYourMixSongs.isEmpty() && dailyMixSongs.isEmpty()
    }
    val yourMixSongs = remember(curatedYourMixSongs, dailyMixSongs, homeMixPreviewSongs) {
        when {
            curatedYourMixSongs.isNotEmpty() -> curatedYourMixSongs
            dailyMixSongs.isNotEmpty() -> dailyMixSongs
            else -> homeMixPreviewSongs
        }
    }
    var homePlaceholderRefreshGeneration by rememberSaveable { mutableIntStateOf(0) }
    var hasHomeLoadingMinimumElapsed by rememberSaveable(homePlaceholderRefreshGeneration) {
        mutableStateOf(false)
    }

    LaunchedEffect(showsYourMix, homePlaceholderRefreshGeneration, yourMixSongs.isEmpty()) {
        if (!showsYourMix) return@LaunchedEffect
        if (yourMixSongs.isEmpty()) {
            hasHomeLoadingMinimumElapsed = false
            delay(HomeLoadingPlaceholderMinDurationMillis)
            hasHomeLoadingMinimumElapsed = true
        } else {
            hasHomeLoadingMinimumElapsed = true
        }
    }

    val shouldShowYourMixLoadingPlaceholder = yourMixSongs.isEmpty() && !hasHomeLoadingMinimumElapsed
    val loadedRecentlyPlayedSongs by if (showsRecentlyPlayed || showsJumpBackIn) {
        // Collection starts over with every visit to Home, so each visit shows the plays made before
        // it. The songs stay live: edits and deletions show at once.
        val initialHistory = remember(playerViewModel) { playerViewModel.playbackHistory.value }
        val visitHistory by playerViewModel.heldPlaybackHistory
            .collectAsStateWithLifecycle(initialValue = initialHistory)
        remember(visitHistory, playerViewModel) {
            val songIds = collectRecentlyPlayedSongIds(visitHistory, maxItems = HomeRecentlyPlayedMaxSongs)
            playerViewModel.observeSongs(songIds)
                .map<List<Song>, List<RecentlyPlayedSongUiModel>?> { songs ->
                    mapRecentlyPlayedSongs(visitHistory, songs, maxItems = HomeRecentlyPlayedMaxSongs)
                }
        }.collectAsStateWithLifecycle(initialValue = null)
    } else {
        remember { mutableStateOf<List<RecentlyPlayedSongUiModel>?>(null) }
    }
    // Last visit's list, drawn only until this visit's songs have loaded.
    var savedRecentlyPlayedSongs by rememberSaveable {
        mutableStateOf(emptyList<RecentlyPlayedSongUiModel>())
    }
    LaunchedEffect(loadedRecentlyPlayedSongs) {
        loadedRecentlyPlayedSongs?.let { savedRecentlyPlayedSongs = it }
    }
    val recentlyPlayedSongs = loadedRecentlyPlayedSongs ?: savedRecentlyPlayedSongs

    val recentlyPlayedQueue = remember(recentlyPlayedSongs) {
        recentlyPlayedSongs.map { it.song }.toImmutableList()
    }

    val jumpBackInViewModel: JumpBackInViewModel = hiltViewModel()
    val lastPlaylist by jumpBackInViewModel.lastPlaylist.collectIf(showsJumpBackIn) { null }
    val lastPlaylistCoverSongId = lastPlaylist?.songIds?.firstOrNull()
    val lastPlaylistArtwork by remember(lastPlaylistCoverSongId, playerViewModel) {
        playerViewModel.observeSongs(listOfNotNull(lastPlaylistCoverSongId))
            .map { songs -> songs.firstOrNull()?.albumArtUriString }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    // Songs of YouTube Music can have no album to jump back to. Only they have to be looked up.
    val songIdsWithoutAlbum by produceState(emptySet<String>(), showsJumpBackIn, recentlyPlayedQueue) {
        if (showsJumpBackIn) value = playerViewModel.songPages.withoutAlbumPage(recentlyPlayedQueue)
    }
    val jumpBackInItems = remember(
        showsJumpBackIn, recentlyPlayedQueue, songIdsWithoutAlbum, lastPlaylist, lastPlaylistArtwork
    ) {
        if (showsJumpBackIn) {
            buildJumpBackInItems(
                recentSongs = recentlyPlayedQueue.filterNot { it.id in songIdsWithoutAlbum },
                lastPlaylist = lastPlaylist,
                lastPlaylistArtwork = lastPlaylistArtwork
            ).toImmutableList()
        } else {
            persistentListOf<HomeMediaItem>()
        }
    }
    val pinsViewModel: HomePinsViewModel = hiltViewModel()
    val pinnedItems by pinsViewModel.items.collectIf(showsPinned) { persistentListOf<HomeMediaItem>() }
    val pinnedTitle = stringResource(R.string.home_pinned)
    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)
    val onMediaClick: (HomeMediaItem) -> Unit = remember(
        navController, playerViewModel, songPages, pinnedItems, pinnedTitle
    ) {
        { item ->
            when (item) {
                is HomeMediaItem.SongEntry -> playerViewModel.onSongListTapPlaySongs(
                    songsToPlay = pinnedItems.mapNotNull { (it as? HomeMediaItem.SongEntry)?.song },
                    startSong = item.song,
                    queueName = pinnedTitle
                )
                is HomeMediaItem.AlbumEntry -> if (item.playedSong != null) {
                    songPages.openAlbum(item.playedSong)
                } else {
                    navController.open(MusicPage.libraryAlbum(item.albumId))
                }
                is HomeMediaItem.PlaylistEntry -> navController.navigateSafely(
                    Screen.PlaylistDetail.createRoute(item.playlistId)
                )
            }
        }
    }

    // A paused or restored queue gets a "Continue listening" card; it leaves once playback runs.
    val continueListening by if (showsContinueListening) {
        playerViewModel.stablePlayerState.collectSliceAsState { state ->
            val song = state.currentSong?.takeIf { it != Song.emptySong() }
            if (song == null || state.playWhenReady) {
                null
            } else {
                HomeContinueListening(song, state.currentMediaItemIndex, state.totalDuration)
            }
        }
    } else {
        remember { mutableStateOf<HomeContinueListening?>(null) }
    }
    val queueSize by if (showsContinueListening) {
        playerViewModel.playerUiState.collectSliceAsState { it.currentPlaybackQueue.size }
    } else {
        remember { mutableIntStateOf(0) }
    }

    ReportDrawnWhen {
        sections != null && (!showsYourMix || yourMixSongs.isNotEmpty() || hasHomeLoadingMinimumElapsed)
    }

    val yourMixSubtitle = stringResource(R.string.home_your_mix_subtitle)
    val yourMixQueueName = stringResource(R.string.home_your_mix_queue_name)
    val recentlyPlayedQueueName = stringResource(R.string.presentation_batch_b_queue_recently_played)
    val recentlyAddedQueueName = stringResource(R.string.home_recently_added_title)
    val dailyMixQueueName = stringResource(R.string.presentation_batch_g_daily_mix_queue_name)

    val currentSong by playerViewModel.stablePlayerState.collectSliceAsState { it.currentSong }
    val isShuffleEnabled by if (showsYourMix) {
        playerViewModel.stablePlayerState.collectSliceAsState { it.isShuffleEnabled }
    } else {
        remember { mutableStateOf(false) }
    }

    // Auto-rotate moves on once per visit. Picked here and not in the collage's list item, which
    // is rebuilt whenever it scrolls back into view.
    val rotationPattern = remember(collageSettings.autoRotate) {
        if (collageSettings.autoRotate) {
            collageSettings.lastRotationPattern?.next() ?: CollagePattern.entries.first()
        } else {
            null
        }
    }
    LaunchedEffect(rotationPattern) {
        rotationPattern?.let(playerViewModel::setLastCollageRotationPattern)
    }
    val collagePattern = rotationPattern ?: collageSettings.pattern
    val enteredCollagePattern = rememberSaveable { mutableStateOf<CollagePattern?>(null) }

    val bottomPadding = if (currentSong != null) MiniPlayerHeight else 0.dp
    val navBarLayout = LocalNavBarLayout.current
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val useNavigationRail = windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val yourMixSideBySide = homeCollageSideBySide(homeWindowWidth(), useNavigationRail)
    // Wide windows pair Daily Mix with the stats, see HomeSections.arranged. Without any Daily Mix
    // songs yet there is nothing to pair, and Home looks as it does on a phone.
    val wideArrangement = useNavigationRail && (!showsDailyMix || dailyMixSongs.isNotEmpty())
    val arrangement = remember(sections, wideArrangement) {
        sections?.arranged(wideArrangement) ?: persistentListOf<HomeSection>()
    }
    val bottomGradientHeight = resolveMainScreenBottomGradientHeight(navBarLayout, useNavigationRail)

    var showOptionsBottomSheet by remember { mutableStateOf(false) }
    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
    var changelogButtonCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var whatsNewAnchor by remember { mutableStateOf<Rect?>(null) }
    val whatsNewProgress = remember { Animatable(0f) }
    var showBetaInfoBottomSheet by remember { mutableStateOf(false) }
    var showStreamingProviderSheet by remember { mutableStateOf(false) }
    var songForOptions by remember { mutableStateOf<HomeSongOptions?>(null) }

    val homeStatsOverviewState by statsViewModel.homeOverviewState
        .collectIf(showsStats) { HomeStatsOverviewState.Loading }
    val onOpenStats: () -> Unit = {
        val shownRange = (homeStatsOverviewState as? HomeStatsOverviewState.Ready)?.summary?.range
        navController.navigateSafely(Screen.Stats.createRoute(shownRange))
    }
    val recapHomeCard by recapEntryViewModel.homeCard.collectIf(showsRecap) { null }
    // Made from the listening history; empty while YouTube Music is off.
    val stationsViewModel = if (showsStations) hiltViewModel<YouTubeStationsViewModel>() else null
    val stations by (stationsViewModel?.stations ?: NoStations).collectAsStateWithLifecycle()
    if (stationsViewModel != null && stations.isNotEmpty()) {
        YouTubeStationEvents(stationsViewModel, playerViewModel)
    }

    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val rows = rememberHomeRows(
        listState = listState,
        arrangement = arrangement,
        hasStations = stations.isNotEmpty(),
        hasRecap = recapHomeCard != null,
        hasContinueListening = continueListening != null,
        hasPins = pinnedItems.isNotEmpty(),
        hasDailyMix = dailyMixSongs.isNotEmpty(),
        hasJumpBackIn = jumpBackInItems.size >= JumpBackInMinItems,
        hasRecentlyPlayed = recentlyPlayedSongs.size >= RecentlyPlayedSectionMinSongsToShow,
        hasRecentlyAdded = homeMixPreviewSongs.isNotEmpty()
    )
    val density = LocalDensity.current
    val scrollThresholdPx = remember(density) { with(density) { 180.dp.toPx() } }
    val isScrolledPastThreshold = remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > scrollThresholdPx }
    }

    // Runs after the card left the composition but before the list is measured without it.
    SideEffect {
        if (continueListening == null) listState.holdPositionWithoutItem(ContinueListeningItemKey)
    }

    var savedScrollIndex by rememberSaveable { mutableIntStateOf(0) }
    var savedScrollOffset by rememberSaveable { mutableIntStateOf(0) }
    var needsScrollRestore by rememberSaveable { mutableStateOf(false) }
    // ON_PAUSE fires while Home is still composed (during its exit transition, or before the
    // window hides), so restoring right away would only re-apply the current position and save
    // the flag as false. Wait until Home is resumed again; the grace window starts there too.
    val lifecycleState = lifecycleOwner.lifecycle.currentStateAsState()
    val isHomeResumed by remember(lifecycleState) {
        derivedStateOf { lifecycleState.value.isAtLeast(Lifecycle.State.RESUMED) }
    }

    DisposableEffect(lifecycleOwner, listState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                savedScrollIndex = listState.firstVisibleItemIndex
                savedScrollOffset = listState.firstVisibleItemScrollOffset
                needsScrollRestore = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Sections can re-emit empty values for a moment when returning, so the list is briefly
    // shorter than when we left it. Keep re-applying the saved position as content arrives
    // until it is actually reached, the user drags the list, or a short grace window ends.
    LaunchedEffect(
        needsScrollRestore,
        isHomeResumed,
        rows,
        yourMixSongs.isNotEmpty(),
        recentlyPlayedSongs.size,
        homeStatsOverviewState,
        recapHomeCard,
        bottomPadding
    ) {
        if (!needsScrollRestore || !isHomeResumed) return@LaunchedEffect
        val totalItems = listState.layoutInfo.totalItemsCount
        if (totalItems == 0) return@LaunchedEffect
        val targetIndex = savedScrollIndex.coerceIn(0, (totalItems - 1).coerceAtLeast(0))
        listState.scrollToItem(targetIndex, savedScrollOffset)
        if (listState.firstVisibleItemIndex == savedScrollIndex &&
            listState.firstVisibleItemScrollOffset == savedScrollOffset
        ) {
            needsScrollRestore = false
        }
    }

    LaunchedEffect(needsScrollRestore, isHomeResumed) {
        if (!needsScrollRestore || !isHomeResumed) return@LaunchedEffect
        launch {
            listState.interactionSource.interactions
                .filterIsInstance<DragInteraction.Start>()
                .first()
            needsScrollRestore = false
        }
        delay(HomeScrollRestoreGraceMillis)
        needsScrollRestore = false
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                HomeGradientTopBar(
                    onNavigationIconClick = {
                        navController.navigateSafely(Screen.Settings.route)
                    },
                    onMoreOptionsClick = {
                        whatsNewAnchor = changelogButtonCoordinates?.whatsNewAnchorBounds()
                        showWhatsNew = true
                    },
                    onBetaClick = {
                        showBetaInfoBottomSheet = true
                    },
                    onStreamingClick = {
                          showStreamingProviderSheet = true
                    },
                    onMenuClick = onOpenSidebar,
                    isScrolled = isScrolledPastThreshold.value,
                    onChangelogPositioned = { changelogButtonCoordinates = it },
                    changelogProgress = { whatsNewProgress.value },
                )
            }
        ) { innerPadding ->
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    bottom = paddingValuesParent.calculateBottomPadding()
                            + 38.dp + bottomPadding
                ),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // Every item animates its placement: one that does not jumps through its moving
                // neighbours when a section comes or goes.
                for (section in rows) {
                    when (section) {
                        HomeSection.YOUR_MIX -> if (yourMixSongs.isEmpty()) {
                            item(
                                key = "your_mix_placeholder",
                                contentType = "your_mix_placeholder"
                            ) {
                                if (shouldShowYourMixLoadingPlaceholder) {
                                    YourMixLoadingPlaceholder(modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null))
                                } else {
                                    HomePlaceholder(
                                        icon = Icons.Rounded.MusicNote,
                                        title = stringResource(R.string.home_empty_placeholder_title),
                                        subtitle = stringResource(R.string.home_empty_placeholder_subtitle),
                                        actionIcon = Icons.Rounded.Refresh,
                                        actionLabel = stringResource(R.string.home_empty_placeholder_refresh),
                                        onAction = {
                                            homePlaceholderRefreshGeneration++
                                            playerViewModel.refreshLibrary()
                                            playerViewModel.forceUpdateDailyMix()
                                        },
                                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                                    )
                                }
                            }
                        } else if (yourMixSideBySide) {
                            item(
                                key = "your_mix_hero_wide",
                                contentType = "your_mix_hero_wide"
                            ) {
                                Row(
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                                        .fillMaxWidth()
                                        .padding(horizontal = HomeCollageWideRowPadding),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.weight(1f - HomeCollageWideWeight)) {
                                        YourMixHeader(
                                            song = yourMixSubtitle,
                                            isShuffleEnabled = isShuffleEnabled,
                                            onPlayShuffled = {
                                                playerViewModel.shuffleYourMix(
                                                    yourMixSongs, yourMixQueueName, fromLibrary = usesFallbackHomeMix
                                                )
                                            }
                                        )
                                    }
                                    Box(modifier = Modifier.weight(HomeCollageWideWeight)) {
                                        YourMixCollage(
                                            modifier = Modifier.fillMaxWidth(),
                                            songs = yourMixSongs,
                                            sideBySide = true,
                                            pattern = collagePattern,
                                            settings = collageSettings,
                                            enteredPattern = enteredCollagePattern,
                                            animate = !isPlayerSheetExpanded,
                                            onSongLongClick = { song ->
                                                songForOptions = HomeSongOptions(
                                                    song, yourMixSongs, yourMixQueueName, playFromLibrary = usesFallbackHomeMix
                                                )
                                            },
                                            onSongClick = { song ->
                                                if (usesFallbackHomeMix) {
                                                    playerViewModel.onSongListTapFromLibrary(song, queueName = yourMixQueueName)
                                                } else {
                                                    playerViewModel.onSongListTap(song, yourMixSongs, yourMixQueueName)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                            item(
                                key = "your_mix_header",
                                contentType = "your_mix_header"
                            ) {
                                YourMixHeader(
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                                    song = yourMixSubtitle,
                                    isShuffleEnabled = isShuffleEnabled,
                                    onPlayShuffled = {
                                        playerViewModel.shuffleYourMix(
                                            yourMixSongs, yourMixQueueName, fromLibrary = usesFallbackHomeMix
                                        )
                                    }
                                )
                            }
                            item(
                                key = "album_art_collage",
                                contentType = "album_art_collage"
                            ) {
                                YourMixCollage(
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).fillMaxWidth(),
                                    songs = yourMixSongs,
                                    sideBySide = false,
                                    pattern = collagePattern,
                                    settings = collageSettings,
                                    enteredPattern = enteredCollagePattern,
                                    animate = !isPlayerSheetExpanded,
                                    onSongLongClick = { song ->
                                        songForOptions = HomeSongOptions(
                                            song, yourMixSongs, yourMixQueueName, playFromLibrary = usesFallbackHomeMix
                                        )
                                    },
                                    onSongClick = { song ->
                                        if (usesFallbackHomeMix) {
                                            playerViewModel.onSongListTapFromLibrary(song, queueName = yourMixQueueName)
                                        } else {
                                            playerViewModel.onSongListTap(song, yourMixSongs, yourMixQueueName)
                                        }
                                    }
                                )
                            }
                        }

                        HomeSection.STATIONS -> stationsViewModel?.let { viewModel ->
                            item(key = "youtube_stations", contentType = "youtube_stations") {
                                val startingArtistId by viewModel.startingArtistId.collectAsStateWithLifecycle()
                                val playingQueueName by rememberPlayingQueueName(playerViewModel)
                                YouTubeStationsSection(
                                    stations = stations,
                                    startingArtistId = startingArtistId,
                                    onStart = viewModel::start,
                                    playingQueueName = playingQueueName,
                                    onShowAll = { navController.openYouTubeDiscover() },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }

                        // Seasonal (see RecapSchedule.homeCardPeriod), until dismissed for that period.
                        HomeSection.RECAP -> recapHomeCard?.let { entry ->
                            item(
                                key = "recap_home_card",
                                contentType = "recap_home_card"
                            ) {
                                RecapHomeCard(
                                    entry = entry,
                                    onOpen = { navController.navigateSafely(Screen.Recap.createRoute(entry.period)) },
                                    onDismiss = { recapEntryViewModel.dismissHomeCard(entry.period) },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }

                        HomeSection.CONTINUE_LISTENING -> continueListening?.let { resume ->
                            item(
                                key = ContinueListeningItemKey,
                                contentType = "continue_listening"
                            ) {
                                ContinueListeningCard(
                                    song = resume.song,
                                    queueIndex = resume.queueIndex,
                                    queueSize = queueSize,
                                    durationMs = resume.durationMs,
                                    positionFlow = playerViewModel.currentPlaybackPosition,
                                    onResume = { playerViewModel.playPause() },
                                    onOpenPlayer = { playerViewModel.expandPlayerSheet() },
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .animateItem()
                                )
                            }
                        }

                        HomeSection.PINNED -> item(key = "pinned", contentType = "pinned") {
                            HomeMediaCarousel(
                                title = pinnedTitle,
                                items = pinnedItems,
                                onItemClick = onMediaClick,
                                onUnpin = { pinsViewModel.setPinned(it, false) },
                                modifier = Modifier.animateItem()
                            )
                        }

                        HomeSection.DAILY_MIX -> if (wideArrangement && showsStats) {
                            item(
                                key = "foldable_dashboard_row",
                                contentType = "foldable_dashboard_row"
                            ) {
                                Row(
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).fillMaxWidth(),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        DailyMixSection(
                                            songs = dailyMixSongs,
                                            onClickOpen = {
                                                navController.navigateSafely(Screen.DailyMixScreen.route)
                                            },
                                            onSongOptions = { song ->
                                                songForOptions = HomeSongOptions(song, dailyMixSongs, dailyMixQueueName)
                                            },
                                            playerViewModel = playerViewModel,
                                            topSpacing = 0.dp
                                        )
                                    }
                                    Box(modifier = Modifier.weight(1f)) {
                                        StatsOverviewCard(
                                            state = homeStatsOverviewState,
                                            onClick = onOpenStats
                                        )
                                    }
                                }
                            }
                        } else {
                            item(
                                key = "daily_mix_section",
                                contentType = "daily_mix_section"
                            ) {
                                DailyMixSection(
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                                    songs = dailyMixSongs,
                                    onClickOpen = {
                                        navController.navigateSafely(Screen.DailyMixScreen.route)
                                    },
                                    onSongOptions = { song ->
                                        songForOptions = HomeSongOptions(song, dailyMixSongs, dailyMixQueueName)
                                    },
                                    playerViewModel = playerViewModel
                                )
                            }
                        }

                        HomeSection.JUMP_BACK_IN -> item(key = "jump_back_in", contentType = "jump_back_in") {
                            HomeMediaCarousel(
                                title = stringResource(R.string.library_m3e_jump_back_in),
                                items = jumpBackInItems,
                                onItemClick = onMediaClick,
                                modifier = Modifier.animateItem()
                            )
                        }

                        HomeSection.SMART_MIX -> item(key = "smart_mix_entry", contentType = "smart_mix_entry") {
                            SmartMixEntry(
                                onClick = { smartMixViewModel.open(SmartMixTarget.Library) },
                                modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null).padding(horizontal = 16.dp),
                            )
                        }

                        HomeSection.RECENTLY_PLAYED -> {
                            item(
                                key = "recently_played_section",
                                contentType = "recently_played_section"
                            ) {
                                RecentlyPlayedSection(
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                                    songs = remember(recentlyPlayedSongs) { recentlyPlayedSongs.toImmutableList() },
                                    onSongClick = { song ->
                                        if (recentlyPlayedQueue.isNotEmpty()) {
                                            playerViewModel.onSongListTapPlaySongs(
                                                songsToPlay = recentlyPlayedQueue,
                                                startSong = song,
                                                queueName = recentlyPlayedQueueName
                                            )
                                        }
                                    },
                                    onSongLongClick = { song ->
                                        songForOptions = HomeSongOptions(song, recentlyPlayedQueue, recentlyPlayedQueueName)
                                    },
                                    onOpenAllClick = {
                                        navController.navigateSafely(Screen.RecentlyPlayed.route)
                                    },
                                    themeStateHolder = playerViewModel.themeStateHolder,
                                    currentSongId = currentSong?.id,
                                    contentPadding = PaddingValues(start = 8.dp, end = 24.dp)
                                )
                            }
                        }

                        HomeSection.RECENTLY_ADDED -> {
                            item(
                                key = "recently_added_section",
                                contentType = "recently_added_section"
                            ) {
                                RecentlyAddedSection(
                                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                                    songs = homeMixPreviewSongs,
                                    onSongClick = { song ->
                                        playerViewModel.onSongListTap(
                                            song = song,
                                            contextSongs = homeMixPreviewSongs,
                                            queueName = recentlyAddedQueueName
                                        )
                                    },
                                    onSongLongClick = { song ->
                                        songForOptions = HomeSongOptions(
                                            song = song,
                                            queueSongs = homeMixPreviewSongs,
                                            queueName = recentlyAddedQueueName
                                        )
                                    },
                                    onPlayAllClick = {
                                        homeMixPreviewSongs.firstOrNull()?.let { firstSong ->
                                            playerViewModel.showAndPlaySong(
                                                song = firstSong,
                                                contextSongs = homeMixPreviewSongs,
                                                queueName = recentlyAddedQueueName
                                            )
                                        }
                                    },
                                    currentSongId = currentSong?.id,
                                    contentPadding = PaddingValues(start = 16.dp, end = 24.dp)
                                )
                            }
                        }

                        // Shown even before any listening history, so Stats stays reachable.
                        HomeSection.LISTENING_STATS -> item(
                            key = "listening_stats_preview",
                            contentType = "listening_stats_preview"
                        ) {
                            StatsOverviewCard(
                                state = homeStatsOverviewState,
                                onClick = onOpenStats,
                                modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                            )
                        }
                    }
                }

                if (sections != null && isHomeEmpty(arrangement, rows)) {
                    item(key = "home_sections_empty", contentType = "home_sections_empty") {
                        HomePlaceholder(
                            icon = Icons.Rounded.VisibilityOff,
                            title = stringResource(R.string.home_sections_empty_title),
                            subtitle = stringResource(
                                if (showsPinned) R.string.home_pinned_empty else R.string.home_sections_empty_subtitle
                            ),
                            actionIcon = Icons.Rounded.Tune,
                            actionLabel = stringResource(R.string.home_sections_empty_action),
                            onAction = { navController.navigateSafely(Screen.HomeSectionsSettings.route) },
                            modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                        )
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
    }
    if (showOptionsBottomSheet) {
        val sheetState = rememberModalSheetState()
        val sheetCloser = rememberSheetCloser(sheetState, onDismiss = { showOptionsBottomSheet = false })
        AppModalBottomSheet(
            onDismissRequest = { showOptionsBottomSheet = false },
            sheetState = sheetState
        ) {
            HomeOptionsBottomSheet(
                onNavigateToMashup = {
                    sheetCloser.close { navController.navigateSafely(Screen.DJSpace.route) }
                }
            )
        }
    }
    WhatsNewDialog(
        open = showWhatsNew,
        anchor = whatsNewAnchor,
        openProgress = whatsNewProgress,
        updated = false,
        onDismiss = { showWhatsNew = false },
        onClosed = {},
    )
    if (showBetaInfoBottomSheet) {
        AppModalBottomSheet(
            onDismissRequest = { showBetaInfoBottomSheet = false },
            sheetState = rememberModalSheetState(),
        ) {
            BetaInfoBottomSheet()
        }
    }
    if (showStreamingProviderSheet) {
        val streamingLoginViewModel: StreamingProviderLoginViewModel = hiltViewModel()
        val isNavidromeLoggedIn by streamingLoginViewModel.isNavidromeLoggedIn.collectAsStateWithLifecycle()
        val isJellyfinLoggedIn by streamingLoginViewModel.isJellyfinLoggedIn.collectAsStateWithLifecycle()
        val isYouTubeMusicEnabled by streamingLoginViewModel.isYouTubeMusicEnabled.collectAsStateWithLifecycle()
        val youTubeAccountName by streamingLoginViewModel.youTubeAccountName.collectAsStateWithLifecycle()
        StreamingProviderSheet(
            onDismissRequest = { showStreamingProviderSheet = false },
            isNavidromeLoggedIn = isNavidromeLoggedIn,
            onNavigateToNavidromeDashboard = {
                navController.navigateSafely(Screen.NavidromeDashboard.route)
            },
            isJellyfinLoggedIn = isJellyfinLoggedIn,
            onNavigateToJellyfinDashboard = {
                navController.navigateSafely(Screen.JellyfinDashboard.route)
            },
            isYouTubeMusicEnabled = isYouTubeMusicEnabled,
            youTubeAccountName = youTubeAccountName,
            onNavigateToYouTubeMusic = {
                navController.navigateSafely(Screen.YouTubeMusicSettings.createRoute())
            }
        )
    }
    songForOptions?.let { (song, queueSongs, queueName, playFromLibrary) ->
        RecentlyPlayedSongOptionsSheet(
            song = song,
            queueSongs = queueSongs,
            queueName = queueName,
            playFromLibrary = playFromLibrary,
            playerViewModel = playerViewModel,
            onDismiss = { songForOptions = null },
            onNavigateToAlbum = { songPages.openAlbum(it) },
            onNavigateToArtist = { selectedSong, artistId -> songPages.openArtist(selectedSong, artistId) },
            onNavigateToGenre = { selectedSong ->
                selectedSong.genre?.let {
                    navController.navigateSafely(Screen.GenreDetail.createRoute(it))
                }
            }
        )
    }
}

private val NoStations: StateFlow<ImmutableList<YouTubeStation>> = MutableStateFlow(persistentListOf())

/** Collects this flow only while [isShown], for the data of a section that can be hidden. */
@Composable
private fun <T> StateFlow<T>.collectIf(isShown: Boolean, hiddenValue: () -> T): State<T> =
    if (isShown) collectAsStateWithLifecycle() else remember { mutableStateOf(hiddenValue()) }

/** The paused queue Home offers to continue. */
@Immutable
private data class HomeContinueListening(
    val song: Song,
    val queueIndex: Int,
    val durationMs: Long,
)

/**
 * Keeps the rows on screen where they are when the item [key] has just left the list. The list
 * holds its place by its first visible item; with that one gone it would put the next item at the
 * same scroll offset, a whole row further up. Call it before the list is measured again.
 */
private fun LazyListState.holdPositionWithoutItem(key: Any) {
    val measuredItems = layoutInfo.visibleItemsInfo
    val removed = measuredItems.firstOrNull { it.index == firstVisibleItemIndex }?.takeIf { it.key == key } ?: return
    val next = measuredItems.firstOrNull { it.index == removed.index + 1 } ?: return
    requestScrollToItem(index = removed.index, scrollOffset = -next.offset)
}

/**
 * The collage at Home's proportions. [enteredPattern] outlives the list item, so the pieces fly in
 * once per pattern and not each time the collage scrolls back into view or Home is reopened.
 */
@Composable
private fun YourMixCollage(
    songs: ImmutableList<Song>,
    sideBySide: Boolean,
    pattern: CollagePattern,
    settings: HomeCollageSettings,
    enteredPattern: MutableState<CollagePattern?>,
    animate: Boolean,
    onSongLongClick: (Song) -> Unit,
    onSongClick: (Song) -> Unit,
    modifier: Modifier = Modifier
) {
    val animateEntrance = remember(pattern) { enteredPattern.value != pattern }
    LaunchedEffect(pattern) { enteredPattern.value = pattern }
    AlbumArtCollage(
        modifier = modifier,
        songs = songs,
        padding = homeCollagePadding(sideBySide),
        height = homeCollageHeight(sideBySide),
        pattern = pattern,
        motion = settings.motion,
        spacing = settings.spacing,
        animate = animate,
        animateEntrance = animateEntrance,
        onSongLongClick = onSongLongClick,
        onSongClick = onSongClick
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun YourMixLoadingPlaceholder(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(256.dp)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        LoadingIndicator(
            modifier = Modifier.size(128.dp),
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/** Stands in for content that is missing, with one [onAction] to get it back. */
@Composable
private fun HomePlaceholder(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionIcon: ImageVector,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 256.dp)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                modifier = Modifier.size(76.dp),
                shape = ShapeCache.expressiveHero,
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            FilledTonalButton(
                onClick = onAction,
                shape = appCornerShape(22.dp)
            ) {
                Icon(
                    imageVector = actionIcon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = actionLabel)
            }
        }
    }
}

/** The shuffle button of 96 dp, its end padding and a gap. */
private val YourMixButtonReservedWidth = 116.dp

/** Two lines on a phone; a narrow window or large interface size takes a third before it shrinks further. */
private val YourMixTitleAutoSize = WholeWordAutoSize(
    maxFontSizeSp = 64f,
    minFontSizeSp = 16f,
    thirdLineMaxFontSizeSp = 28f,
    stepSp = 2f,
    reservedEndWidth = YourMixButtonReservedWidth
)

@Composable
fun YourMixHeader(
    song: String,
    isShuffleEnabled: Boolean = false,
    onPlayShuffled: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    val titleStyle = rememberYourMixTitleStyle()

    // The first line of the title ends above the shuffle button and may take the full width; what
    // is below stays clear of the button. The title shrinks to the width it gets (split screen,
    // the rail layout's header column) rather than breaking mid-word.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(256.dp)
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 48.dp, start = 12.dp)
        ) {
            BasicText(
                text = stringResource(R.string.home_your_mix_title),
                style = titleStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                autoSize = YourMixTitleAutoSize,
                // The line below is measured first, so the title cannot take its room.
                modifier = Modifier.weight(1f, fill = false)
            )

            Text(
                text = song,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp, end = YourMixButtonReservedWidth)
            )
        }
        LargeExtendedFloatingActionButton(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp),
            onClick = onPlayShuffled,
            containerColor = if (isShuffleEnabled) colors.primary else colors.tertiaryContainer,
            contentColor = if (isShuffleEnabled) colors.onPrimary else colors.onTertiaryContainer,
            shape = CircleShape
        ) {
            Icon(
                painter = painterResource(R.drawable.rounded_shuffle_24),
                contentDescription = stringResource(R.string.cd_shuffle_play),
                modifier = Modifier.size(36.dp)
            )
        }
    }
}


@Composable
fun SongListItemFavs(
    modifier: Modifier = Modifier,
    cardCorners: Dp = 12.dp,
    title: String,
    artist: String,
    albumArtUrl: String?,
    isPlaying: Boolean,
    isCurrentSong: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val containerColor = if (isCurrentSong) colors.primaryContainer.copy(alpha = 0.46f) else colors.surfaceContainer
    val contentColor = if (isCurrentSong) colors.primary else colors.onSurface

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(cardCorners),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(0.9f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmartImage(
                    model = albumArtUrl,
                    contentDescription = stringResource(R.string.cd_album_art_for_title, title),
                    contentScale = ContentScale.Crop,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.size(48.dp),
                    targetSize = com.pixel.player.presentation.components.SmartImageListTargetSize
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isCurrentSong) FontWeight.Bold else FontWeight.Normal,
                        color = contentColor,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = artist, style = MaterialTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.7f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            if (isCurrentSong) {
                PlayingEqIcon(
                    modifier = Modifier
                        .weight(0.1f)
                        .padding(start = 8.dp)
                        .size(width = 18.dp, height = 16.dp),
                    color = colors.primary,
                    isPlaying = isPlaying
                )
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun SongListItemFavsWrapper(
    song: Song,
    playerViewModel: PlayerViewModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val playbackHighlight by playerViewModel.playbackHighlightState.collectAsStateWithLifecycle()
    val isCurrentSong = song.id == playbackHighlight.currentSongId

    SongListItemFavs(
        modifier = modifier,
        cardCorners = 0.dp,
        title = titleLabel(song.title),
        artist = artistLabel(song.displayArtist),
        albumArtUrl = song.albumArtUriString,
        isPlaying = isCurrentSong && playbackHighlight.isPlaying,
        isCurrentSong = isCurrentSong,
        onClick = onClick
    )
}


@OptIn(ExperimentalTextApi::class)
@Composable
internal fun rememberYourMixTitleStyle(): TextStyle {
    return remember {
        TextStyle(
            fontFamily = FontFamily(
                Font(
                    resId = R.font.gflex_variable,
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(636),
                        FontVariation.width(152f),
                        FontVariation.Setting("ROND", 50f),
                        FontVariation.Setting("XTRA", 520f),
                        FontVariation.Setting("YOPQ", 90f),
                        FontVariation.Setting("YTLC", 505f)
                    )
                )
            ),
            fontWeight = FontWeight(760),
            fontSize = 64.sp,
            // Relative so it follows the auto-sized font size.
            lineHeight = 0.97.em
        )
    }.withTitleFont()
}
