package com.pixel.player.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.model.RecentlyPlayedSongUiModel
import com.pixel.player.presentation.viewmodel.ThemeStateHolder
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel
import kotlinx.collections.immutable.ImmutableList

private val HomeRecentlyPlayedPillSpacing = 8.dp
private const val HomeRecentlyPlayedPillsLimit = 10
private const val HomeRecentlyPlayedRows = 3
internal const val RecentlyPlayedSectionMinSongsToShow = 4
private val HomeRecentlyPlayedPillArtSize = 38.dp
private val HomeRecentlyPlayedPillArtPadding = 10.dp
private val HomeRecentlyPlayedPillEndPadding = 12.dp
private val HomeRecentlyPlayedPillMinWidth = 120.dp
private val HomeRecentlyPlayedPillMaxWidth = 300.dp
private val HomeRecentlyPlayedDefaultContentPadding = PaddingValues(horizontal = 8.dp)

// At the default font size; both grow with the user's.
private val HomeRecentlyPlayedPillTextHeight = 36.dp
private val HomeRecentlyPlayedPillTextMaxWidth = 160.dp

@Composable
fun RecentlyPlayedSection(
    songs: ImmutableList<RecentlyPlayedSongUiModel>,
    onSongClick: (Song) -> Unit,
    onSongLongClick: (Song) -> Unit,
    onOpenAllClick: () -> Unit,
    themeStateHolder: ThemeStateHolder,
    currentSongId: String? = null,
    contentPadding: PaddingValues = HomeRecentlyPlayedDefaultContentPadding,
    modifier: Modifier = Modifier
) {
    val visibleSongs = remember(songs) { songs.take(HomeRecentlyPlayedPillsLimit) }
    if (visibleSongs.size < RecentlyPlayedSectionMinSongsToShow) return

    // The newest songs come first in reading order: down the rows, then on to the next column.
    val songRows = remember(visibleSongs) {
        List(HomeRecentlyPlayedRows) { row ->
            visibleSongs.filterIndexed { index, _ -> index % HomeRecentlyPlayedRows == row }
        }
    }
    val textScale = with(LocalDensity.current) { 14.sp.toDp() / 14.dp }.coerceAtLeast(1f)
    val pillHeight = HomeRecentlyPlayedPillArtSize + HomeRecentlyPlayedPillArtPadding * 2 +
        HomeRecentlyPlayedPillTextHeight * (textScale - 1f)
    val pillMaxWidth = (
        HomeRecentlyPlayedPillArtPadding * 2 + HomeRecentlyPlayedPillArtSize + HomeRecentlyPlayedPillEndPadding +
            HomeRecentlyPlayedPillTextMaxWidth * textScale
        ).coerceAtMost(HomeRecentlyPlayedPillMaxWidth)

    Column(
        modifier = modifier
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                modifier = Modifier.padding(start = 6.dp),
                text = stringResource(R.string.presentation_batch_g_recently_played_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            FilledIconButton(
                modifier = Modifier
                    .height(40.dp)
                    .width(64.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.secondary
                ),
                onClick = onOpenAllClick
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = stringResource(R.string.home_cd_show_all_recently_played),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(HomeRecentlyPlayedPillSpacing)
        ) {
            songRows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(HomeRecentlyPlayedPillSpacing)) {
                    row.forEach { item ->
                        key(item.song.id) {
                            RecentlyPlayedPill(
                                item = item,
                                isCurrentSong = currentSongId == item.song.id,
                                height = pillHeight,
                                themeStateHolder = themeStateHolder,
                                modifier = Modifier.widthIn(HomeRecentlyPlayedPillMinWidth, pillMaxWidth),
                                onClick = { onSongClick(item.song) },
                                onLongClick = { onSongLongClick(item.song) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentlyPlayedPill(
    item: RecentlyPlayedSongUiModel,
    isCurrentSong: Boolean,
    height: Dp,
    themeStateHolder: ThemeStateHolder,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val isDark = LocalPixelPlayerDarkTheme.current
    val albumColorSchemeState by remember(item.song.albumArtUriString, themeStateHolder) {
        themeStateHolder.getAlbumColorSchemeFlow(item.song.albumArtUriString.orEmpty())
    }.collectAsStateWithLifecycle()

    val albumColorScheme = remember(albumColorSchemeState, isDark) {
        albumColorSchemeState?.let { if (isDark) it.dark else it.light }
    }

    val targetContainerColor = albumColorScheme?.primaryContainer ?: MaterialTheme.colorScheme.primaryContainer
    val targetTitleColor = albumColorScheme?.onPrimaryContainer ?: MaterialTheme.colorScheme.onPrimaryContainer
    val targetArtistColor = targetTitleColor.copy(alpha = 0.80f)

    val animatedCorner by animateDpAsState(
        targetValue = if (isCurrentSong) 14.dp else (height / 2),
        animationSpec = tween(durationMillis = 280),
        label = "pillCorner"
    )
    val animatedContainer by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 280),
        label = "pillContainer"
    )
    val titleColor by animateColorAsState(
        targetValue = targetTitleColor,
        animationSpec = tween(durationMillis = 280),
        label = "pillTitleColor"
    )
    val artistColor by animateColorAsState(
        targetValue = targetArtistColor,
        animationSpec = tween(durationMillis = 280),
        label = "pillArtistColor"
    )
    val shape = RoundedCornerShape(animatedCorner)

    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = animatedContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .height(height)
            .clip(shape)
            // Pills have no more-options button, so a long press opens the song options.
            // combinedClickable performs the long-press haptic itself.
            .combinedClickable(
                onLongClickLabel = stringResource(R.string.presentation_batch_b_more_options),
                onLongClick = onLongClick,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(start = HomeRecentlyPlayedPillArtPadding, end = HomeRecentlyPlayedPillEndPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HomeRecentlyPlayedPillArtPadding)
        ) {
            SmartImage(
                model = item.song.albumArtUriString,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                shape = CircleShape,
                targetSize = rememberArtworkTargetSize(HomeRecentlyPlayedPillArtSize),
                modifier = Modifier.size(HomeRecentlyPlayedPillArtSize)
            )
            Column(
                // Not filled, so the pill is as wide as its names need, up to its limit.
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = titleLabel(item.song.title),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = titleColor
                )
                Text(
                    text = artistLabel(item.song.displayArtist),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = artistColor
                )
            }
        }
    }
}
