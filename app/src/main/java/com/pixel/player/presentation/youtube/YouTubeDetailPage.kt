package com.pixel.player.presentation.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.presentation.components.CollapsingCoverBackdrop
import com.pixel.player.presentation.components.DetailHeroFloatingLayer
import com.pixel.player.presentation.components.DetailHeroMenuAction
import com.pixel.player.presentation.components.DetailHeroPinnedActionsHeight
import com.pixel.player.presentation.components.DetailLayoutMode
import com.pixel.player.presentation.components.DetailTopBar
import com.pixel.player.presentation.components.ExpressiveBackButton
import com.pixel.player.presentation.components.ExpressiveScrollBar
import com.pixel.player.presentation.components.HeroCoverOverlap
import com.pixel.player.presentation.components.HeroPlayState
import com.pixel.player.presentation.components.MediaDetailHero
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.RecentlyPlayedSongOptionsSheet
import com.pixel.player.presentation.components.ReportPageColor
import com.pixel.player.presentation.components.ShimmerBox
import com.pixel.player.presentation.components.ShimmerHost
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.TwoPaneDetailLayout
import com.pixel.player.presentation.components.detailColumnSidePadding
import com.pixel.player.presentation.components.detailScrollbarInset
import com.pixel.player.presentation.components.heroTitleStyle
import com.pixel.player.presentation.components.listOffsetPx
import com.pixel.player.presentation.components.rememberCollapsibleTopBarState
import com.pixel.player.presentation.components.rememberDetailHeroDock
import com.pixel.player.presentation.components.rememberDetailLayoutMode
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.SongPageNavigator
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.viewmodel.PlaybackHighlightState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.ui.theme.LocalShowScrollbar
import com.pixel.player.ui.theme.withPresetSurfaces
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList

private val OpenBarHeight = 300.dp

/** What the rows and headings of YouTubeComponents.kt keep from the edge by themselves. */
private val OwnRowInset = 16.dp

/** The colors of the page's picture, as on the album and artist pages of the library. */
@Composable
internal fun YouTubeArtworkTheme(
    artworkUrl: String?,
    playerViewModel: PlayerViewModel,
    content: @Composable () -> Unit
) {
    val isDarkTheme = LocalPixelPlayerDarkTheme.current
    val baseColorScheme = MaterialTheme.colorScheme
    val colorSchemeFlow = remember(artworkUrl) {
        playerViewModel.themeStateHolder.getAlbumColorSchemeFlow(artworkUrl.orEmpty())
    }
    val colorSchemePair by colorSchemeFlow.collectAsStateWithLifecycle()
    val colorScheme = remember(colorSchemePair, isDarkTheme, baseColorScheme) {
        colorSchemePair?.let { pair -> if (isDarkTheme) pair.dark else pair.light } ?: baseColorScheme
    }.withPresetSurfaces()
    MaterialTheme(
        colorScheme = colorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes
    ) {
        ReportPageColor(MaterialTheme.colorScheme.surface)
        content()
    }
}

/** The title, the line below it and the play buttons of a [YouTubeDetailPage]. */
@Immutable
internal class YouTubeHero(
    val title: String,
    val metaLine: String?,
    /** Under the title once the bar is closed. */
    val barSubtitle: String,
    val titleStyle: TextStyle?,
    val playState: HeroPlayState,
    val menuActions: ImmutableList<DetailHeroMenuAction>,
    val isEnabled: Boolean,
    val onShuffle: () -> Unit,
    val onPlay: () -> Unit,
    val chip: (@Composable () -> Unit)? = null,
    /** Whether a tap on one of the buttons still waits for songs. */
    val isPreparing: Boolean = false,
)

/**
 * The page of an album, playlist or artist, laid out as AlbumDetailScreen and ArtistDetailScreen
 * lay out those of the library.
 *
 * @param rows the items below the hero. Shelves and plain rows bring their own margins; a group of
 *   rows takes the padding that is passed.
 */
@Composable
internal fun YouTubeDetailPage(
    hero: YouTubeHero,
    artworkUrl: String?,
    artworkDescription: String,
    isArtist: Boolean,
    onBack: () -> Unit,
    topEndAction: (@Composable (Modifier) -> Unit)? = null,
    rows: LazyListScope.(groupPadding: PaddingValues, scrollbarInset: Dp) -> Unit
) {
    val lazyListState = rememberLazyListState()
    val density = LocalDensity.current
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val layoutMode = rememberDetailLayoutMode()
    val titleStyle = hero.titleStyle ?: heroTitleStyle()
    val placeholder = if (isArtist) R.drawable.rounded_artist_24 else R.drawable.ic_music_placeholder

    if (layoutMode == DetailLayoutMode.TwoPane) {
        TwoPaneDetailLayout(
            listState = lazyListState,
            onBack = onBack,
            artwork = { artworkModifier ->
                SmartImage(
                    model = artworkUrl,
                    contentDescription = artworkDescription,
                    shape = if (isArtist) CircleShape else RoundedCornerShape(28.dp),
                    placeholderResId = placeholder,
                    errorResId = placeholder,
                    targetSize = Size(1024, 1024),
                    modifier = artworkModifier
                )
            },
            hero = {
                MediaDetailHero(
                    title = hero.title,
                    metaLine = hero.metaLine,
                    chip = hero.chip,
                    onShuffle = hero.onShuffle,
                    onPlay = hero.onPlay,
                    playState = hero.playState,
                    menuActions = hero.menuActions,
                    enabled = hero.isEnabled,
                    isPreparing = hero.isPreparing,
                    titleStyle = titleStyle
                )
            },
            topEndAction = if (topEndAction == null) null else ({ topEndAction(Modifier) }),
            listContent = { scrollbarInset -> rows(PaddingValues(end = scrollbarInset), scrollbarInset) }
        )
        return
    }

    val columnSidePadding = detailColumnSidePadding(layoutMode, windowWidth)
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val minTopBarHeight = 64.dp + statusBarHeight
    val topBarState = rememberCollapsibleTopBarState(
        lazyListState = lazyListState,
        minHeight = minTopBarHeight,
        maxHeight = OpenBarHeight,
        opensWhenPulled = true
    )
    val heroOverlapPx = with(density) { HeroCoverOverlap.toPx() }
    val listTopPadding = minTopBarHeight + 8.dp
    val listTopPaddingPx = with(density) { listTopPadding.toPx() }
    val listBottomPadding =
        MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 8.dp
    val titleEndPadding = if (topEndAction != null) 88.dp else 24.dp
    val headerImageSize = remember(windowWidth, density) {
        with(density) { Size(width = windowWidth.roundToPx(), height = OpenBarHeight.toPx().roundToInt()) }
    }
    val dock = rememberDetailHeroDock(
        heroTopPx = {
            if (lazyListState.firstVisibleItemIndex == 0) {
                topBarState.listOffsetPx(heroOverlapPx) + listTopPaddingPx - lazyListState.firstVisibleItemScrollOffset
            } else {
                null
            }
        },
        // Docking starts once the header is collapsed and the list itself scrolls, so a list too
        // short to scroll never leaves the title half-way.
        dockStartHeroTopPx = listTopPaddingPx,
        heroStartPadding = columnSidePadding,
        collapsedBarBottom = minTopBarHeight,
        hasBarSubtitle = true,
        collapsedTitleEndPadding = titleEndPadding,
        titleStyle = titleStyle
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .nestedScroll(topBarState.nestedScrollConnection)
    ) {
        val isScrollbarEnabled = LocalShowScrollbar.current
        val showScrollBar by remember(isScrollbarEnabled, topBarState) {
            derivedStateOf {
                isScrollbarEnabled && topBarState.collapseFraction > 0.95f &&
                    (lazyListState.canScrollForward || lazyListState.canScrollBackward)
            }
        }

        // Behind the list, so the hero can ride up over the lower part of the picture.
        CollapsingCoverBackdrop(topBarState) {
            SmartImage(
                model = artworkUrl,
                contentDescription = artworkDescription,
                contentScale = ContentScale.Crop,
                placeholderResId = placeholder,
                errorResId = placeholder,
                targetSize = headerImageSize,
                crossfadeDurationMillis = 0
            )
        }

        val scrollbarInset = detailScrollbarInset
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, topBarState.listOffsetPx(heroOverlapPx)) },
            contentPadding = PaddingValues(
                start = columnSidePadding - OwnRowInset,
                top = listTopPadding,
                end = columnSidePadding - OwnRowInset,
                bottom = listBottomPadding
            )
        ) {
            item(key = "youtube_hero", contentType = "youtube_hero") {
                // A box of its own: the hero tells the dock where its parts are inside of it.
                Box(Modifier.padding(horizontal = OwnRowInset)) {
                    MediaDetailHero(
                        title = hero.title,
                        metaLine = hero.metaLine,
                        chip = hero.chip,
                        onShuffle = hero.onShuffle,
                        onPlay = hero.onPlay,
                        playState = hero.playState,
                        menuActions = hero.menuActions,
                        enabled = hero.isEnabled,
                        isPreparing = hero.isPreparing,
                        dock = dock,
                        titleStyle = titleStyle
                    )
                }
            }
            // Only rows make room for the scrollbar, so the hero stays centered.
            rows(PaddingValues(start = OwnRowInset, end = OwnRowInset + scrollbarInset), scrollbarInset)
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
            title = hero.title,
            subtitle = hero.barSubtitle,
            state = topBarState,
            dock = dock,
            onBackClick = onBack,
            titleEndPadding = titleEndPadding
        ) {
            topEndAction?.invoke(Modifier.padding(end = 12.dp, top = 4.dp))
        }

        DetailHeroFloatingLayer(
            title = hero.title,
            dock = dock,
            listState = lazyListState,
            onShuffle = hero.onShuffle,
            onPlay = hero.onPlay,
            menuActions = hero.menuActions,
            playState = hero.playState,
            enabled = hero.isEnabled,
            isPreparing = hero.isPreparing,
            titleStyle = titleStyle,
            metaLine = hero.metaLine,
            chip = hero.chip
        )
    }
}

/** How the play button of a page with [songs] relates to what is playing. */
@Composable
internal fun rememberHeroPlayState(
    songs: List<Song>,
    playbackHighlightState: State<PlaybackHighlightState>
): State<HeroPlayState> {
    val songIds = remember(songs) { songs.mapTo(HashSet()) { it.id } }
    return remember(songIds, playbackHighlightState) {
        derivedStateOf {
            val highlight = playbackHighlightState.value
            when {
                highlight.currentSongId == null || highlight.currentSongId !in songIds -> HeroPlayState.Idle
                highlight.showPauseButton -> HeroPlayState.Playing
                else -> HeroPlayState.Paused
            }
        }
    }
}

/** A detail page that is not there: it loads in its own layout, or says what went wrong. */
@Composable
internal fun YouTubeDetailStatus(
    problem: YouTubeProblem?,
    isArtist: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        if (problem == null) {
            ShimmerHost { DetailPlaceholder(isArtist) }
        } else {
            YouTubeProblemState(
                problem = problem,
                onRetry = onRetry,
                modifier = Modifier
                    .align(Alignment.Center)
                    .statusBarsPadding()
                    .padding(top = 64.dp, bottom = MiniPlayerHeight)
            )
        }
        // In the same place as in the top bar that takes over with the content.
        ExpressiveBackButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 4.dp)
        )
    }
}

@Composable
private fun DetailPlaceholder(isArtist: Boolean) {
    if (rememberDetailLayoutMode() == DetailLayoutMode.TwoPane) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 64.dp, start = 32.dp, end = 24.dp)
                .youTubeLoading(),
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(0.38f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ShimmerBox(
                    Modifier
                        .weight(1f, fill = false)
                        .aspectRatio(1f)
                        .clip(if (isArtist) CircleShape else RoundedCornerShape(28.dp))
                )
                HeroPlaceholder(Modifier.padding(bottom = MiniPlayerHeight + 16.dp))
            }
            Column(Modifier.weight(0.62f)) { RowsPlaceholder(isArtist) }
        }
        return
    }
    val sidePadding = detailColumnSidePadding(
        rememberDetailLayoutMode(),
        LocalWindowInfo.current.containerDpSize.width
    )
    Column(modifier = Modifier.fillMaxSize().youTubeLoading()) {
        ShimmerBox(
            Modifier
                .fillMaxWidth()
                .height(OpenBarHeight - HeroCoverOverlap)
        )
        HeroPlaceholder(Modifier.padding(top = 16.dp, bottom = 12.dp))
        Column(Modifier.padding(horizontal = sidePadding - OwnRowInset)) { RowsPlaceholder(isArtist) }
    }
}

@Composable
private fun HeroPlaceholder(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        ShimmerBox(Modifier.size(width = 220.dp, height = 32.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.height(12.dp))
        ShimmerBox(Modifier.size(width = 160.dp, height = 16.dp).clip(RoundedCornerShape(4.dp)))
        Spacer(Modifier.height(20.dp))
        ShimmerBox(Modifier.width(330.dp).height(60.dp).clip(CircleShape))
    }
}

@Composable
private fun RowsPlaceholder(isArtist: Boolean) {
    if (isArtist) {
        YouTubeTitlePlaceholder()
        YouTubeTracksPlaceholder(count = 5)
    } else {
        Column(
            modifier = Modifier
                .padding(horizontal = OwnRowInset)
                .clip(RoundedCornerShape(24.dp)),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            repeat(8) { ShimmerBox(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(8.dp))) }
        }
    }
}

/**
 * The song menu of the YouTube Music pages. Playing from it keeps the page's [queue]. [songPages]
 * comes from the page, because looking up where to go outlasts the sheet.
 */
@Composable
internal fun YouTubeSongOptionsSheet(
    song: Song,
    queue: ImmutableList<Song>,
    queueName: String,
    songPages: SongPageNavigator,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    onDismiss: () -> Unit
) {
    RecentlyPlayedSongOptionsSheet(
        song = song,
        queueSongs = queue,
        queueName = queueName,
        playerViewModel = playerViewModel,
        onDismiss = onDismiss,
        onNavigateToAlbum = { songPages.openAlbum(it) },
        onNavigateToArtist = { shownSong, artistId -> songPages.openArtist(shownSong, artistId) },
        onNavigateToGenre = { shownSong ->
            shownSong.genre?.let { navController.navigateSafely(Screen.GenreDetail.createRoute(it)) }
        }
    )
}
