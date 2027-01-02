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
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.size.Size
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongAction
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.model.actionsIn
import com.pixel.player.data.model.isInLibrary
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.sharedPlayerViewModel
import com.pixel.player.presentation.youtube.YouTubeSongOptionsViewModel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.flowOf

/**
 * Bottom sheet for batch operations on multiple selected songs.
 * Modeled after SongInfoBottomSheet but without the Info/Edit tabs.
 *
 * @param selectedSongs List of selected songs in selection order
 * @param favoriteSongIds Set of song IDs that are currently favorited
 * @param onDismiss Callback when sheet is dismissed
 * @param onPlayAll Play all selected songs
 * @param onAddToQueue Add all after the songs queued by hand before
 * @param onPlayNext Add all to play next
 * @param onPlayLast Add all to end of queue
 * @param onAddToPlaylist Open playlist picker for batch add
 * @param onToggleLikeAll Toggle like status - if all are liked, unlike all; otherwise like all
 * @param onShareAll Share all as ZIP file
 * @param onDownloadAll Download selected cloud songs for offline playback
 * @param onDeleteAll Delete all from device, after a confirmation that opens once the sheet is gone
 * @param onHideAll Hide the local songs from the library; the sheet has asked before
 * @param onLibraryChange Clear the selection, after songs of YouTube Music were saved or removed
 * @param homePin The album the songs were selected as, to pin it to Home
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
    onPlayLast: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleLikeAll: (shouldLike: Boolean) -> Unit,
    onShareAll: () -> Unit,
    onDownloadAll: () -> Unit,
    onDeleteAll: (activity: Activity) -> Unit,
    onHideAll: () -> Unit,
    onLibraryChange: () -> Unit,
    onBatchEdit: () -> Unit,
    onSelectBetween: (() -> Unit)? = null,
    homePin: HomePin? = null,
    playerViewModel: PlayerViewModel = sharedPlayerViewModel(),
    youTubeOptions: YouTubeSongOptionsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val youTubeSongs = remember(selectedSongs) {
        selectedSongs.filter { SongSource.of(it) == SongSource.YOUTUBE }.distinctBy { it.id }
    }
    val savedIds by remember(youTubeOptions, youTubeSongs.isEmpty()) {
        if (youTubeSongs.isEmpty()) flowOf(emptySet<String>()) else youTubeOptions.savedIds()
    }.collectAsStateWithLifecycle(
        initialValue = remember { youTubeSongs.filter { it.isInLibrary }.mapTo(HashSet()) { it.id } }
    )
    val (savedSongs, unsavedSongs) = remember(youTubeSongs, savedIds) {
        youTubeSongs.partition { it.id in savedIds }
    }
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    // Most actions clear the selection this sheet shows, so they wait until it is closed.
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)
    val cloudSongCount = remember(selectedSongs) {
        CloudOfflineRepository.downloadCandidates(selectedSongs).size
    }
    val canEdit = remember(selectedSongs) {
        selectedSongs.any { SongAction.EDIT_TAGS in it.actionsIn(context.dataDir) }
    }
    val hideableCount = remember(selectedSongs) {
        selectedSongs.count { SongAction.HIDE in it.actionsIn(context.dataDir) }
    }
    val canShare = remember(selectedSongs) {
        selectedSongs.any { SongAction.SHARE_FILE in it.actionsIn(context.dataDir) }
    }
    var asksToHide by remember { mutableStateOf(false) }
    val canDelete = remember(selectedSongs) {
        selectedSongs.any { SongAction.DELETE_FILE in it.actionsIn(context.dataDir) }
    }
    
    val allAreLiked by remember(selectedSongs, favoriteSongIds) {
        derivedStateOf {
            selectedSongs.isNotEmpty() && selectedSongs.all { favoriteSongIds.contains(it.id) }
        }
    }
    
    if (asksToHide) {
        HideSongsDialog(
            songCount = hideableCount,
            onConfirm = {
                asksToHide = false
                sheetCloser.close(onHideAll)
            },
            onDismiss = { asksToHide = false }
        )
    }

    AppModalBottomSheet(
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
                    val stackedCount = selectedSongs.take(3).size
                    val stackedWidth = if (stackedCount > 0) {
                        (stackedImageSize - stackedOverlap) * (stackedCount - 1) + stackedImageSize
                    } else 0.dp
                    
                    StackedAlbumArts(
                        songs = remember(selectedSongs) { selectedSongs.take(3).toImmutableList() },
                        modifier = Modifier
                            .height(74.dp)
                            .width(stackedWidth)
                    )
                    
                    Spacer(modifier = Modifier.width(10.dp))
                    
                    SelectionSheetTitle(
                        text = pluralStringResource(
                            R.plurals.presentation_batch_e_n_songs_selected,
                            selectedSongs.size,
                            selectedSongs.size
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    if (canEdit) {
                        Spacer(modifier = Modifier.width(10.dp))

                        FilledTonalIconButton(
                            onClick = { sheetCloser.close(onBatchEdit) },
                            shapes = IconButtonDefaults.shapes()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.cd_edit_song_metadata)
                            )
                        }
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
                            onPlay = { sheetCloser.close(onPlayAll) },
                            playDescription = null,
                            playLabel = stringResource(R.string.action_play_all)
                        ) {
                            SheetFavoriteButton(
                                isFavorite = allAreLiked,
                                icon = if (allAreLiked) Icons.Rounded.HeartBroken else Icons.Rounded.FavoriteBorder,
                                contentDescription = stringResource(
                                    if (allAreLiked) R.string.cd_unlike_all else R.string.cd_like_all
                                ),
                                onToggle = { sheetCloser.close { onToggleLikeAll(!allAreLiked) } }
                            )
                            if (canShare) {
                                SheetShareButton(
                                    onClick = { sheetCloser.close(onShareAll) },
                                    contentDescription = stringResource(R.string.cd_share_all_as_zip)
                                )
                            }
                        }
                    }

                    item(key = "queue", contentType = "queue") {
                        QueueActionButtons(
                            onPlayNext = { sheetCloser.close(onPlayNext) },
                            onAddToQueue = { sheetCloser.close(onAddToQueue) },
                            onPlayLast = { sheetCloser.close(onPlayLast) },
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
                                    onClick = { sheetCloser.close(onSelectBetween) }
                                )
                            }
                            SegmentedActionItem(
                                label = stringResource(R.string.cd_add_to_playlist),
                                icon = rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistAdd),
                                onClick = { sheetCloser.close(onAddToPlaylist) }
                            )
                            if (unsavedSongs.isNotEmpty()) {
                                SegmentedActionItem(
                                    label = stringResource(R.string.youtube_save_to_library),
                                    icon = rememberVectorPainter(Icons.Rounded.LibraryAdd),
                                    onClick = {
                                        sheetCloser.close {
                                            youTubeOptions.save(unsavedSongs)
                                            playerViewModel.sendToast(context.getString(R.string.youtube_saved_toast))
                                            onLibraryChange()
                                        }
                                    }
                                )
                            }
                            if (savedSongs.isNotEmpty()) {
                                SegmentedActionItem(
                                    label = stringResource(R.string.youtube_remove_from_library),
                                    icon = rememberVectorPainter(Icons.Rounded.LibraryAddCheck),
                                    onClick = {
                                        sheetCloser.close {
                                            youTubeOptions.remove(savedSongs)
                                            playerViewModel.sendToast(context.getString(R.string.youtube_removed_toast))
                                            onLibraryChange()
                                        }
                                    }
                                )
                            }
                            if (homePin != null) HomePinActionItem(homePin)
                            if (cloudSongCount > 0) {
                                SegmentedActionItem(
                                    label = stringResource(R.string.cloud_download_selected_count, cloudSongCount),
                                    icon = rememberVectorPainter(Icons.Rounded.CloudDownload),
                                    onClick = { sheetCloser.close(onDownloadAll) }
                                )
                            }
                            if (hideableCount > 0) {
                                SegmentedActionItem(
                                    label = stringResource(R.string.song_hide_from_library),
                                    icon = rememberVectorPainter(Icons.Rounded.VisibilityOff),
                                    onClick = { asksToHide = true }
                                )
                            }
                        }
                    }

                    if (canDelete) {
                        item(key = "delete", contentType = "actions") {
                            SegmentedActionGroup {
                                SegmentedActionItem(
                                    label = stringResource(R.string.action_delete_all),
                                    icon = rememberVectorPainter(Icons.Rounded.DeleteForever),
                                    onClick = {
                                        (context as? Activity)?.let { activity ->
                                            sheetCloser.close { onDeleteAll(activity) }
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
