package com.pixel.player.presentation.components

import android.app.Activity
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.size.Size
import com.pixel.player.data.model.Song
import com.pixel.player.data.offline.CloudOfflineRepository

/**
 * Bottom sheet for batch operations on multiple selected songs.
 * Modeled after SongInfoBottomSheet but without the Info/Edit tabs.
 *
 * @param selectedSongs List of selected songs in selection order
 * @param favoriteSongIds Set of song IDs that are currently favorited
 * @param onDismiss Callback when sheet is dismissed
 * @param onPlayAll Play all selected songs
 * @param onAddToQueue Add all to end of queue
 * @param onPlayNext Add all to play next
 * @param onAddToPlaylist Open playlist picker for batch add
 * @param onToggleLikeAll Toggle like status - if all are liked, unlike all; otherwise like all
 * @param onShareAll Share all as ZIP file
 * @param onDownloadAll Download selected cloud songs for offline playback
 * @param onDeleteAll Delete all from device (with confirmation)
 */
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiSelectionBottomSheet(
    selectedSongs: ImmutableList<Song>,
    favoriteSongIds: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onPlayAll: () -> Unit,
    onAddToQueue: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleLikeAll: (shouldLike: Boolean) -> Unit,
    onShareAll: () -> Unit,
    onDownloadAll: () -> Unit,
    onDeleteAll: (activity: Activity, onResult: (Boolean) -> Unit) -> Unit,
    onBatchEdit: () -> Unit,
    onSelectBetween: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val cloudSongCount = remember(selectedSongs) {
        CloudOfflineRepository.downloadCandidates(selectedSongs).size
    }
    
    val allAreLiked by remember(selectedSongs, favoriteSongIds) {
        derivedStateOf {
            selectedSongs.isNotEmpty() && selectedSongs.all { favoriteSongIds.contains(it.id) }
        }
    }
    
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Box(
            modifier = Modifier
                .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec())
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val stackedImageSize = 66.dp
                    val stackedOverlap = 33.dp
                    val stackedCount = selectedSongs.take(4).size
                    val stackedWidth = if (stackedCount > 0) {
                        (stackedImageSize - stackedOverlap) * (stackedCount - 1) + stackedImageSize
                    } else 0.dp
                    
                    StackedAlbumArts(
                        songs = remember(selectedSongs) { selectedSongs.take(4).toImmutableList() },
                        modifier = Modifier
                            .height(74.dp)
                            .width(stackedWidth)
                    )
                    
                    Spacer(modifier = Modifier.width(10.dp))
                    
                    SheetTitle(
                        text = pluralStringResource(
                            R.plurals.presentation_batch_e_n_songs_selected,
                            selectedSongs.size,
                            selectedSongs.size
                        ),
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues()
                    )

                    Spacer(modifier = Modifier.width(10.dp))

                    FilledTonalIconButton(
                        onClick = onBatchEdit,
                        shapes = IconButtonDefaults.shapes()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.cd_edit_song_metadata)
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "hero", contentType = "hero") {
                        SongSheetHeroRow(
                            onPlay = {
                                onPlayAll()
                                onDismiss()
                            },
                            playDescription = null,
                            playLabel = stringResource(R.string.action_play_all),
                            isFavorite = allAreLiked,
                            favoriteIcon = if (allAreLiked) Icons.Rounded.HeartBroken else Icons.Rounded.FavoriteBorder,
                            favoriteDescription = stringResource(
                                if (allAreLiked) R.string.cd_unlike_all else R.string.cd_like_all
                            ),
                            onToggleFavorite = {
                                onToggleLikeAll(!allAreLiked)
                                onDismiss()
                            },
                            onShare = {
                                onShareAll()
                                onDismiss()
                            },
                            shareDescription = stringResource(R.string.cd_share_all_as_zip)
                        )
                    }

                    item(key = "queue", contentType = "queue") {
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
                    }

                    item(key = "manage", contentType = "actions") {
                        SegmentedActionGroup {
                            if (onSelectBetween != null) {
                                SegmentedActionItem(
                                    label = stringResource(R.string.selection_select_between),
                                    icon = painterResource(R.drawable.round_select_all_24),
                                    onClick = {
                                        onSelectBetween()
                                        onDismiss()
                                    }
                                )
                            }
                            SegmentedActionItem(
                                label = stringResource(R.string.cd_add_to_playlist),
                                icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistAdd),
                                onClick = {
                                    onAddToPlaylist()
                                    onDismiss()
                                }
                            )
                            if (cloudSongCount > 0) {
                                SegmentedActionItem(
                                    label = stringResource(R.string.cloud_download_selected_count, cloudSongCount),
                                    icon = rememberVectorPainter(Icons.Rounded.CloudDownload),
                                    onClick = {
                                        onDownloadAll()
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }

                    item(key = "delete", contentType = "actions") {
                        SegmentedActionGroup {
                            SegmentedActionItem(
                                label = stringResource(R.string.action_delete_all),
                                icon = rememberVectorPainter(Icons.Rounded.DeleteForever),
                                onClick = {
                                    val activity = (context as? Activity)
                                    if (activity != null) {
                                        onDeleteAll(activity) { success ->
                                            if (success) onDismiss()
                                        }
                                    }
                                },
                                contentColor = MaterialTheme.colorScheme.error,
                                iconTint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Displays stacked album art images with overlap effect for the bottom sheet header.
 * Uses CircleShape with a border matching the sheet background color.
 */
@Composable
private fun StackedAlbumArts(
    songs: ImmutableList<Song>,
    modifier: Modifier = Modifier
) {
    val imageSize = 66.dp
    val overlap = 33.dp
    val borderWidth = 3.dp
    val borderColor = MaterialTheme.colorScheme.surfaceContainerLow
    
    Box(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        songs.forEachIndexed { index, song ->
            val offsetX = index * (imageSize.value - overlap.value)
            
            Box(
                modifier = Modifier
                    .offset { IntOffset(offsetX.dp.roundToPx(), 0) }
                    .zIndex((songs.size - index).toFloat())
                    .size(imageSize)
                    .background(borderColor, CircleShape)
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(borderWidth)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    SmartImage(
                        model = song.albumArtUriString,
                        contentDescription = song.title,
                        shape = CircleShape,
                        targetSize = Size(168, 168),
                        modifier = Modifier.matchParentSize()
                    )
                }
            }
        }
    }
}
