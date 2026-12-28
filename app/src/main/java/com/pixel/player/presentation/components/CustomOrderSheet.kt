package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import timber.log.Timber
import kotlin.coroutines.cancellation.CancellationException

private val SongCoverShape = RoundedCornerShape(8.dp)

/** Lets the user drag the playlists into place, while they are shown in [SortOption.PlaylistCustomOrder]. */
@Composable
internal fun PlaylistsCustomOrderSheet(
    playlistViewModel: PlaylistViewModel,
    playerViewModel: PlayerViewModel,
    onDismiss: () -> Unit
) {
    // Read once: a sync that ends meanwhile must not undo what was dragged.
    val shown = remember(playlistViewModel) { playlistViewModel.uiState.value }
    val playlistsById = remember(shown) { shown.playlists.associateBy { it.id } }

    CustomOrderSheet(
        keys = remember(shown) { shown.playlists.map { it.id }.toImmutableList() },
        label = { id -> playlistsById[id]?.name.orEmpty() },
        supportingText = { null },
        leading = { id ->
            val playlist = playlistsById.getValue(id)
            PlaylistCover(
                playlist = playlist,
                playlistSongs = playlistCoverSongs(shown.previewOf(playlist), playerViewModel),
                size = 44.dp
            )
        },
        onSave = playlistViewModel::reorderPlaylists,
        onDismiss = onDismiss
    )
}

/** Lets the user drag the liked songs into place. */
@Composable
internal fun LikedSongsCustomOrderSheet(playerViewModel: PlayerViewModel, onDismiss: () -> Unit) {
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(playerViewModel) {
        songs = try {
            playerViewModel.getFavoriteSongsInCustomOrder()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Timber.e(e, "Failed to load the liked songs to reorder")
            onDismiss()
            null
        }
    }
    val songsById = remember(songs) { songs?.associateBy { it.id }.orEmpty() }

    CustomOrderSheet(
        keys = remember(songs) { songs?.map { it.id }?.toImmutableList() },
        label = { id -> songsById[id]?.title.orEmpty() },
        supportingText = { id -> songsById[id]?.displayArtist },
        leading = { id ->
            SmartImage(
                model = songsById[id]?.albumArtUriString,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                shape = SongCoverShape,
                targetSize = SmartImageCompactListTargetSize
            )
        },
        onSave = playerViewModel::reorderFavoriteSongs,
        onDismiss = onDismiss
    )
}

/**
 * Lets the user drag the items named by [keys], null while they load, into place. The new order
 * goes to [onSave] when the user confirms it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CustomOrderSheet(
    keys: ImmutableList<String>?,
    label: (key: String) -> String,
    supportingText: (key: String) -> String?,
    leading: @Composable (key: String) -> Unit,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var orderedKeys by remember(keys) { mutableStateOf(keys) }
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)
    val listState = rememberLazyListState()
    val reorderState = rememberKeyReorderState(
        listState = listState,
        keys = { orderedKeys.orEmpty() },
        onReorder = { orderedKeys = it.toImmutableList() }
    )

    AppModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Scaffold(
            topBar = {
                SheetTitle(
                    text = stringResource(R.string.custom_order_change),
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 8.dp)
                )
            },
            floatingActionButton = {
                val confirmed = orderedKeys
                if (confirmed != null) {
                    MediumExtendedFloatingActionButton(
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        onClick = {
                            onSave(confirmed)
                            sheetCloser.close()
                        },
                        icon = { Icon(Icons.Rounded.Check, contentDescription = null) },
                        text = { Text(stringResource(R.string.action_done)) }
                    )
                }
            },
            floatingActionButtonPosition = FabPosition.Center,
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) { paddingValues ->
            val rows = orderedKeys
            if (rows == null) {
                Box(Modifier.fillMaxSize().padding(paddingValues), contentAlignment = Alignment.Center) {
                    DelayedLoadingIndicator()
                }
                return@Scaffold
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(paddingValues).padding(horizontal = 16.dp),
                // Leaves room for the last row above the button.
                contentPadding = PaddingValues(bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedRowGap)
            ) {
                reorderableRows(
                    keys = rows,
                    label = label,
                    leading = leading,
                    reorderState = reorderState,
                    supportingText = supportingText
                ) { index, key ->
                    IconButton(
                        onClick = {
                            orderedKeys = (listOf(key) + (orderedKeys.orEmpty() - key)).toImmutableList()
                            // The list follows its first visible row. At the top the moved row must
                            // show instead, and further down the list must not follow the moved row.
                            val firstVisible = listState.firstVisibleItemIndex
                            if (firstVisible == 0) {
                                listState.requestScrollToItem(0)
                            } else if (index == firstVisible) {
                                listState.requestScrollToItem(firstVisible + 1)
                            }
                        },
                        shapes = IconButtonDefaults.shapes(),
                        enabled = index > 0
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = stringResource(R.string.custom_order_move_to_top, label(key))
                        )
                    }
                }
            }
        }
    }
}
