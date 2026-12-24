package com.pixel.player.presentation.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import com.pixel.player.R
import com.pixel.player.ui.theme.LocalShowScrollbar
import com.pixel.player.ui.theme.PixelPlayerStatusBarStyle

/**
 * Room the rows of an album, artist or genre page leave for the scrollbar. Taken from the start and
 * kept, so that the rows are not laid out again when the bar shows up in the middle of a scroll.
 */
internal val detailScrollbarInset: Dp
    @Composable get() = if (LocalShowScrollbar.current) 8.dp else 0.dp

/** How an album or artist screen arranges itself in the current window. */
internal enum class DetailLayoutMode {
    /** Full-width collapsing header over the list. */
    Phone,

    /** The same collapsing header, with the hero and list kept to a readable column. */
    TabletColumn,

    /** Artwork and actions fixed on the start side, the track list scrolling on the end side. */
    TwoPane,
}

private val PhoneSidePadding = 16.dp
private val TabletColumnMinSidePadding = 24.dp
private val TabletColumnMaxWidth = 720.dp
private val DetailListMaxWidth = 880.dp
private val TwoPaneTopFade = 24.dp

/**
 * A short window (a landscape phone, or a large screen split horizontally) keeps the phone
 * layout; the header needs the height. Wide landscape windows split into two panes, and every
 * other medium or larger window centres the phone layout in a readable column.
 */
internal fun resolveDetailLayoutMode(
    windowSizeClass: WindowSizeClass,
    isLandscape: Boolean,
): DetailLayoutMode = when {
    !windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) ||
        !windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND) ->
        DetailLayoutMode.Phone
    isLandscape && windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) ->
        DetailLayoutMode.TwoPane
    else -> DetailLayoutMode.TabletColumn
}

@Composable
internal fun rememberDetailLayoutMode(): DetailLayoutMode = resolveDetailLayoutMode(
    windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass,
    isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
)

/**
 * Side padding of the single-column hero and list. Detail screens hide the navigation rail, so
 * [windowWidth] is the width they lay out in.
 */
internal fun detailColumnSidePadding(mode: DetailLayoutMode, windowWidth: Dp): Dp {
    if (mode != DetailLayoutMode.TabletColumn) return PhoneSidePadding
    return ((windowWidth - TabletColumnMaxWidth) / 2).coerceAtLeast(TabletColumnMinSidePadding)
}

/**
 * Album / artist screen for large landscape windows. The collapsing header of the phone layout
 * would crop the artwork to a thin strip and stretch every row across the display, so the
 * artwork, title and actions take a fixed pane and only the list scrolls.
 *
 * @param listState shared with the other layouts of the page, so that turning or folding the
 *   device keeps its place.
 * @param artwork drawn in a square slot of the size passed to it.
 * @param hero title, subtitle and buttons under the artwork.
 * @param topEndAction optional button mirroring the back button, at the far top corner.
 * @param extraBottomPadding room for content the caller draws over the bottom of the list.
 * @param listContent items of the scrolling pane; receives the end inset rows leave for the
 *   scrollbar.
 */
@Composable
internal fun TwoPaneDetailLayout(
    listState: LazyListState,
    onBack: () -> Unit,
    artwork: @Composable (Modifier) -> Unit,
    hero: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    topEndAction: (@Composable () -> Unit)? = null,
    itemSpacing: Dp = 0.dp,
    extraBottomPadding: Dp = 0.dp,
    listContent: LazyListScope.(scrollbarInset: Dp) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomClearance = MiniPlayerHeight + navInset + 16.dp
    // Room for the back button and the top-end action above the content.
    val contentTop = statusBarTop + 64.dp
    val backgroundTint = colors.primaryContainer.copy(alpha = 0.32f)
    val backgroundBrush = remember(backgroundTint, colors.surface) {
        Brush.verticalGradient(listOf(backgroundTint, colors.surface))
    }
    // The background's top colour, over the rows that scroll under the clock and the top buttons.
    val topBandBrush = remember(backgroundTint, colors.surface, contentTop) {
        val topColor = backgroundTint.compositeOver(colors.surface)
        Brush.verticalGradient(
            0f to topColor,
            1f - TwoPaneTopFade / contentTop to topColor,
            1f to topColor.copy(alpha = 0f)
        )
    }

    PixelPlayerStatusBarStyle(color = colors.surface)

    val isScrollbarEnabled = LocalShowScrollbar.current
    val showScrollBar by remember(isScrollbarEnabled, listState) {
        derivedStateOf {
            isScrollbarEnabled && (listState.canScrollForward || listState.canScrollBackward)
        }
    }
    val scrollbarInset = detailScrollbarInset

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surface)
            .background(backgroundBrush)
    ) {
        val heroPaneWidth = (maxWidth * 0.38f).coerceIn(320.dp, 460.dp)
        Row(Modifier.fillMaxSize()) {
            BoxWithConstraints(
                modifier = Modifier
                    .width(heroPaneWidth)
                    .fillMaxHeight()
                    .padding(top = contentTop, bottom = bottomClearance),
                contentAlignment = Alignment.Center
            ) {
                // The artwork gives up height first, so the title and buttons stay on screen;
                // past its minimum the pane scrolls.
                val artworkSize = minOf(heroPaneWidth - 64.dp, maxHeight - 244.dp)
                    .coerceAtLeast(144.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    artwork(Modifier.size(artworkSize))
                    Spacer(Modifier.height(16.dp))
                    hero()
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .widthIn(max = DetailListMaxWidth)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 8.dp,
                        end = 24.dp,
                        top = contentTop,
                        bottom = bottomClearance + extraBottomPadding
                    ),
                    verticalArrangement = Arrangement.spacedBy(itemSpacing)
                ) {
                    listContent(scrollbarInset)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(contentTop)
                        .background(topBandBrush)
                )
                if (showScrollBar) {
                    ExpressiveScrollBar(
                        listState = listState,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = contentTop, bottom = bottomClearance + extraBottomPadding)
                    )
                }
            }
        }

        FilledIconButton(
            onClick = onBack,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.surfaceContainerLow,
                contentColor = colors.onSurface
            ),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 16.dp, top = 12.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.auth_cd_back)
            )
        }
        if (topEndAction != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 16.dp, top = 12.dp)
            ) {
                topEndAction()
            }
        }
    }
}
