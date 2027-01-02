@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.pixel.player.presentation.screens

import com.pixel.player.ui.theme.rememberDisplayFont
import com.pixel.player.ui.theme.withInterfaceFont
import com.pixel.player.ui.theme.withTitleFont
import com.pixel.player.ui.theme.appCornerShape

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.PlaybackStatsRepository.PlaybackStatsSummary
import com.pixel.player.data.stats.StatsTimeRange
import com.pixel.player.presentation.share.StatsShareCardButton
import com.pixel.player.presentation.components.CollapsibleCommonTopBar
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.SmartImageCompactListTargetSize
import com.pixel.player.presentation.navigation.MusicPage
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.open
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.recap.RecapStatsCard
import com.pixel.player.presentation.stats.displayNameRes
import com.pixel.player.presentation.stats.localizedName
import com.pixel.player.presentation.stats.timelineLabel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.RecapEntryViewModel
import com.pixel.player.presentation.viewmodel.StatsViewModel
import com.pixel.player.utils.formatListeningDurationCompact
import com.pixel.player.utils.shapes.RoundedStarShape
import java.text.NumberFormat
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.pixel.player.presentation.components.rememberCollapsibleTopBarState
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.components.ScrollsListBehind
import com.pixel.player.presentation.components.solidAlpha
import com.pixel.player.utils.artistLabel

private const val PULL_TO_REFRESH_MIN_DURATION_MS = 3500L
private const val HEAVY_ROTATION_LIMIT = 5

private val SectionSpacing = 20.dp
private val ScreenGutter = 20.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun StatsScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    statsViewModel: StatsViewModel = hiltViewModel(),
    recapEntryViewModel: RecapEntryViewModel = hiltViewModel()
) {
    val uiState by statsViewModel.uiState.collectAsStateWithLifecycle()
    val recapEntries by recapEntryViewModel.statsEntries.collectAsStateWithLifecycle()
    val summary = uiState.summary
    val lazyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)

    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 62.dp + statusBarHeight
    val maxTopBarHeight = 176.dp

    val topBarState = rememberCollapsibleTopBarState(
        lazyListState = lazyListState,
        minHeight = minTopBarHeight,
        maxHeight = maxTopBarHeight
    )
    val tabsHeight = 62.dp
    val showRangeTabIndicator = false
    val tabIndicatorExtraSpacing = if (showRangeTabIndicator) 8.dp else 0.dp
    val tabContentSpacing = 20.dp
    var selectedTimelineMetric by rememberSaveable { mutableStateOf(TimelineMetric.ListeningTime) }
    var selectedRotation by rememberSaveable { mutableStateOf(RotationDimension.Tracks) }
    val pullToRefreshState = rememberPullToRefreshState()
    var isPullRefreshAnimating by remember { mutableStateOf(false) }
    var isPullRefreshMinDelayActive by remember { mutableStateOf(false) }
    var hasPendingPullRefresh by remember { mutableStateOf(false) }
    val isRefreshingFromViewModel by rememberUpdatedState(uiState.isRefreshing)

    val onPullRefresh: () -> Unit = {
        if (!hasPendingPullRefresh && !uiState.isLoading) {
            hasPendingPullRefresh = true
            isPullRefreshAnimating = true
            isPullRefreshMinDelayActive = true
            statsViewModel.requestStatsRefresh()
            coroutineScope.launch {
                delay(PULL_TO_REFRESH_MIN_DURATION_MS)
                isPullRefreshMinDelayActive = false
                if (!isRefreshingFromViewModel) {
                    isPullRefreshAnimating = false
                    hasPendingPullRefresh = false
                }
            }
        }
    }

    LaunchedEffect(uiState.isRefreshing, hasPendingPullRefresh, isPullRefreshMinDelayActive) {
        if (!hasPendingPullRefresh) return@LaunchedEffect
        if (uiState.isRefreshing) {
            isPullRefreshAnimating = true
        } else if (!isPullRefreshMinDelayActive) {
            isPullRefreshAnimating = false
            hasPendingPullRefresh = false
        }
    }

    // Artist pictures live in the artists table (custom image, folder portrait, else Deezer when
    // the user enabled it), not on the played songs, so they are looked up once there is
    // something to show.
    val topArtistNames = remember(summary) { summary?.topArtists.orEmpty().map { it.artist } }
    val artistImages by produceState(emptyMap<String, String>(), topArtistNames) {
        value = if (topArtistNames.isEmpty()) emptyMap() else statsViewModel.resolveArtistImages(topArtistNames)
    }

    // The recap card usually arrives after the first items are laid out. The list keeps its
    // first visible item in place when something is inserted above it, so an untouched list
    // is moved back to the top to actually show the card.
    val hasRecapEntries = recapEntries.isNotEmpty()
    LaunchedEffect(hasRecapEntries) {
        if (hasRecapEntries &&
            lazyListState.firstVisibleItemIndex <= 1 &&
            lazyListState.firstVisibleItemScrollOffset == 0
        ) {
            lazyListState.scrollToItem(0)
        }
    }

    val heavyRotationQueueName = stringResource(R.string.presentation_batch_g_stats_section_heavy_rotation)
    // Stats only carry display names for artists and genres, so each tap resolves the library
    // entity first; entries that no longer resolve (deleted songs, the synthetic "unknown"
    // buckets) are silently ignored rather than opening a broken detail screen.
    val onRotationEntryClick: (RotationEntry) -> Unit = { entry ->
        val playedSongIds = summary?.songs.orEmpty().map { it.songId }
        coroutineScope.launch {
            when (entry.dimension) {
                RotationDimension.Tracks -> {
                    val queue = statsViewModel.resolveSongs(playedSongIds.ifEmpty { listOf(entry.key) })
                    val song = queue.firstOrNull { it.id == entry.key } ?: return@launch
                    playerViewModel.onSongListTap(song, queue, queueName = heavyRotationQueueName)
                }

                // A played song tells where the page is when the library doesn't have it.
                RotationDimension.Artists -> statsViewModel.resolveArtistId(entry.title)?.let { artistId ->
                    val song = statsViewModel.resolveSongs(playedSongIds).firstOrNull { song ->
                        song.artistId == artistId || song.artists.any { it.id == artistId }
                    }
                    if (song != null) {
                        songPages.openArtist(song, artistId)
                    } else {
                        navController.open(MusicPage.libraryArtist(artistId))
                    }
                }

                RotationDimension.Albums -> {
                    val albumId = entry.key.toLong()
                    val song = statsViewModel.resolveSongs(playedSongIds).firstOrNull { it.albumId == albumId }
                    if (song != null) {
                        songPages.openAlbum(song)
                    } else {
                        navController.open(MusicPage.libraryAlbum(albumId))
                    }
                }

                RotationDimension.Genres -> if (statsViewModel.isLibraryGenre(entry.title)) {
                    navController.navigateSafely(
                        Screen.GenreDetail.createRoute(entry.title)
                    )
                }
            }
        }
    }

    // The previous range stays up, dimmed, until the selected one has loaded; quick loads never dim.
    val contentAlpha = animateFloatAsState(
        targetValue = if (uiState.isLoading) 0.38f else 1f,
        animationSpec = tween(durationMillis = 150, delayMillis = if (uiState.isLoading) 120 else 0),
        label = "statsContentAlpha"
    )

    PullToRefreshBox(
        isRefreshing = isPullRefreshAnimating,
        onRefresh = onPullRefresh,
        state = pullToRefreshState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = pullToRefreshState,
                isRefreshing = isPullRefreshAnimating,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(topBarState.padding)
                    .padding(top = tabsHeight + tabIndicatorExtraSpacing + 4.dp)
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .nestedScroll(topBarState.nestedScrollConnection)
        ) {
            if (uiState.isLoading && summary == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ContainedLoadingIndicator()
                }
            } else {
                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = contentAlpha.value },
                    contentPadding = screenContentPadding(
                        topBar = topBarState,
                        top = tabsHeight + tabIndicatorExtraSpacing + tabContentSpacing,
                        bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(SectionSpacing)
                ) {
                    if (hasRecapEntries) {
                        item(key = "recap_entry", contentType = "recap_entry") {
                            RecapStatsCard(
                                entries = recapEntries,
                                onOpen = { period -> navController.navigateSafely(Screen.Recap.createRoute(period)) },
                                onOpenHub = { navController.navigateSafely(Screen.RecapHub.route) },
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = ScreenGutter)
                            )
                        }
                    }
                    if (summary == null || !summary.hasListeningActivity()) {
                        item(key = "empty", contentType = "empty") {
                            StatsEmptyState(
                                icon = Icons.Outlined.GraphicEq,
                                title = stringResource(
                                    if (uiState.hasListeningHistory) {
                                        R.string.stats_empty_range_title
                                    } else {
                                        R.string.presentation_batch_g_stats_empty_no_timeline_title
                                    }
                                ),
                                subtitle = stringResource(
                                    if (uiState.hasListeningHistory) {
                                        R.string.stats_empty_range_subtitle
                                    } else {
                                        R.string.presentation_batch_g_stats_empty_no_timeline_subtitle
                                    }
                                ),
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = ScreenGutter)
                            )
                        }
                    } else {
                        item(key = "hero", contentType = "hero") {
                            StatsHeroSection(
                                summary = summary,
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = ScreenGutter)
                            )
                        }
                        item(key = "timeline", contentType = "timeline") {
                            ListeningTimelineSection(
                                summary = summary,
                                selectedMetric = selectedTimelineMetric,
                                onMetricSelected = { selectedTimelineMetric = it },
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = ScreenGutter)
                            )
                        }
                        item(key = "heavy_rotation", contentType = "heavy_rotation") {
                            HeavyRotationSection(
                                summary = summary,
                                artistImages = artistImages,
                                selected = selectedRotation,
                                onSelected = { selectedRotation = it },
                                onEntryClick = onRotationEntryClick,
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = ScreenGutter)
                            )
                        }
                        item(key = "habits", contentType = "habits") {
                            ListeningHabitsGrid(
                                summary = summary,
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = ScreenGutter)
                            )
                        }
                        item(key = "variety", contentType = "variety") {
                            ListeningVarietyCard(
                                summary = summary,
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = ScreenGutter)
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .zIndex(5f)
            ) {
                val barColor = MaterialTheme.colorScheme.surfaceContainerHigh

                ScrollsListBehind(lazyListState)
                Column(
                    modifier = Modifier
                        .drawBehind { drawRect(barColor, alpha = topBarState.solidAlpha) }
                        .padding(bottom = 8.dp)
                ) {
                    CollapsibleCommonTopBar(
                        title = stringResource(R.string.presentation_batch_g_stats_title),
                        state = topBarState,
                        onBackClick = rememberBackAction(navController),
                        containerColor = Color.Transparent,
                        actions = {
                            StatsShareCardButton(
                                summary = summary,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            FilledIconButton(
                                modifier = Modifier
                                    .padding(end = 12.dp),
                                onClick = statsViewModel::requestStatsRefresh,
                                enabled = !uiState.isLoading && !uiState.isRefreshing && !isPullRefreshAnimating,
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.presentation_batch_g_stats_cd_refresh)
                                )
                            }
                        }
                    )

                    RangeTabsHeader(
                        ranges = uiState.availableRanges,
                        selected = uiState.selectedRange,
                        onRangeSelected = statsViewModel::onRangeSelected,
                        indicatorSpacing = tabIndicatorExtraSpacing,
                        showIndicator = showRangeTabIndicator,
                    )
                }
            }
        }
    }
}

// region Shared building blocks

@Composable
private fun rememberStatsFlexFont(weight: Int, width: Float, rond: Float = 100f): FontFamily =
    rememberDisplayFont(weight, width, rond) {
        com.pixel.player.ui.theme.cachedGflexFont(weight = weight, width = width, rond = rond)
    }

@Composable
private fun StatsSectionHeader(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge
                .copy(fontFamily = rememberStatsFlexFont(weight = 700, width = 118f))
                .withTitleFont(),
            color = MaterialTheme.colorScheme.onSurface
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Spring-backed press scale, read inside graphicsLayer so presses never recompose the caller. */
@Composable
private fun animatedPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f
): State<Float> {
    val pressed by interactionSource.collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pressScale"
    )
}

/**
 * 0 → [target] the first time it is shown, then springs between later targets. Scrolling the item
 * away and back does not play the opening again.
 */
@Composable
private fun animatedFraction(target: Float): State<Float> {
    var hasOpened by rememberSaveable { mutableStateOf(false) }
    val animatable = remember { Animatable(if (hasOpened) target else 0f) }
    LaunchedEffect(target) {
        hasOpened = true
        animatable.animateTo(
            targetValue = target,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }
    return animatable.asState()
}

/**
 * Corners for one item of a connected list: the group's first item keeps round top corners,
 * its last keeps round bottom corners, and every edge shared with a neighbour tightens to
 * [inner], so the group reads as one segmented block.
 */
private fun segmentedItemShape(
    index: Int,
    count: Int,
    outer: Dp = 22.dp,
    inner: Dp = 8.dp,
): RoundedCornerShape {
    val top = if (index == 0) outer else inner
    val bottom = if (index == count - 1) outer else inner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

// endregion

// region Hero vitals

@Composable
private fun StatsHeroSection(
    summary: PlaybackStatsSummary,
    modifier: Modifier = Modifier
) {
    // A per-day average of a single day is just the total again; sessions say more there.
    val listeningFooter = if (summary.range == StatsTimeRange.DAY) {
        pluralStringResource(R.plurals.stats_sessions_count, summary.totalSessions, summary.totalSessions)
    } else {
        stringResource(
            R.string.presentation_batch_g_stats_hero_per_day,
            formatListeningDurationCompact(summary.averageDailyDurationMs)
        )
    }
    val playsValue = remember(summary.totalPlayCount) {
        NumberFormat.getIntegerInstance().format(summary.totalPlayCount)
    }

    val cards: @Composable (Modifier) -> Unit = { cardModifier ->
        HeroVitalCard(
            label = stringResource(R.string.presentation_batch_g_stats_hero_listening),
            value = formatListeningDurationCompact(summary.totalDurationMs),
            footer = listeningFooter,
            icon = Icons.Rounded.Headphones,
            iconShape = RoundedStarShape(sides = 8, curve = 0.1, rotation = 0f),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            accentColor = MaterialTheme.colorScheme.primary,
            onAccentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = cardModifier
        )
        HeroVitalCard(
            label = stringResource(R.string.presentation_batch_g_stats_hero_plays),
            value = playsValue,
            footer = pluralStringResource(R.plurals.stats_tracks_count, summary.uniqueSongs, summary.uniqueSongs),
            icon = Icons.Rounded.MusicNote,
            iconShape = MaterialShapes.Cookie9Sided.toShape(),
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            accentColor = MaterialTheme.colorScheme.tertiary,
            onAccentColor = MaterialTheme.colorScheme.onTertiary,
            modifier = cardModifier
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val spacing = 12.dp
        // With large text, half the width would cut off the labels and values.
        val sideBySide = (maxWidth - spacing) / 2 >= 110.dp * LocalDensity.current.fontScale
        if (sideBySide) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) { cards(Modifier.weight(1f)) }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(spacing)) { cards(Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun HeroVitalCard(
    label: String,
    value: String,
    footer: String,
    icon: ImageVector,
    iconShape: Shape,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    onAccentColor: Color,
    modifier: Modifier = Modifier
) {
    val valueFont = rememberStatsFlexFont(weight = 760, width = 118f)
    Column(
        modifier = modifier
            .clip(appCornerShape(26.dp))
            .background(containerColor)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(iconShape)
                    .background(accentColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = onAccentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            BasicText(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = rememberStatsFlexFont(weight = 620, width = 108f),
                    color = contentColor.copy(alpha = 0.86f)
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 10.sp,
                    maxFontSize = MaterialTheme.typography.labelLarge.fontSize,
                    stepSize = 0.5.sp
                )
            )
        }
        Spacer(Modifier.height(18.dp))
        // Fixed-height slot so both cards line up however far auto-size has to shrink a value. A
        // long duration takes two smaller lines in it, because a cut one would lose its minutes.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(LocalDensity.current) { 46.sp.toDp() }),
            contentAlignment = Alignment.BottomStart
        ) {
            BasicText(
                text = value,
                style = TextStyle(
                    fontFamily = valueFont,
                    fontSize = 40.sp,
                    lineHeight = 1.1.em,
                    letterSpacing = (-0.5).sp,
                    color = contentColor
                ),
                maxLines = 2,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 12.sp,
                    maxFontSize = 40.sp,
                    stepSize = 1.sp
                )
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = footer,
            modifier = Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontFamily = rememberStatsFlexFont(weight = 600, width = 104f),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// endregion

@Composable
private fun StatsEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedStarShape(sides = 8, curve = 0.1, rotation = 0f))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun RangeTabsHeader(
    ranges: ImmutableList<StatsTimeRange>,
    selected: StatsTimeRange,
    onRangeSelected: (StatsTimeRange) -> Unit,
    indicatorSpacing: Dp,
    showIndicator: Boolean = false,
    modifier: Modifier = Modifier
) {
    val selectedIndex = remember(ranges, selected) { ranges.indexOf(selected).coerceAtLeast(0) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(1f),
        color = Color.Transparent,
    ) {
        PrimaryScrollableTabRow(
            modifier = if (indicatorSpacing > 0.dp) Modifier.padding(bottom = indicatorSpacing) else Modifier,
            selectedTabIndex = selectedIndex,
            edgePadding = 12.dp,
            divider = {},
            containerColor = Color.Transparent,
            indicator = {
                if (showIndicator) {
                    TabRowDefaults.PrimaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(
                            selectedTabIndex = selectedIndex,
                            matchContentSize = true
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        height = 3.dp
                    )
                }
            }
        ) {
            ranges.forEachIndexed { index, range ->
                TabAnimation(
                    index = index,
                    selectedIndex = selectedIndex,
                    onClick = { onRangeSelected(range) },
                    selectedColor = MaterialTheme.colorScheme.primary,
                    onSelectedColor = MaterialTheme.colorScheme.onPrimary,
                    unselectedColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    onUnselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    title = stringResource(range.displayNameRes())
                ) {
                    Text(
                        text = stringResource(range.displayNameRes()),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (index == selectedIndex) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

// region Listening habits

private fun bentoShape(index: Int): Shape {
    val outer = 26.dp
    val inner = 8.dp
    return RoundedCornerShape(
        topStart = if (index == 0) outer else inner,
        topEnd = if (index == 1) outer else inner,
        bottomStart = if (index == 2) outer else inner,
        bottomEnd = if (index == 3) outer else inner
    )
}

@Composable
private fun ListeningHabitsGrid(
    summary: PlaybackStatsSummary,
    modifier: Modifier = Modifier
) {
    val emDash = stringResource(R.string.presentation_batch_g_stats_em_dash)
    // In the day and week views the timeline above already names the peak slot, so the
    // second tile offers the streak instead of repeating it.
    val timelineShowsPeakDay = summary.range == StatsTimeRange.DAY || summary.range == StatsTimeRange.WEEK

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StatsSectionHeader(
            title = stringResource(R.string.presentation_batch_g_stats_section_listening_habits),
            subtitle = null
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HabitTile(
                    icon = Icons.Outlined.Hearing,
                    iconShape = CircleShape,
                    iconContainer = MaterialTheme.colorScheme.primaryContainer,
                    onIconContainer = MaterialTheme.colorScheme.onPrimaryContainer,
                    value = formatListeningDurationCompact(summary.averageSessionDurationMs),
                    label = stringResource(R.string.presentation_batch_g_stats_habit_avg_session),
                    supporting = pluralStringResource(R.plurals.stats_sessions_count, summary.totalSessions, summary.totalSessions),
                    shape = bentoShape(0),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                if (timelineShowsPeakDay) {
                    HabitTile(
                        icon = Icons.Outlined.CalendarMonth,
                        iconShape = MaterialShapes.Cookie9Sided.toShape(),
                        iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                        onIconContainer = MaterialTheme.colorScheme.onSecondaryContainer,
                        value = pluralStringResource(R.plurals.stats_days_count, summary.longestStreakDays, summary.longestStreakDays),
                        label = stringResource(R.string.presentation_batch_g_stats_habit_longest_streak),
                        supporting = null,
                        shape = bentoShape(1),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                } else {
                    HabitTile(
                        icon = Icons.Outlined.CalendarMonth,
                        iconShape = MaterialShapes.Cookie9Sided.toShape(),
                        iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                        onIconContainer = MaterialTheme.colorScheme.onSecondaryContainer,
                        value = summary.peakDay?.localizedName() ?: emDash,
                        label = stringResource(R.string.presentation_batch_g_stats_habit_most_active_day),
                        supporting = if (summary.peakDayDurationMs > 0L) {
                            formatListeningDurationCompact(summary.peakDayDurationMs)
                        } else {
                            stringResource(R.string.presentation_batch_g_stats_habit_no_playback_yet)
                        },
                        shape = bentoShape(1),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
            Row(
                modifier = Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HabitTile(
                    icon = Icons.Outlined.Bolt,
                    iconShape = RoundedStarShape(sides = 8, curve = 0.1, rotation = 0f),
                    iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                    onIconContainer = MaterialTheme.colorScheme.onTertiaryContainer,
                    value = if (summary.longestSessionDurationMs > 0L) {
                        formatListeningDurationCompact(summary.longestSessionDurationMs)
                    } else {
                        emDash
                    },
                    label = stringResource(R.string.presentation_batch_g_stats_habit_longest_session),
                    supporting = null,
                    shape = bentoShape(2),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                HabitTile(
                    icon = Icons.Outlined.AutoGraph,
                    iconShape = RoundedCornerShape(12.dp),
                    iconContainer = MaterialTheme.colorScheme.primaryContainer,
                    onIconContainer = MaterialTheme.colorScheme.onPrimaryContainer,
                    value = String.format(LocalConfiguration.current.locales[0], "%.1f", summary.averageSessionsPerDay),
                    label = stringResource(R.string.presentation_batch_g_stats_habit_sessions_per_day),
                    supporting = pluralStringResource(R.plurals.stats_active_days_count, summary.activeDays, summary.activeDays),
                    shape = bentoShape(3),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }
    }
}

@Composable
private fun HabitTile(
    icon: ImageVector,
    iconShape: Shape,
    iconContainer: Color,
    onIconContainer: Color,
    value: String,
    label: String,
    supporting: String?,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(iconShape)
                .background(iconContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = onIconContainer,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(
            Modifier
                .weight(1f)
                .heightIn(min = 18.dp)
        )
        val valueStyle = MaterialTheme.typography.headlineSmall
        // Fixed height, so neighbouring tiles line up however far a long value has to shrink.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(LocalDensity.current) { valueStyle.lineHeight.toDp() }),
            contentAlignment = Alignment.BottomStart
        ) {
            BasicText(
                text = value,
                style = valueStyle.copy(
                    fontFamily = rememberStatsFlexFont(weight = 750, width = 110f),
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 12.sp,
                    maxFontSize = valueStyle.fontSize,
                    stepSize = 1.sp
                )
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontFamily = rememberStatsFlexFont(weight = 560, width = 102f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (supporting != null) {
            Text(
                text = supporting,
                modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// endregion

@Composable
private fun HighlightRow(
    title: String,
    value: String,
    supporting: String,
    icon: ImageVector
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private enum class TimelineMetric(
    @StringRes val displayNameRes: Int,
    @StringRes val descriptionRes: Int,
    val extractValue: (PlaybackStatsRepository.TimelineEntry) -> Double,
) {
    ListeningTime(
        displayNameRes = R.string.presentation_batch_g_stats_timeline_metric_listening_time,
        descriptionRes = R.string.presentation_batch_g_stats_timeline_metric_listening_time_desc,
        extractValue = { it.totalDurationMs.toDouble() },
    ),
    PlayCount(
        displayNameRes = R.string.presentation_batch_g_stats_timeline_metric_play_count,
        descriptionRes = R.string.presentation_batch_g_stats_timeline_metric_play_count_desc,
        extractValue = { it.playCount.toDouble() },
    ),
    AverageSession(
        displayNameRes = R.string.presentation_batch_g_stats_timeline_metric_avg_session,
        descriptionRes = R.string.presentation_batch_g_stats_timeline_metric_avg_session_desc,
        extractValue = { it.averageSessionDurationMs.toDouble() },
    )
}

@Composable
private fun TimelineMetric.formatEntryValue(entry: PlaybackStatsRepository.TimelineEntry): String = when (this) {
    TimelineMetric.ListeningTime -> formatListeningDurationCompact(entry.totalDurationMs)
    TimelineMetric.PlayCount -> pluralStringResource(R.plurals.presentation_batch_g_stats_n_plays, entry.playCount, entry.playCount)
    TimelineMetric.AverageSession -> formatListeningDurationCompact(entry.averageSessionDurationMs)
}

/** The value shown on a bar: too narrow for [formatEntryValue]'s "12 plays", so only the number. */
@Composable
private fun TimelineMetric.formatBarValue(entry: PlaybackStatsRepository.TimelineEntry): String = when (this) {
    TimelineMetric.PlayCount -> NumberFormat.getIntegerInstance().format(entry.playCount)
    TimelineMetric.ListeningTime, TimelineMetric.AverageSession -> formatEntryValue(entry)
}

/** [formatBarValue] with the hours above the minutes. */
@Composable
private fun TimelineMetric.formatStackedBarValue(entry: PlaybackStatsRepository.TimelineEntry): String {
    val durationMs = when (this) {
        TimelineMetric.PlayCount -> return formatBarValue(entry)
        TimelineMetric.ListeningTime -> entry.totalDurationMs
        TimelineMetric.AverageSession -> entry.averageSessionDurationMs
    }
    val totalMinutes = TimeUnit.MILLISECONDS.toMinutes(durationMs)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    if (hours == 0L || minutes == 0L) return formatBarValue(entry)
    return stringResource(R.string.duration_hours_short, hours) + "\n" +
        stringResource(R.string.duration_minutes_short, minutes)
}

private class BarValues(val texts: List<String>, val style: TextStyle, val height: Dp)

/**
 * The values above bars [barWidth] wide: on one line when they all fit, otherwise with hours above
 * minutes. Every bar gets the same text size, shrunk only as far as the widest value needs.
 */
@Composable
private fun rememberBarValues(
    entries: ImmutableList<PlaybackStatsRepository.TimelineEntry>,
    metric: TimelineMetric,
    style: TextStyle,
    barWidth: Dp
): BarValues {
    val oneLine = entries.map { metric.formatBarValue(it) }
    val stacked = entries.map { metric.formatStackedBarValue(it) }
    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    return remember(oneLine, stacked, style, barWidth, textMeasurer, density) {
        fun measure(texts: List<String>, textStyle: TextStyle): IntSize {
            val sizes = texts.map { textMeasurer.measure(text = it, style = textStyle, softWrap = false).size }
            return IntSize(width = sizes.maxOf { it.width }, height = sizes.maxOf { it.height })
        }
        with(density) {
            val barWidthPx = barWidth.toPx()
            val oneLineSize = measure(oneLine, style)
            if (oneLineSize.width <= barWidthPx) {
                BarValues(oneLine, style, oneLineSize.height.toDp())
            } else {
                // A little under the exact ratio, because glyph widths are rounded at each size.
                val scale = (barWidthPx * 0.97f / measure(stacked, style).width).coerceAtMost(1f)
                val fittedStyle = style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale)
                BarValues(stacked, fittedStyle, measure(stacked, fittedStyle).height.toDp())
            }
        }
    }
}

private enum class TimelineChartLayout {
    Vertical,
    Horizontal
}

private data class TimelineChartSpec(
    val layout: TimelineChartLayout,
    val minItemWidth: Dp,
    val maxItemWidth: Dp,
    val chartHeight: Dp,
    val labelMaxLines: Int,
    val horizontalContentPadding: Dp,
    val itemSpacing: Dp = 10.dp
)

@OptIn(ExperimentalTextApi::class)
@Composable
private fun rememberStatsSectionTitleStyle(): TextStyle {
    return remember {
        androidx.compose.ui.text.TextStyle(
            fontFamily = FontFamily(
                Font(
                    resId = R.font.gflex_variable,
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(570)
                    )
                )
            ),
            fontWeight = FontWeight(570),
            fontSize = 24.sp,
            lineHeight = 28.sp,
            letterSpacing = (-0.2).sp
        )
    }.withTitleFont()
}

@OptIn(ExperimentalTextApi::class)
@Composable
private fun rememberStatsAxisLabelStyle(range: StatsTimeRange): TextStyle {
    val fontSize = when (range) {
        StatsTimeRange.DAY, StatsTimeRange.WEEK -> 10.sp
        StatsTimeRange.MONTH, StatsTimeRange.ALL -> 11.sp
        StatsTimeRange.YEAR -> 10.sp
    }
    return remember(range, fontSize) {
        TextStyle(
            fontFamily = FontFamily(
                Font(
                    resId = R.font.gflex_variable,
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(520)
                    )
                )
            ),
            fontWeight = FontWeight(520),
            fontSize = fontSize,
            lineHeight = if (range == StatsTimeRange.YEAR) 12.sp else 11.sp,
            letterSpacing = 0.sp
        )
    }.withInterfaceFont()
}

@Composable
private fun rememberStatsMetricValueStyle(compact: Boolean): TextStyle {
    return remember(compact) {
        TextStyle(
            fontFamily = com.pixel.player.ui.theme.cachedGenreFont(
                weight = 650,
                width = 95f,
                grade = 30
            ),
            fontWeight = FontWeight(650),
            fontSize = if (compact) 10.sp else 12.sp,
            lineHeight = if (compact) 12.sp else 14.sp,
            letterSpacing = 0.sp
        )
    }.withInterfaceFont()
}

@Composable
private fun ListeningTimelineSection(
    summary: PlaybackStatsRepository.PlaybackStatsSummary?,
    selectedMetric: TimelineMetric,
    onMetricSelected: (TimelineMetric) -> Unit,
    modifier: Modifier = Modifier
) {
    val range = summary?.range ?: StatsTimeRange.WEEK
    val timeline = remember(summary) { summary?.timeline.orEmpty().toImmutableList() }
    val hasTimeline = timeline.isNotEmpty() && timeline.any { it.totalDurationMs > 0L || it.playCount > 0 }
    val sectionTitleStyle = rememberStatsSectionTitleStyle()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.presentation_batch_g_stats_section_listening_timeline),
                style = sectionTitleStyle,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = timelineSupportingCopy(selectedMetric = selectedMetric, range = range),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            TimelineMetric.entries.forEach { metric ->
                val isSelected = metric == selectedMetric
                ToggleButton(
                    checked = isSelected,
                    onCheckedChange = { onMetricSelected(metric) },
                    colors = ToggleButtonDefaults.colors(
                        checkedContainerColor = MaterialTheme.colorScheme.primary,
                        checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Text(
                        text = stringResource(metric.displayNameRes),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        if (!hasTimeline) {
            StatsEmptyState(
                icon = Icons.Outlined.PlayCircleOutline,
                title = stringResource(R.string.presentation_batch_g_stats_empty_no_timeline_title),
                subtitle = stringResource(R.string.presentation_batch_g_stats_empty_no_timeline_subtitle)
            )
        } else {
            val cardColor = when (range) {
                StatsTimeRange.DAY, StatsTimeRange.WEEK -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                StatsTimeRange.MONTH, StatsTimeRange.YEAR -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
                StatsTimeRange.ALL -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.40f)
            }
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = cardColor)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 0.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // The badge goes below the texts when they do not fit beside each other.
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = when (range) {
                                    StatsTimeRange.DAY -> stringResource(R.string.presentation_batch_g_stats_rhythm_daily)
                                    StatsTimeRange.WEEK -> stringResource(R.string.presentation_batch_g_stats_rhythm_weekly)
                                    StatsTimeRange.MONTH -> stringResource(R.string.presentation_batch_g_stats_rhythm_monthly)
                                    StatsTimeRange.YEAR -> stringResource(R.string.presentation_batch_g_stats_rhythm_year)
                                    StatsTimeRange.ALL -> stringResource(R.string.presentation_batch_g_stats_rhythm_all_time)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when (range) {
                                    StatsTimeRange.DAY -> stringResource(R.string.presentation_batch_g_stats_grouped_4h)
                                    StatsTimeRange.WEEK -> stringResource(R.string.presentation_batch_g_stats_grouped_dow)
                                    StatsTimeRange.MONTH -> stringResource(R.string.presentation_batch_g_stats_grouped_week_of_month)
                                    StatsTimeRange.YEAR -> stringResource(R.string.presentation_batch_g_stats_grouped_by_month)
                                    StatsTimeRange.ALL -> stringResource(R.string.presentation_batch_g_stats_grouped_by_year)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TimelineMetricBadge(
                            metric = selectedMetric,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }

                    TimelineBarChart(
                        entries = timeline,
                        metric = selectedMetric,
                        range = range
                    )
                }
            }

            val peak = remember(timeline, selectedMetric) {
                timeline.maxByOrNull(selectedMetric.extractValue)?.takeIf { selectedMetric.extractValue(it) > 0.0 }
            }
            if (peak != null) {
                HighlightRow(
                    title = stringResource(R.string.presentation_batch_g_stats_peak_segment),
                    value = range.timelineLabel(peak.position),
                    supporting = selectedMetric.formatEntryValue(peak),
                    icon = Icons.Outlined.AutoGraph
                )
            }
        }
    }
}

@Composable
private fun TimelineMetricBadge(
    metric: TimelineMetric,
    modifier: Modifier = Modifier
) {
    val (containerColor, contentColor) = when (metric) {
        TimelineMetric.ListeningTime -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        TimelineMetric.PlayCount -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        TimelineMetric.AverageSession -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor
    ) {
        Text(
            text = stringResource(metric.displayNameRes),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TimelineBarChart(
    entries: ImmutableList<PlaybackStatsRepository.TimelineEntry>,
    metric: TimelineMetric,
    range: StatsTimeRange,
    modifier: Modifier = Modifier
) {
    if (entries.isEmpty()) return
    val spec = timelineChartSpecFor(range = range, entryCount = entries.size)

    when (spec.layout) {
        TimelineChartLayout.Vertical -> VerticalTimelineBarChart(
            entries = entries,
            metric = metric,
            range = range,
            spec = spec,
            modifier = modifier
        )

        TimelineChartLayout.Horizontal -> HorizontalTimelineBarChart(
            entries = entries,
            metric = metric,
            range = range,
            spec = spec,
            modifier = modifier
        )
    }
}

@Composable
private fun VerticalTimelineBarChart(
    entries: ImmutableList<PlaybackStatsRepository.TimelineEntry>,
    metric: TimelineMetric,
    range: StatsTimeRange,
    spec: TimelineChartSpec,
    modifier: Modifier = Modifier
) {
    val maxMetricValue = entries.maxOfOrNull { metric.extractValue(it) }?.coerceAtLeast(0.0) ?: 0.0
    val hasNonZeroValues = maxMetricValue > 0.0
    val axisLabelStyle = rememberStatsAxisLabelStyle(range)
    val metricValueStyle = rememberStatsMetricValueStyle(compact = true)

    val highlightColor = when (range) {
        StatsTimeRange.DAY, StatsTimeRange.WEEK -> MaterialTheme.colorScheme.primary
        StatsTimeRange.MONTH, StatsTimeRange.YEAR -> MaterialTheme.colorScheme.secondary
        StatsTimeRange.ALL -> MaterialTheme.colorScheme.tertiary
    }
    val regularColor = highlightColor.copy(alpha = 0.72f)
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val spacing = spec.itemSpacing
            val itemCount = entries.size.coerceAtLeast(1)
            val innerWidth = (maxWidth - (spec.horizontalContentPadding * 2)).coerceAtLeast(0.dp)
            val spacingTotal = spacing * (itemCount - 1).coerceAtLeast(0)
            val minimumChartWidth = (spec.minItemWidth * itemCount) + spacingTotal
            val needsHorizontalScroll = minimumChartWidth > innerWidth
            val itemWidth = ((innerWidth - spacingTotal) / itemCount).coerceIn(spec.minItemWidth, spec.maxItemWidth)
            val barValues = rememberBarValues(entries, metric, metricValueStyle, itemWidth)
            // A chart that scrolls starts with the current day, month or year in view.
            val listState = remember(range) {
                val visibleCount = ((innerWidth + spacing) / (itemWidth + spacing)).toInt().coerceAtLeast(1)
                val current = currentTimelineIndex(range, itemCount, LocalDateTime.now())
                LazyListState(firstVisibleItemIndex = (current - visibleCount + 1).coerceAtLeast(0))
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(spec.chartHeight),
                    // Bars stop growing at maxItemWidth, so a wide card has room left on both sides.
                    horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.Bottom,
                    userScrollEnabled = needsHorizontalScroll,
                    contentPadding = PaddingValues(horizontal = spec.horizontalContentPadding)
                ) {
                    itemsIndexed(
                        items = entries,
                        key = { _, entry -> entry.position },
                        contentType = { _, _ -> "stats_entry" }
                    ) { index, entry ->
                        val value = metric.extractValue(entry).coerceAtLeast(0.0)
                        val progress = if (maxMetricValue > 0.0) (value / maxMetricValue).toFloat().coerceIn(0f, 1f) else 0f
                        val isPeak = hasNonZeroValues && (maxMetricValue - value) <= maxMetricValue * 0.01
                        val label = range.timelineLabel(entry.position)
                        val spokenValue = metric.formatEntryValue(entry)

                        Column(
                            modifier = Modifier
                                .width(itemWidth)
                                .clearAndSetSemantics { contentDescription = "$label, $spokenValue" },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier.height(barValues.height),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Text(
                                    text = barValues.texts[index],
                                    style = barValues.style,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    softWrap = false,
                                    overflow = TextOverflow.Visible
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(trackColor),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(if (progress == 0f) 0f else progress)
                                        .clip(CircleShape)
                                        .background(if (isPeak) highlightColor else regularColor)
                                )
                            }
                            Text(
                                text = label,
                                style = axisLabelStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = spec.labelMaxLines,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalTimelineBarChart(
    entries: ImmutableList<PlaybackStatsRepository.TimelineEntry>,
    metric: TimelineMetric,
    range: StatsTimeRange,
    spec: TimelineChartSpec,
    modifier: Modifier = Modifier
) {
    val maxMetricValue = entries.maxOfOrNull { metric.extractValue(it) }?.coerceAtLeast(0.0) ?: 0.0
    val hasNonZeroValues = maxMetricValue > 0.0
    val axisLabelStyle = rememberStatsAxisLabelStyle(range)
    val metricValueStyle = rememberStatsMetricValueStyle(compact = true)
    val highlightColor = when (range) {
        StatsTimeRange.DAY, StatsTimeRange.WEEK -> MaterialTheme.colorScheme.primary
        StatsTimeRange.MONTH, StatsTimeRange.YEAR -> MaterialTheme.colorScheme.secondary
        StatsTimeRange.ALL -> MaterialTheme.colorScheme.tertiary
    }
    val regularColor = highlightColor.copy(alpha = 0.72f)
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val edgeContentPadding = spec.horizontalContentPadding

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        entries.forEach { entry ->
            val value = metric.extractValue(entry).coerceAtLeast(0.0)
            val progress = if (maxMetricValue > 0.0) (value / maxMetricValue).toFloat().coerceIn(0f, 1f) else 0f
            val isPeak = hasNonZeroValues && (maxMetricValue - value) <= maxMetricValue * 0.01
            val label = range.timelineLabel(entry.position)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.width(edgeContentPadding))
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.widthIn(min = 72.dp, max = 96.dp),
                        style = axisLabelStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .clip(CircleShape)
                            .background(trackColor),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(if (progress == 0f) 0f else progress)
                                .clip(CircleShape)
                                .background(if (isPeak) highlightColor else regularColor)
                        )
                    }
                    Text(
                        text = metric.formatEntryValue(entry),
                        modifier = Modifier.widthIn(min = 58.dp),
                        style = metricValueStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.width(edgeContentPadding))
            }
        }
    }
}

@Composable
private fun timelineSupportingCopy(
    selectedMetric: TimelineMetric,
    range: StatsTimeRange
): String {
    val rangeCopy = stringResource(
        when (range) {
            StatsTimeRange.DAY -> R.string.presentation_batch_g_stats_timeline_support_day
            StatsTimeRange.WEEK -> R.string.presentation_batch_g_stats_timeline_support_week
            StatsTimeRange.MONTH -> R.string.presentation_batch_g_stats_timeline_support_month
            StatsTimeRange.YEAR -> R.string.presentation_batch_g_stats_timeline_support_year
            StatsTimeRange.ALL -> R.string.presentation_batch_g_stats_timeline_support_all
        }
    )
    return stringResource(selectedMetric.descriptionRes) + " " + rangeCopy
}

/** Position of the bar that [now] belongs to, see PlaybackStatsRepository's timeline buckets. */
internal fun currentTimelineIndex(range: StatsTimeRange, entryCount: Int, now: LocalDateTime): Int = when (range) {
    StatsTimeRange.DAY -> now.hour / 4
    StatsTimeRange.WEEK -> now.dayOfWeek.value - 1
    StatsTimeRange.MONTH -> (now.dayOfMonth - 1) / 7
    StatsTimeRange.YEAR -> now.monthValue - 1
    StatsTimeRange.ALL -> entryCount - 1
}.coerceIn(0, (entryCount - 1).coerceAtLeast(0))

private fun timelineChartSpecFor(
    range: StatsTimeRange,
    entryCount: Int
): TimelineChartSpec {
    return when (range) {
        StatsTimeRange.DAY -> TimelineChartSpec(
            layout = TimelineChartLayout.Vertical,
            minItemWidth = 52.dp,
            maxItemWidth = 72.dp,
            chartHeight = 224.dp,
            labelMaxLines = 1,
            horizontalContentPadding = 20.dp
        )

        StatsTimeRange.WEEK -> TimelineChartSpec(
            layout = TimelineChartLayout.Vertical,
            // All seven days fit on a phone 360 dp wide.
            minItemWidth = 36.dp,
            maxItemWidth = 68.dp,
            chartHeight = 224.dp,
            labelMaxLines = 1,
            horizontalContentPadding = 12.dp,
            itemSpacing = 6.dp
        )

        StatsTimeRange.MONTH -> TimelineChartSpec(
            layout = TimelineChartLayout.Vertical,
            minItemWidth = 62.dp,
            maxItemWidth = 82.dp,
            chartHeight = 232.dp,
            // Localized week labels such as "Settimana 1" can be wider than a bar.
            labelMaxLines = 2,
            horizontalContentPadding = 16.dp
        )

        StatsTimeRange.YEAR -> TimelineChartSpec(
            layout = TimelineChartLayout.Vertical,
            minItemWidth = 56.dp,
            maxItemWidth = 68.dp,
            chartHeight = 236.dp,
            labelMaxLines = 2,
            horizontalContentPadding = 16.dp
        )

        StatsTimeRange.ALL -> {
            val isSparse = entryCount <= 4
            TimelineChartSpec(
                layout = TimelineChartLayout.Vertical,
                minItemWidth = if (isSparse) 62.dp else 56.dp,
                maxItemWidth = if (isSparse) 78.dp else 66.dp,
                chartHeight = 228.dp,
                labelMaxLines = 1,
                horizontalContentPadding = 16.dp
            )
        }
    }
}

// region Heavy rotation

private enum class RotationDimension(
    @StringRes val labelRes: Int,
    @StringRes val emptyTitleRes: Int,
    @StringRes val emptySubtitleRes: Int,
) {
    Tracks(
        R.string.presentation_batch_g_stats_tab_tracks,
        R.string.presentation_batch_g_stats_empty_no_tracks_title,
        R.string.presentation_batch_g_stats_empty_no_tracks_subtitle
    ),
    Artists(
        R.string.presentation_batch_g_stats_tab_artists,
        R.string.presentation_batch_g_stats_empty_no_artists_title,
        R.string.presentation_batch_g_stats_empty_no_artists_subtitle
    ),
    Albums(
        R.string.presentation_batch_g_stats_tab_albums,
        R.string.presentation_batch_g_stats_empty_no_albums_title,
        R.string.presentation_batch_g_stats_empty_no_albums_subtitle
    ),
    Genres(
        R.string.presentation_batch_g_stats_tab_genres,
        R.string.presentation_batch_g_stats_empty_no_category_title,
        R.string.presentation_batch_g_stats_empty_no_category_subtitle
    );

    val emptyIcon: ImageVector
        get() = when (this) {
            Tracks -> Icons.Outlined.MusicNote
            Artists -> Icons.Outlined.Person
            Albums -> Icons.Outlined.Album
            Genres -> Icons.Outlined.Category
        }
}

/**
 * One ranked row of the heavy-rotation hub, flattened from whichever summary list backs the
 * selected tab. [key] is the song id for tracks, the album id for albums and the display name for
 * everything else.
 */
@Immutable
private data class RotationEntry(
    val key: String,
    val dimension: RotationDimension,
    val title: String,
    val artist: String?,
    val artUri: String?,
    val durationMs: Long,
    val playCount: Int,
    /** Distinct tracks for artists and albums, distinct artists for genres. */
    val childCount: Int,
)

private fun buildRotationEntries(
    summary: PlaybackStatsSummary,
    dimension: RotationDimension,
    artistImages: Map<String, String>
): List<RotationEntry> {
    val entries = when (dimension) {
        RotationDimension.Tracks -> summary.topSongs.ifEmpty { summary.songs }.map {
            RotationEntry(
                key = it.songId,
                dimension = dimension,
                title = it.title,
                artist = it.artist,
                artUri = it.albumArtUri,
                durationMs = it.totalDurationMs,
                playCount = it.playCount,
                childCount = 1
            )
        }

        RotationDimension.Artists -> {
            // The artist's own picture wins; artists without one borrow the cover of their
            // most-played track before falling back to initials.
            val coverByArtist = summary.songs
                .asSequence()
                .filter { !it.albumArtUri.isNullOrBlank() }
                .distinctBy { it.artist }
                .associate { it.artist to it.albumArtUri }
            summary.topArtists.map {
                RotationEntry(
                    key = it.artist,
                    dimension = dimension,
                    title = it.artist,
                    artist = null,
                    artUri = artistImages[it.artist] ?: coverByArtist[it.artist],
                    durationMs = it.totalDurationMs,
                    playCount = it.playCount,
                    childCount = it.uniqueSongs
                )
            }
        }

        RotationDimension.Albums -> summary.topAlbums.map {
            RotationEntry(
                key = it.albumId.toString(),
                dimension = dimension,
                title = it.album,
                artist = it.artist,
                artUri = it.albumArtUri,
                durationMs = it.totalDurationMs,
                playCount = it.playCount,
                childCount = it.uniqueSongs
            )
        }

        RotationDimension.Genres -> summary.topGenres.map {
            RotationEntry(
                key = it.genre,
                dimension = dimension,
                title = it.genre,
                artist = null,
                artUri = null,
                durationMs = it.totalDurationMs,
                playCount = it.playCount,
                childCount = it.uniqueArtists
            )
        }
    }
    return entries.filter { it.durationMs > 0L }.take(HEAVY_ROTATION_LIMIT)
}

@Composable
private fun RotationEntry.supportingText(): String? = when (dimension) {
    RotationDimension.Tracks -> artist?.takeIf { it.isNotBlank() }?.let { artistLabel(it) }
    RotationDimension.Artists -> pluralStringResource(R.plurals.stats_tracks_count, childCount, childCount)
    RotationDimension.Albums ->
        listOfNotNull(artist, pluralStringResource(R.plurals.stats_tracks_count, childCount, childCount))
            .joinToString(" · ")
    RotationDimension.Genres -> pluralStringResource(R.plurals.stats_artists_count, childCount, childCount)
}

@Composable
private fun HeavyRotationSection(
    summary: PlaybackStatsSummary,
    artistImages: Map<String, String>,
    selected: RotationDimension,
    onSelected: (RotationDimension) -> Unit,
    onEntryClick: (RotationEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        StatsSectionHeader(
            title = stringResource(R.string.presentation_batch_g_stats_section_heavy_rotation),
            subtitle = stringResource(R.string.presentation_batch_g_stats_heavy_rotation_subtitle)
        )

        RotationTabSelector(
            selectedTabIndex = selected.ordinal,
            onTabSelected = { index ->
                val dimension = RotationDimension.entries[index]
                if (dimension != selected) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelected(dimension)
                }
            },
            tabs = RotationDimension.entries.map { stringResource(it.labelRes) }
        )

        AnimatedContent(
            targetState = selected,
            transitionSpec = {
                (fadeIn(tween(durationMillis = 220, delayMillis = 60)) +
                    scaleIn(initialScale = 0.96f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)))
                    .togetherWith(fadeOut(tween(durationMillis = 90)))
                    .using(SizeTransform(clip = false))
            },
            label = "heavyRotationContent"
        ) { dimension ->
            val entries = remember(summary, dimension, artistImages) {
                buildRotationEntries(summary, dimension, artistImages)
            }
            if (entries.isEmpty()) {
                StatsEmptyState(
                    icon = dimension.emptyIcon,
                    title = stringResource(dimension.emptyTitleRes),
                    subtitle = stringResource(dimension.emptySubtitleRes)
                )
            } else {
                val leader = entries.first()
                val chasers = entries.drop(1)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RotationSpotlightCard(entry = leader, onClick = onEntryClick)
                    if (chasers.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            chasers.forEachIndexed { index, entry ->
                                RotationRankRow(
                                    entry = entry,
                                    rank = index + 2,
                                    fractionOfLeader = (entry.durationMs.toFloat() / leader.durationMs.coerceAtLeast(1L))
                                        .coerceIn(0f, 1f),
                                    shape = segmentedItemShape(index, chasers.size),
                                    onClick = onEntryClick
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Connected toggle-button tabs that never truncate a label: when every tab fits they fill the
 * width with equal-sized segments, otherwise each segment takes the width its text needs and
 * the whole group scrolls horizontally. The selected tab is scrolled into view.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RotationTabSelector(
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    tabs: List<String>,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val requesters = remember(tabs.size) { List(tabs.size) { BringIntoViewRequester() } }
    LaunchedEffect(selectedTabIndex, tabs.size) {
        requesters.getOrNull(selectedTabIndex)?.bringIntoView()
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val viewportWidth = maxWidth
        val spacingPx = with(LocalDensity.current) { ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx() }
        val tabHeightPx = with(LocalDensity.current) { 52.dp.roundToPx() }

        Layout(
            modifier = Modifier
                .horizontalScroll(scrollState)
                .widthIn(min = viewportWidth),
            content = {
                tabs.forEachIndexed { index, label ->
                    val selected = selectedTabIndex == index
                    ToggleButton(
                        checked = selected,
                        onCheckedChange = { onTabSelected(index) },
                        modifier = Modifier
                            .bringIntoViewRequester(requesters[index])
                            .height(52.dp)
                            .semantics { role = Role.Tab },
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            tabs.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = ToggleButtonDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            checkedContainerColor = MaterialTheme.colorScheme.primary,
                            checkedContentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        elevation = null,
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = rememberStatsFlexFont(
                                weight = if (selected) 720 else 560,
                                width = if (selected) 122f else 104f,
                                rond = if (selected) 92f else 100f
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        ) { measurables, constraints ->
            val count = measurables.size
            if (count == 0) return@Layout layout(constraints.minWidth, 0) {}

            val gaps = spacingPx * (count - 1)
            val natural = measurables.map { it.maxIntrinsicWidth(tabHeightPx) }
            val naturalTotal = natural.sum() + gaps
            val totalWidth = maxOf(naturalTotal, constraints.minWidth)

            // Equal segments (selected one slightly wider) whenever every label fits its share;
            // otherwise natural widths plus any spare room.
            val weights = List(count) { if (it == selectedTabIndex) 1.15f else 1f }
            val weightSum = weights.sum()
            val equal = weights.map { ((totalWidth - gaps) * it / weightSum).toInt() }
            val widths = if (equal.indices.all { equal[it] >= natural[it] }) {
                equal
            } else {
                val spare = totalWidth - naturalTotal
                natural.map { it + spare / count }
            }

            val placeables = measurables.mapIndexed { index, measurable ->
                measurable.measure(Constraints.fixed(widths[index], tabHeightPx))
            }
            layout(totalWidth, tabHeightPx) {
                var x = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(x, 0)
                    x += placeable.width + spacingPx
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RotationSpotlightCard(
    entry: RotationEntry,
    onClick: (RotationEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = animatedPressScale(interactionSource)
    val container = MaterialTheme.colorScheme.secondaryContainer
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    val badgeShape = MaterialShapes.Cookie9Sided.toShape()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val scale = pressScale.value
                scaleX = scale
                scaleY = scale
            }
            .clip(appCornerShape(28.dp))
            .background(container)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = content)
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onClick(entry)
            }
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(106.dp)) {
            RotationArtwork(
                entry = entry,
                cornerRadius = 22.dp,
                large = true,
                modifier = Modifier
                    .size(98.dp)
                    .align(Alignment.BottomEnd)
            )
            // The ring is the card colour, so the badge reads as cut out of the artwork corner.
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .align(Alignment.TopStart)
                    .clip(badgeShape)
                    .background(container)
                    .padding(3.dp)
                    .clip(badgeShape)
                    .background(MaterialTheme.colorScheme.tertiary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = NumberFormat.getIntegerInstance().format(1),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = rememberStatsFlexFont(weight = 800, width = 110f),
                    color = MaterialTheme.colorScheme.onTertiary
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.presentation_batch_g_stats_top_pick),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = rememberStatsFlexFont(weight = 650, width = 110f),
                color = content.copy(alpha = 0.76f)
            )
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = rememberStatsFlexFont(weight = 720, width = 110f),
                color = content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            entry.supportingText()?.let { supporting ->
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodyMedium,
                    color = content.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpotlightStatChip(text = formatListeningDurationCompact(entry.durationMs), contentColor = content)
                SpotlightStatChip(
                    text = pluralStringResource(R.plurals.stats_plays_count, entry.playCount, entry.playCount),
                    contentColor = content
                )
            }
        }
    }
}

@Composable
private fun SpotlightStatChip(text: String, contentColor: Color) {
    Text(
        text = text,
        modifier = Modifier
            .clip(CircleShape)
            .background(contentColor.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        fontFamily = rememberStatsFlexFont(weight = 650, width = 104f),
        color = contentColor,
        maxLines = 1
    )
}

@Composable
private fun RotationRankRow(
    entry: RotationEntry,
    rank: Int,
    fractionOfLeader: Float,
    shape: Shape,
    onClick: (RotationEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = animatedPressScale(interactionSource, pressedScale = 0.97f)
    val meter = animatedFraction(fractionOfLeader)
    val meterColor = MaterialTheme.colorScheme.primary
    val meterTrack = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val scale = pressScale.value
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(interactionSource = interactionSource, indication = ripple()) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                onClick(entry)
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = NumberFormat.getIntegerInstance().format(rank),
            modifier = Modifier.width(20.dp),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = rememberStatsFlexFont(weight = 740, width = 108f),
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center
        )
        RotationArtwork(
            entry = entry,
            cornerRadius = 12.dp,
            large = false,
            modifier = Modifier.size(48.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = rememberStatsFlexFont(weight = 640, width = 104f),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            entry.supportingText()?.let { supporting ->
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .height(5.dp)
                    .drawBehind {
                        val radius = CornerRadius(size.height / 2f)
                        drawRoundRect(color = meterTrack, cornerRadius = radius)
                        val width = size.width * meter.value.coerceIn(0f, 1f)
                        if (width > 0f) {
                            val shownWidth = width.coerceAtLeast(size.height)
                            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - shownWidth else 0f
                            drawRoundRect(
                                color = meterColor,
                                topLeft = Offset(left, 0f),
                                size = Size(shownWidth, size.height),
                                cornerRadius = radius
                            )
                        }
                    }
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatListeningDurationCompact(entry.durationMs),
                style = MaterialTheme.typography.labelLarge,
                fontFamily = rememberStatsFlexFont(weight = 700, width = 106f),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = pluralStringResource(R.plurals.stats_plays_count, entry.playCount, entry.playCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun RotationArtwork(
    entry: RotationEntry,
    cornerRadius: Dp,
    large: Boolean,
    modifier: Modifier = Modifier
) {
    val targetSize = if (large) coil.size.Size(300, 300) else SmartImageCompactListTargetSize
    when {
        entry.dimension == RotationDimension.Genres -> MonogramArtwork(
            text = entry.title,
            shape = RoundedStarShape(sides = 8, curve = 0.1, rotation = 0f),
            large = large,
            modifier = modifier
        )

        entry.dimension == RotationDimension.Artists && entry.artUri.isNullOrBlank() -> MonogramArtwork(
            text = entry.title,
            shape = CircleShape,
            large = large,
            modifier = modifier
        )

        else -> SmartImage(
            model = entry.artUri,
            contentDescription = null,
            shape = if (entry.dimension == RotationDimension.Artists) CircleShape else RoundedCornerShape(cornerRadius),
            targetSize = targetSize,
            modifier = modifier
        )
    }
}

@Composable
private fun MonogramArtwork(
    text: String,
    shape: Shape,
    large: Boolean,
    modifier: Modifier = Modifier
) {
    val placeholder = stringResource(R.string.presentation_batch_g_stats_avatar_placeholder)
    val initials = remember(text, placeholder) {
        text.split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString(separator = "") { it.first().uppercaseChar().toString() }
            .ifBlank { placeholder }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.tertiaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
            fontFamily = rememberStatsFlexFont(weight = 760, width = 112f),
            color = MaterialTheme.colorScheme.onTertiaryContainer
        )
    }
}

// endregion

// region Listening variety

@Immutable
private data class VarietySlice(
    @StringRes val labelRes: Int,
    val durationMs: Long,
    val share: Float,
)

private fun varietySlices(summary: PlaybackStatsSummary): List<VarietySlice> {
    val durations = summary.songDurationsMs
    val total = durations.sum().coerceAtLeast(1L)
    val topOne = durations.firstOrNull() ?: 0L
    val topTwoThree = durations.drop(1).take(2).sum()
    val others = (total - topOne - topTwoThree).coerceAtLeast(0L)
    return listOf(
        VarietySlice(R.string.presentation_batch_g_stats_slice_top_1, topOne, topOne.toFloat() / total),
        VarietySlice(R.string.presentation_batch_g_stats_slice_top_2_3, topTwoThree, topTwoThree.toFloat() / total),
        VarietySlice(R.string.presentation_batch_g_stats_slice_others, others, others.toFloat() / total),
    ).filter { it.durationMs > 0L }
}

@Composable
private fun ListeningVarietyCard(
    summary: PlaybackStatsSummary,
    modifier: Modifier = Modifier
) {
    val slices = remember(summary) { varietySlices(summary) }
    val sliceColors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StatsSectionHeader(
            title = stringResource(R.string.presentation_batch_g_stats_section_listening_variety),
            subtitle = stringResource(R.string.presentation_batch_g_stats_track_concentration_subtitle)
        )

        if (slices.isEmpty()) {
            StatsEmptyState(
                icon = Icons.Outlined.AutoGraph,
                title = stringResource(R.string.presentation_batch_g_stats_empty_no_concentration_title),
                subtitle = stringResource(R.string.presentation_batch_g_stats_empty_no_concentration_subtitle)
            )
            return@Column
        }

        val topThreeShare = slices
            .filter { it.labelRes != R.string.presentation_batch_g_stats_slice_others }
            .sumOf { it.share.toDouble() }
            .toFloat()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(appCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            VarietyCapsuleBar(slices = slices, colors = sliceColors)

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                slices.forEachIndexed { index, slice ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(sliceColors[index])
                        )
                        Text(
                            text = stringResource(slice.labelRes),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = formatListeningDurationCompact(slice.durationMs),
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = rememberStatsFlexFont(weight = 620, width = 104f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VarietyMetricPill(
                    value = stringResource(R.string.presentation_batch_g_stats_percent, (topThreeShare * 100f).roundToInt()),
                    label = stringResource(R.string.presentation_batch_g_stats_top_three_share_label),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                VarietyMetricPill(
                    value = String.format(LocalConfiguration.current.locales[0], "%.1f", summary.averagePlaysPerSong),
                    label = stringResource(R.string.presentation_batch_g_stats_avg_plays_per_track),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }
    }
}

@Composable
private fun VarietyCapsuleBar(
    slices: List<VarietySlice>,
    colors: List<Color>,
    modifier: Modifier = Modifier
) {
    // Segments open out from equal thirds into their real proportions.
    val reveal = animatedFraction(1f)
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .height(22.dp),
        content = {
            slices.forEachIndexed { index, _ ->
                val first = index == 0
                val last = index == slices.lastIndex
                val outer = 11.dp
                val inner = 4.dp
                Box(
                    modifier = Modifier
                        .clip(
                            RoundedCornerShape(
                                topStart = if (first) outer else inner,
                                bottomStart = if (first) outer else inner,
                                topEnd = if (last) outer else inner,
                                bottomEnd = if (last) outer else inner
                            )
                        )
                        .background(colors[index])
                )
            }
        }
    ) { measurables, constraints ->
        // Read here and not in composition, so the opening only lays the bar out again.
        val opened = reveal.value.coerceIn(0f, 1f)
        val evenShare = 1f / slices.size
        // Keep slivers visible: a 1% slice still gets a readable nub.
        val weights = slices.map { evenShare + (it.share.coerceAtLeast(0.03f) - evenShare) * opened }
        val weightSum = weights.sum()
        val gap = 4.dp.roundToPx()
        val available = (constraints.maxWidth - gap * (slices.size - 1)).coerceAtLeast(0)
        var remaining = available
        val placeables = measurables.mapIndexed { index, measurable ->
            val width = if (index == slices.lastIndex) remaining else (available * weights[index] / weightSum).roundToInt()
            remaining -= width
            measurable.measure(Constraints.fixed(width, constraints.maxHeight))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            var x = 0
            placeables.forEach { placeable ->
                placeable.placeRelative(x, 0)
                x += placeable.width + gap
            }
        }
    }
}

@Composable
private fun VarietyMetricPill(
    value: String,
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(containerColor)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = rememberStatsFlexFont(weight = 760, width = 112f),
            color = contentColor,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor.copy(alpha = 0.8f),
            maxLines = 2
        )
    }
}

// endregion
