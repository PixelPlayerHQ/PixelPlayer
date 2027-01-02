package com.pixel.player.presentation.screens

import com.pixel.player.ui.theme.withTitleFont

import com.pixel.player.presentation.components.PlayShuffleButtons
import com.pixel.player.presentation.components.rememberSwipeToQueue
import com.pixel.player.presentation.navigation.navigateSafely

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.pixel.player.presentation.components.HeaderRevealTopBar
import androidx.compose.ui.text.font.FontWeight
import com.pixel.player.utils.traceSection
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.LocalScreenSideMargins
import com.pixel.player.presentation.components.LocalNavBarLayout
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.PlaylistBottomSheet
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.SongInfoBottomSheet
import com.pixel.player.presentation.components.WholeWordAutoSize
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import com.pixel.player.presentation.components.threeShapeSwitch
import com.pixel.player.presentation.components.rememberArtworkTargetSize
import com.pixel.player.presentation.components.resolveNavBarOccupiedHeight
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.window.core.layout.WindowSizeClass
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.navigation.rememberSongPageNavigator
import com.pixel.player.presentation.viewmodel.MainViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.presentation.viewmodel.SmartMixTarget
import com.pixel.player.presentation.viewmodel.SmartMixViewModel
import com.pixel.player.utils.formatDuration
import com.pixel.player.utils.shapes.RoundedStarShape
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.pixel.player.presentation.components.subcomps.EnhancedSongListItem
import com.pixel.player.presentation.utils.getSegmentedItemShape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.persistentListOf

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DailyMixScreen(
    mainViewModel: MainViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel,
    navController: NavController,
    smartMixViewModel: SmartMixViewModel = hiltViewModel(),
    mixReasonsViewModel: com.pixel.player.presentation.viewmodel.MixReasonsViewModel = hiltViewModel(),
) = traceSection("DailyMixScreen.Composition") {
    val explainedSong by mixReasonsViewModel.explained.collectAsStateWithLifecycle()
    explainedSong?.let { explained ->
        com.pixel.player.presentation.components.WhyThisSongDialog(
            song = explained.song,
            reasons = explained.reasons,
            onDismiss = mixReasonsViewModel::dismiss,
        )
    }
    val dailyMixTitle = stringResource(R.string.presentation_batch_b_daily_mix_title)
    val dailyMixSongs: ImmutableList<Song> by playerViewModel.dailyMixSongs.collectAsStateWithLifecycle()
    val isDailyMixLoading by playerViewModel.isDailyMixLoading.collectAsStateWithLifecycle()
    val currentSongId by remember { playerViewModel.stablePlayerState.map { it.currentSong?.id }.distinctUntilChanged() }.collectAsStateWithLifecycle(initialValue = null)
    val isPlaying by remember { playerViewModel.stablePlayerState.map { it.isPlaying }.distinctUntilChanged() }.collectAsStateWithLifecycle(initialValue = false)
    val songPages = rememberSongPageNavigator(navController, playerViewModel.songPages)
    val swipeToQueue = rememberSwipeToQueue(playerViewModel)
    val systemNavBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val useNavigationRail = currentWindowAdaptiveInfoV2().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val bottomBarHeightDp = resolveNavBarOccupiedHeight(LocalNavBarLayout.current, systemNavBarInset, useNavigationRail)
    var showPlaylistBottomSheet by remember { mutableStateOf(false) }
    val favoriteSongIds by playerViewModel.favoriteSongIds.collectAsStateWithLifecycle()
    val selectedSongForInfo by playerViewModel.selectedSongForInfo.collectAsStateWithLifecycle()

    val lazyListState = rememberLazyListState()

    var showSongInfoSheet by remember { mutableStateOf(false) }

    val surfaceContainer = MaterialTheme.colorScheme.surface
    val headerColor = MaterialTheme.colorScheme.primary
    val backgroundBrush = remember(surfaceContainer, headerColor) {
        Brush.verticalGradient(
            colors = listOf(
                headerColor.copy(alpha = 0.25f),
                surfaceContainer.copy(alpha = 0.5f),
                surfaceContainer
            ),
            endY = 1200f
        )
    }

    if (showSongInfoSheet && selectedSongForInfo != null) {
        val song = selectedSongForInfo!!
        val removeFromListTrigger = remember(dailyMixSongs) {
            {
                playerViewModel.removeFromDailyMix(song.id)
            }
        }
        SongInfoBottomSheet(
            song = song,
            isFavorite = favoriteSongIds.contains(song.id),
            onToggleFavorite = { playerViewModel.toggleFavoriteSpecificSong(song) },
            onDismiss = { showSongInfoSheet = false },
            onPlaySong = {
                playerViewModel.showAndPlaySong(song, dailyMixSongs, dailyMixTitle, isVoluntaryPlay = false)
                showSongInfoSheet = false
            },
            onAddToQueue = {
                playerViewModel.addSongToQueue(song)
                showSongInfoSheet = false
            },
            onAddNextToQueue = {
                playerViewModel.addSongNextToQueue(song)
                showSongInfoSheet = false
            },
            onAddToPlayList = {
                showPlaylistBottomSheet = true;
            },
            onDeleteFromDevice = playerViewModel::deleteFromDevice,
            onNavigateToAlbum = {
                songPages.openAlbum(song)
                showSongInfoSheet = false
            },
            onNavigateToArtist = {
                songPages.openArtist(song)
                showSongInfoSheet = false
            },
            onNavigateToArtistById = { artistId ->
                songPages.openArtist(song, artistId)
                showSongInfoSheet = false
            },
            onNavigateToGenre = {
                song.genre?.let {
                    navController.navigateSafely(Screen.GenreDetail.createRoute(it))
                }
                showSongInfoSheet = false
            },
            onEditSong = { changes ->
                playerViewModel.editSongMetadata(song, changes)
            },
            removeFromListTrigger = removeFromListTrigger
        )

        if (showPlaylistBottomSheet) {
            val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()

            PlaylistBottomSheet(
                playlistUiState = playlistUiState,
                songs = persistentListOf(song),
                onDismiss = { showPlaylistBottomSheet = false },
                bottomBarHeight = bottomBarHeightDp,
                playerViewModel = playerViewModel,
            )
        }
    }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
    ) {
        if (dailyMixSongs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (isDailyMixLoading) {
                    ContainedLoadingIndicator()
                } else {
                    ExpressiveEmptyState(
                        icon = painterResource(R.drawable.rounded_instant_mix_24),
                        title = stringResource(R.string.daily_mix_empty_title),
                        body = stringResource(R.string.daily_mix_empty_body),
                        actionLabel = stringResource(R.string.dialog_regenerate),
                        onAction = playerViewModel::forceUpdateDailyMix,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                }
            }
        } else {
            // Per item, because the header keeps its background from edge to edge.
            val sideMargins = LocalScreenSideMargins.current
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item(key = "daily_mix_header") {
                    ExpressiveDailyMixHeader(
                        songs = dailyMixSongs,
                        scrollState = lazyListState,
                        onTuneMix = { smartMixViewModel.open(SmartMixTarget.DailyMix) }
                    )
                }

                item(key = "play_shuffle_buttons") {
                    PlayShuffleButtons(
                        playLabel = stringResource(R.string.presentation_batch_b_play_it),
                        onPlay = {
                            if (dailyMixSongs.isNotEmpty()) {
                                playerViewModel.playSongs(
                                    dailyMixSongs,
                                    dailyMixSongs.first(),
                                    dailyMixTitle,
                                    startUnshuffled = true
                                )
                            }
                        },
                        onShuffle = {
                            if (dailyMixSongs.isNotEmpty()) {
                                playerViewModel.playSongsShuffled(
                                    songsToPlay = dailyMixSongs,
                                    queueName = dailyMixTitle,
                                    startAtZero = true,
                                )
                            }
                        },
                        enabled = dailyMixSongs.isNotEmpty(),
                        modifier = Modifier.padding(sideMargins).padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }

                item(key = "why_this_song_hint") {
                    Text(
                        text = stringResource(R.string.why_this_song_daily_mix_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(sideMargins).padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }

                itemsIndexed(
                    items = dailyMixSongs,
                    key = { _, song -> song.id },
                    contentType = { _, _ -> "song" }
                ) { index, song ->
                    EnhancedSongListItem(
                        modifier = Modifier
                            .padding(sideMargins)
                            .padding(horizontal = 16.dp),
                        song = song,
                        customShape = getSegmentedItemShape(index, dailyMixSongs.size),
                        isCurrentSong = currentSongId == song.id,
                        isPlaying = currentSongId == song.id && isPlaying,
                        onClick = { playerViewModel.onSongListTap(song, dailyMixSongs, dailyMixTitle, isVoluntaryPlay = false) },
                        onSwipeToQueue = swipeToQueue?.let { { it(song) } },
                        onLongPress = { mixReasonsViewModel.explainDailyMixSong(song) },
                        onMoreOptionsClick = {
                            playerViewModel.selectSongForInfo(song)
                            showSongInfoSheet = true
                        }
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .height(80.dp)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.surfaceContainerLowest.copy(0.5f),
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    )
                )
        ) {

        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .height(50.dp)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceContainerLowest.copy(0.5f),
                            Color.Transparent,
                        )
                    )
                )
        ) {

        }

        HeaderRevealTopBar(
            title = dailyMixTitle,
            lazyListState = lazyListState,
            handoverOffset = HeaderHandoverOffset,
            onBackClick = rememberBackAction(navController)
        )
    }
}

private val DailyMixTitleAutoSize = WholeWordAutoSize(maxFontSizeSp = 44f, minFontSizeSp = 16f, stepSp = 1f)

/** Scroll distance after which the large header has faded and the bar takes over its title. */
private val HeaderHandoverOffset = 150.dp

@Composable
private fun ExpressiveDailyMixHeader(
    songs: ImmutableList<Song>,
    scrollState: LazyListState,
    onTuneMix: () -> Unit
) = traceSection("ExpressiveDailyMixHeader.Composition") {
    val dailyMixHeaderTitle = stringResource(R.string.presentation_batch_b_daily_mix_title)
    val albumArts = remember(songs) { songs.map { it.albumArtUriString }.distinct().take(3) }
    val totalDuration = remember(songs) { songs.sumOf { it.duration } }

    val titleStyle = rememberDailyMixTitleStyle()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .graphicsLayer {
                val scrolled = if (scrollState.firstVisibleItemIndex == 0) scrollState.firstVisibleItemScrollOffset else 0
                translationY = scrolled * 0.5f
                alpha = (1f - scrolled / HeaderHandoverOffset.toPx()).coerceIn(0f, 1f)
            }
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Row(
                // The width of the three covers. The last one takes all that the first two leave.
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalArrangement = Arrangement.spacedBy((-80).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                albumArts.forEachIndexed { index, artUrl ->
                    val size = when (index) {
                        0 -> 180.dp
                        1 -> 220.dp
                        2 -> 180.dp
                        else -> 150.dp
                    }
                    val rotation = when (index) {
                        0 -> -15f
                        1 -> 0f
                        2 -> 15f
                        else -> 0f
                    }
                    val shape = threeShapeSwitch(index, thirdShapeCornerRadius = 30.dp)
                    val targetSize = rememberArtworkTargetSize(size, maxPx = 768)

                    if (index == 2) {
                        Box(
                            modifier = Modifier.layout { measurable, constraints ->
                                val placeable = measurable.measure(
                                    Constraints.fixed(width = size.roundToPx(), height = size.roundToPx())
                                )
                                layout(constraints.maxWidth, placeable.height) {
                                    val xOffset = (constraints.maxWidth - placeable.width) / 2
                                    placeable.placeRelative(xOffset, 0)
                                }
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .graphicsLayer { rotationZ = rotation }
                                    .clip(shape)
                            ) {
                                SmartImage(
                                    model = artUrl ?: R.drawable.rounded_album_24,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    targetSize = targetSize,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(size)
                                .graphicsLayer { rotationZ = rotation }
                                .clip(shape)
                        ) {
                            SmartImage(
                                model = artUrl ?: R.drawable.rounded_album_24,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                targetSize = targetSize,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.1f),
                            Color.Transparent,
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                            MaterialTheme.colorScheme.surface
                        ),
                        startY = 0f,
                        endY = 900f
                    )
                )
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(LocalScreenSideMargins.current)
                .padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .padding(start = 6.dp)
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = dailyMixHeaderTitle,
                    style = titleStyle,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    autoSize = DailyMixTitleAutoSize,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    modifier = Modifier.padding(start = 3.dp),
                    text = pluralStringResource(
                        R.plurals.presentation_batch_b_songs_dot_duration,
                        songs.size,
                        songs.size,
                        formatDuration(totalDuration)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LargeExtendedFloatingActionButton(
                onClick = onTuneMix,
                shape = RoundedStarShape(
                    sides = 8,
                    curve = 0.05,
                    rotation = 0f
                )
            ) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    painter = painterResource(R.drawable.ic_smart_mix),
                    contentDescription = stringResource(R.string.mix_tune_today)
                )
            }
        }
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
private fun rememberDailyMixTitleStyle(): TextStyle {
    return remember {
        TextStyle(
            fontFamily = FontFamily(
                Font(
                    resId = R.font.gflex_variable,
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(436),
                        FontVariation.width(102f),
                        FontVariation.Setting("ROND", 100f),
                        FontVariation.Setting("XTRA", 520f),
                        FontVariation.Setting("YOPQ", 90f),
                        FontVariation.Setting("YTLC", 505f)
                    )
                )
            ),
            fontWeight = FontWeight(760),
            fontSize = 44.sp,
            // Relative so it follows the auto-sized font size.
            lineHeight = 1.15.em
        )
    }.withTitleFont()
}
