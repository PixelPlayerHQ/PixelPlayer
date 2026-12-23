package com.pixel.player.presentation.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.pixel.player.R
import com.pixel.player.data.model.Genre
import com.pixel.player.ui.theme.GenreThemeUtils
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenreMultiSelectionOptionSheet(
    selectedGenres: ImmutableList<Genre>,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StackedGenrePreviews(
                    genres = remember(selectedGenres) { selectedGenres.take(4).toImmutableList() }
                )

                Spacer(modifier = Modifier.width(10.dp))

                SheetTitle(
                    text = stringResource(R.string.audio_bookmarks_selected_count, selectedGenres.size),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues()
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.multi_selection_genres_queue_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            SheetPlayButton(
                onClick = {
                    onPlay()
                    onDismiss()
                },
                contentDescription = stringResource(R.string.cd_play_all),
                label = stringResource(R.string.play_playback),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            QueueActionPair(
                onPlayNext = {
                    onPlayNext()
                    onDismiss()
                },
                onAddToQueue = {
                    onAddToQueue()
                    onDismiss()
                },
                playNextDescription = stringResource(R.string.cd_play_next_in_queue),
                addToQueueDescription = stringResource(R.string.cd_add_all_to_queue)
            )

            Spacer(modifier = Modifier.height(12.dp))

            SegmentedActionGroup {
                SegmentedActionItem(
                    label = stringResource(R.string.cd_add_to_playlist),
                    icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistAdd),
                    onClick = {
                        onAddToPlaylist()
                        onDismiss()
                    }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun StackedGenrePreviews(
    genres: ImmutableList<Genre>,
    modifier: Modifier = Modifier
) {
    val imageSize = 64.dp
    val overlap = 30.dp
    val borderWidth = 3.dp
    val borderColor = MaterialTheme.colorScheme.surfaceContainerLow
    val isDark = LocalPixelPlayerDarkTheme.current

    val numGenres = genres.size
    val totalWidth = if (numGenres == 0) 0.dp else imageSize + (imageSize - overlap) * (numGenres - 1)

    Box(
        modifier = modifier.width(totalWidth),
        contentAlignment = Alignment.CenterStart
    ) {
        genres.forEachIndexed { index, genre ->
            val offsetX = index * (imageSize.value - overlap.value)
            val themeColor = remember(genre, isDark) {
                GenreThemeUtils.getGenreThemeColor(
                    genre = genre,
                    isDark = isDark,
                    fallbackGenreId = genre.id
                )
            }
            Box(
                modifier = Modifier
                    .offset { IntOffset(offsetX.dp.roundToPx(), 0) }
                    .zIndex((numGenres - index).toFloat())
                    .size(imageSize)
                    .background(borderColor, CircleShape)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(borderWidth)
                        .clip(CircleShape)
                        .background(themeColor.container),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Album,
                        contentDescription = null,
                        tint = themeColor.onContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}
