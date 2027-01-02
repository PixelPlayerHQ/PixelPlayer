package com.pixel.player.presentation.screens

import com.pixel.player.ui.theme.withTitleFont
import com.pixel.player.ui.theme.appCornerShape

import com.pixel.player.presentation.components.PlayShuffleButtons
import com.pixel.player.presentation.components.rememberSwipeToQueue
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.stats.displayNameRes

import com.pixel.player.utils.traceSection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.stats.StatsTimeRange
import com.pixel.player.presentation.components.HeaderRevealTopBar
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.RecentlyPlayedRangeSelector
import com.pixel.player.presentation.components.SongInfoBottomSheet
import com.pixel.player.presentation.components.WholeWordAutoSize
import com.pixel.player.presentation.components.subcomps.EnhancedSongListItem
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.model.RecentlyPlayedGroup
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.RecentlyPlayedViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.persistentListOf

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RecentlyPlayedScreen(
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    recentlyPlayedViewModel: RecentlyPlayedViewModel = hiltViewModel(),
    navController: NavController
) = traceSection("RecentlyPlayedScreen.Composition") {
    val context = LocalContext.current
    val queueRecentlyPlayed = stringResource(R.string.presentation_batch_b_queue_recently_played)
    val selectedRange by recentlyPlayedViewModel.selectedRange.collectAsStateWithLifecycle()
    val recentlyPlayed by recentlyPlayedViewModel.uiState.collectAsStateWithLifecycle()
    val currentSongId by remember(playerViewModel.stablePlayerState) {
        playerViewModel.stablePlayerState.map { it.currentSong?.id }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val isPlaying by remember(playerViewModel.stablePlayerState) {
        playerViewModel.stablePlayerState.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val favoriteSongIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)
    val swipeToQueue = rememberSwipeToQueue(playerViewModel)
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()
    val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

    val lazyListState = rememberLazyListState()
    var showSongInfoBottomSheet by remember { mutableStateOf(false) }
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    val bottomBarHeightDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val queueSongs = recentlyPlayed?.songs ?: persistentListOf()

    val bgColors = listOf(
        MaterialTheme.colorScheme.secondary.copy(alpha = 0.24f),
        MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
        MaterialTheme.colorScheme.surface
    )

    val backgroundBrush = remember(bgColors) {
        Brush.verticalGradient(
            colors = bgColors,
            endY = 1200f
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
    ) {
        val shown = recentlyPlayed
        if (shown == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                ContainedLoadingIndicator()
            }
        } else {
            // Per item, because the header keeps its background from edge to edge.
            val sideMargins = LocalScreenSideMargins.current
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "recently_played_header") {
                    ExpressiveRecentlyPlayedHeader(
                        title = stringResource(R.string.presentation_batch_b_recently_played_title),
                        scrollState = lazyListState
                    )
                }

                item(key = "recently_played_range_selector") {
                    RecentlyPlayedRangeSelector(
                        selected = selectedRange,
                        onRangeSelected = recentlyPlayedViewModel::selectRange,
                        modifier = Modifier.padding(sideMargins)
                    )
                }

                if (queueSongs.isNotEmpty()) {
                    item(key = "recently_played_actions") {
                        PlayShuffleButtons(
                            playLabel = stringResource(R.string.presentation_batch_b_play_latest),
                            onPlay = {
                                val firstSong = queueSongs.firstOrNull() ?: return@PlayShuffleButtons
                                playerViewModel.playSongs(
                                    queueSongs,
                                    firstSong,
                                    queueRecentlyPlayed,
                                    startUnshuffled = true
                                )
                            },
                            onShuffle = {
                                playerViewModel.playSongsShuffled(
                                    songsToPlay = queueSongs,
                                    queueName = queueRecentlyPlayed,
                                    startAtZero = true,
                                )
                            },
                            modifier = Modifier.padding(sideMargins).padding(horizontal = 16.dp)
                        )
                    }
                }

                if (queueSongs.isEmpty()) {
                    item(key = "recently_played_empty") {
                        RecentlyPlayedEmptyState(
                            range = shown.range,
                            modifier = Modifier.padding(sideMargins).padding(horizontal = 16.dp)
                        )
                    }
                } else {
                    shown.groups.forEach { group ->
                        item(key = "recently_played_time_${group.start}", contentType = "recently_played_time") {
                            RecentlyPlayedTimestampDivider(
                                label = remember(group.start, shown.range, shown.today, context) {
                                    recentlyPlayedGroupLabel(context, group, shown.range, shown.today)
                                },
                                isHourBucket = shown.range == StatsTimeRange.DAY,
                                modifier = Modifier.padding(sideMargins).padding(horizontal = 16.dp)
                            )
                        }
                        items(group.songs, key = { songUi -> songUi.song.id }, contentType = { "recently_played_song" }) { item ->
                            EnhancedSongListItem(
                                modifier = Modifier.padding(sideMargins).padding(horizontal = 16.dp),
                                song = item.song,
                                isCurrentSong = currentSongId == item.song.id,
                                isPlaying = currentSongId == item.song.id && isPlaying,
                                onClick = {
                                    playerViewModel.onSongListTapPlaySongs(
                                        songsToPlay = queueSongs,
                                        startSong = item.song,
                                        queueName = queueRecentlyPlayed
                                    )
                                },
                                onSwipeToQueue = swipeToQueue?.let { { it(item.song) } },
                                onMoreOptionsClick = { song ->
                                    playerViewModel.selectSongForInfo(song)
                                    showSongInfoBottomSheet = true
                                }
                            )
                        }
                    }
                }
            }
        }

        if (showSongInfoBottomSheet && selectedSongForInfo != null) {
            val song = selectedSongForInfo!!
            SongInfoBottomSheet(
                song = song,
                isFavorite = favoriteSongIds.contains(song.id),
                onToggleFavorite = {
                    playerViewModel.toggleFavoriteSpecificSong(song)
                },
                onDismiss = {
                    showSongInfoBottomSheet = false
                    showPlaylistBottomSheet = false
                },
                onPlaySong = {
                    if (queueSongs.isNotEmpty()) {
                        playerViewModel.playSongs(queueSongs, song, queueRecentlyPlayed)
                    }
                    showSongInfoBottomSheet = false
                },
                onAddToQueue = {
                    playerViewModel.addSongToQueue(song)
                    showSongInfoBottomSheet = false
                },
                onAddNextToQueue = {
                    playerViewModel.addSongNextToQueue(song)
                    showSongInfoBottomSheet = false
                },
                onAddToPlayList = {
                    showPlaylistBottomSheet = true
                },
                onDeleteFromDevice = playerViewModel::deleteFromDevice,
                onNavigateToAlbum = {
                    songPages.openAlbum(song)
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtist = {
                    songPages.openArtist(song)
                    showSongInfoBottomSheet = false
                },
                onNavigateToArtistById = { artistId ->
                    songPages.openArtist(song, artistId)
                    showSongInfoBottomSheet = false
                },
                onNavigateToGenre = {
                    song.genre?.let {
                        navController.navigateSafely(Screen.GenreDetail.createRoute(it))
                    }
                    showSongInfoBottomSheet = false
                },
                onEditSong = { changes ->
                    playerViewModel.editSongMetadata(song, changes)
                },
                removeFromListTrigger = {}
            )

            if (showPlaylistBottomSheet) {
                PlaylistBottomSheet(
                    playlistUiState = playlistUiState,
                    songs = persistentListOf(song),
                    onDismiss = { showPlaylistBottomSheet = false },
                    bottomBarHeight = bottomBarHeightDp,
                    playerViewModel = playerViewModel,
                )
            }
        }

        HeaderRevealTopBar(
            title = stringResource(R.string.presentation_batch_b_recently_played_title),
            lazyListState = lazyListState,
            handoverOffset = HeaderHandoverOffset,
            onBackClick = rememberBackAction(navController)
        )
    }
}

/** Scroll distance after which the header's title slides under the top bar, which takes it over. */
private val HeaderHandoverOffset = 80.dp

@Composable
private fun ExpressiveRecentlyPlayedHeader(
    title: String,
    scrollState: LazyListState
) {
    val parallaxOffset by remember {
        derivedStateOf {
            if (scrollState.firstVisibleItemIndex == 0) scrollState.firstVisibleItemScrollOffset * 0.36f else 0f
        }
    }
    val headerAlpha by remember {
        derivedStateOf {
            (1f - (scrollState.firstVisibleItemScrollOffset / 520f)).coerceIn(0f, 1f)
        }
    }

    val surface = MaterialTheme.colorScheme.surface
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val titleStyle = rememberRecentlyPlayedTitleStyle()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .graphicsLayer {
                translationY = parallaxOffset
                alpha = headerAlpha
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            secondary.copy(alpha = 0.24f),
                            primary.copy(alpha = 0.10f),
                            surface.copy(alpha = 0.95f),
                            surface
                        ),
                        endY = 780f
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(LocalScreenSideMargins.current)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Bottom
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                autoSize = RecentlyPlayedTitleAutoSize,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val RecentlyPlayedTitleAutoSize =
    WholeWordAutoSize(maxFontSizeSp = 34f, minFontSizeSp = 16f, stepSp = 1f)

@OptIn(ExperimentalTextApi::class)
@Composable
private fun rememberRecentlyPlayedTitleStyle(): TextStyle {
    return remember {
        TextStyle(
            fontFamily = FontFamily(
                Font(
                    resId = R.font.gflex_variable,
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(560),
                        FontVariation.width(122f),
                        FontVariation.grade(40),
                        FontVariation.Setting("ROND", 100f),
                        FontVariation.Setting("XTRA", 520f),
                        FontVariation.Setting("YOPQ", 90f),
                        FontVariation.Setting("YTLC", 505f)
                    )
                )
            ),
            fontWeight = FontWeight(560),
            fontSize = 34.sp,
            // Relative so they follow the auto-sized font size.
            lineHeight = 1.12.em,
            letterSpacing = (-0.012).em
        )
    }.withTitleFont()
}

@Composable
private fun RecentlyPlayedTimestampDivider(
    label: String,
    isHourBucket: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val railColor = if (isHourBucket) colors.primary else colors.secondary
    val chipContainer = if (isHourBucket) {
        colors.primaryContainer.copy(alpha = 0.78f)
    } else {
        colors.secondaryContainer.copy(alpha = 0.78f)
    }
    val chipContent = if (isHourBucket) colors.onPrimaryContainer else colors.onSecondaryContainer
    // The lines on both sides fade away from the label.
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fadedRail = railColor.copy(alpha = 0f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.horizontalGradient(
                        colors = if (isRtl) listOf(railColor.copy(alpha = 0.50f), fadedRail)
                        else listOf(fadedRail, railColor.copy(alpha = 0.50f))
                    )
                )
        )
        Surface(
            color = chipContainer,
            shape = appCornerShape(22.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(railColor)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = chipContent
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.horizontalGradient(
                        colors = if (isRtl) listOf(fadedRail, railColor.copy(alpha = 0.50f))
                        else listOf(railColor.copy(alpha = 0.50f), fadedRail)
                    )
                )
        )
    }
}

@Composable
private fun RecentlyPlayedEmptyState(
    range: StatsTimeRange,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = appCornerShape(26.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.presentation_batch_b_recent_empty_title,
                    stringResource(range.displayNameRes())
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.presentation_batch_b_recent_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun recentlyPlayedGroupLabel(
    context: android.content.Context,
    group: RecentlyPlayedGroup,
    range: StatsTimeRange,
    today: LocalDate
): String {
    val date = group.start.toLocalDate()
    val skeleton = when {
        range == StatsTimeRange.DAY -> if (android.text.format.DateFormat.is24HourFormat(context)) "Hm" else "ha"
        date == today -> return context.getString(R.string.presentation_batch_b_date_today)
        date == today.minusDays(1) -> return context.getString(R.string.presentation_batch_b_date_yesterday)
        range == StatsTimeRange.YEAR || range == StatsTimeRange.ALL -> "yMMMd"
        else -> "EEEMMMd"
    }
    return group.start.format(cachedRecentlyPlayedDateFormatter(skeleton, Locale.getDefault()))
}

private val RecentlyPlayedDateFormatters =
    java.util.concurrent.ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

private fun cachedRecentlyPlayedDateFormatter(skeleton: String, locale: Locale): DateTimeFormatter =
    RecentlyPlayedDateFormatters.computeIfAbsent(skeleton to locale) { (p, l) ->
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(l, p), l)
    }
