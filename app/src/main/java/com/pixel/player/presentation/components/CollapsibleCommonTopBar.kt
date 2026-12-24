package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.pixel.player.ui.theme.PixelPlayerStatusBarStyle

/** How opaque a bar is that fills in over the first half of its collapse. */
internal val CollapsibleTopBarState.solidAlpha: Float
    get() = (collapseFraction * 2f).coerceIn(0f, 1f)

/**
 * The collapsing top bar of the secondary screens. The lambdas are read while it is laid out or
 * drawn, so scrolling recomposes nothing.
 *
 * @param containerAlpha opacity of [containerColor].
 * @param expandedTitleHeight height of the box at the bottom of the open bar that centers the title.
 * @param titleFontSizeRange size of the title in the open and in the collapsed bar.
 */
@Composable
fun CollapsibleCommonTopBar(
    title: String,
    state: CollapsibleTopBarState,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    expandedTitleStartPadding: Dp = 20.dp,
    collapsedTitleEndPadding: Dp = 24.dp,
    expandedTitleEndPadding: Dp = 24.dp,
    expandedTitleHeight: Dp = 88.dp,
    titleStyle: TextStyle = MaterialTheme.typography.headlineMedium,
    titleFontSizeRange: Pair<TextUnit, TextUnit> = titleStyle.fontSize * 1.2f to titleStyle.fontSize * 0.8f,
    maxLines: Int = 2,
    collapsedMaxLines: Int = 1,
    expandedSubtitleMaxLines: Int = 1,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    containerAlpha: () -> Float = { state.solidAlpha },
    titleAlpha: () -> Float = { 1f },
    subtitleAlpha: () -> Float = { 1f - state.collapseFraction },
    syncStatusBarWithContainer: Boolean = true,
    marqueeCollapsedTitle: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    if (syncStatusBarWithContainer) {
        PixelPlayerStatusBarStyle {
            containerColor.copy(alpha = containerColor.alpha * containerAlpha()).compositeOver(colors.surface)
        }
    }

    // Read once the actions are laid out, so the collapsed title ends before them.
    var actionsWidthPx by remember { mutableIntStateOf(0) }
    val actionsEndPadding = with(LocalDensity.current) { actionsWidthPx.toDp() } + 8.dp

    Box(
        modifier = modifier
            .zIndex(5f)
            .fillMaxWidth()
            .drawBehind { drawRect(containerColor, alpha = containerAlpha()) }
    ) {
        ScrollsListBehind(state.lazyListState)
        Box(
            modifier = Modifier
                .collapsibleTopBarHeight(state)
                .fillMaxSize()
                .padding(LocalScreenSideMargins.current)
                .statusBarsPadding()
        ) {
            ExpressiveBackButton(
                onClick = onBackClick,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 4.dp)
                    .zIndex(1f)
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .onSizeChanged { actionsWidthPx = it.width }
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                actions()
            }

            ExpressiveTopBarContent(
                title = title,
                state = state,
                subtitle = subtitle,
                expandedTitleStartPadding = expandedTitleStartPadding,
                collapsedTitleEndPadding = maxOf(collapsedTitleEndPadding, actionsEndPadding),
                expandedTitleEndPadding = expandedTitleEndPadding,
                expandedTitleHeight = expandedTitleHeight,
                titleStyle = titleStyle,
                titleFontSizeRange = titleFontSizeRange,
                maxLines = maxLines,
                collapsedMaxLines = collapsedMaxLines,
                expandedSubtitleMaxLines = expandedSubtitleMaxLines,
                titleColor = { colors.onSurface },
                titleAlpha = titleAlpha,
                subtitleAlpha = subtitleAlpha,
                marqueeCollapsedTitle = marqueeCollapsedTitle
            )
        }
    }
}
