package com.pixel.player.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.subcomps.SelectionActionRow
import com.pixel.player.presentation.selection.DetailSongSelection
import com.pixel.player.presentation.utils.rememberAcrossRecreation
import com.pixel.player.presentation.viewmodel.CloudDownloadsViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

internal val DetailSongSelectionControlsHeight = 68.dp

@Composable
internal fun <K> DetailSongSelectionControls(
    selection: DetailSongSelection<K>,
    visibleSongs: () -> Map<K, Song>,
    favoriteSongIds: Set<String>,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    cloudDownloadsViewModel: CloudDownloadsViewModel = hiltViewModel()
) {
    var showOptions by remember(selection) { mutableStateOf(false) }
    // Null while the bulk tag editor is closed.
    var songsToEdit by rememberAcrossRecreation("bulk_edit_songs") { mutableStateOf<ImmutableList<Song>?>(null) }
    var playlistSheetSongs by remember(selection) { mutableStateOf<ImmutableList<Song>?>(null) }
    val isActive = selection.isActive
    CloudDownloadToasts(cloudDownloadsViewModel)

    LaunchedEffect(isActive) {
        if (!isActive) {
            showOptions = false
            songsToEdit = null
        }
    }

    AnimatedVisibility(
        visible = isActive,
        modifier = modifier,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 })
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = 8.dp
            ) {
                SelectionActionRow(
                    selectedCount = selection.keys.size,
                    // The bar can still be tapped while it slides out.
                    onSelectAll = { if (selection.isActive) selection.selectAll(visibleSongs().keys) },
                    onDeselect = selection::clear,
                    onOptionsClick = { if (selection.isActive) showOptions = true },
                    modifier = Modifier.padding(8.dp)
                )
            }
        }
    }

    if (isActive) {
        val rows = visibleSongs()
        LaunchedEffect(rows) {
            selection.keepVisible(rows.keys)
        }

        if (showOptions) {
            val keys = selection.keys
            val songs = remember(keys, rows) { selection.songsIn(rows) }
            val uniqueSongs = remember(songs) { songs.distinctBy(Song::id).toImmutableList() }
            if (songs.isNotEmpty()) {
                val range = remember(keys, rows) { selection.rangeIn(rows.keys.toList()) }
                MultiSelectionBottomSheet(
                    selectedSongs = songs,
                    favoriteSongIds = favoriteSongIds,
                    onDismiss = { showOptions = false },
                    onPlayAll = { playerViewModel.playSelectedSongs(songs, selection.completionCallback()) },
                    onAddToQueue = { playerViewModel.addSelectedToQueue(songs, selection.completionCallback()) },
                    onPlayNext = { playerViewModel.addSelectedAsNext(songs, selection.completionCallback()) },
                    onPlayLast = { playerViewModel.addSelectedLast(songs, selection.completionCallback()) },
                    onAddToPlaylist = {
                        playlistSheetSongs = songs
                        selection.clear()
                    },
                    onToggleLikeAll = { shouldLike ->
                        val onFinished = selection.completionCallback()
                        if (shouldLike) {
                            playerViewModel.likeSelectedSongs(uniqueSongs, onFinished)
                        } else {
                            playerViewModel.unlikeSelectedSongs(uniqueSongs, onFinished)
                        }
                    },
                    onShareAll = { playerViewModel.shareSelectedAsZip(uniqueSongs, selection.completionCallback()) },
                    onDownloadAll = {
                        cloudDownloadsViewModel.downloadSelected(uniqueSongs)
                        selection.clear()
                    },
                    onDeleteAll = { activity ->
                        playerViewModel.deleteSelectedFromDevice(activity, uniqueSongs, selection.completionCallback())
                    },
                    onHideAll = { playerViewModel.hideSongs(uniqueSongs, selection.completionCallback()) },
                    onLibraryChange = selection::clear,
                    onBatchEdit = { songsToEdit = uniqueSongs },
                    onSelectBetween = range?.let { { selection.selectAll(it) } }
                )
            }
        }
    }

    EditMultipleSongsSheet(
        visible = songsToEdit != null,
        songs = songsToEdit ?: persistentListOf(),
        onDismiss = { songsToEdit = null },
        onSave = { selectedSongs, changes ->
            playerViewModel.saveBatchMetadata(selectedSongs, changes, selection.completionCallback())
        }
    )

    playlistSheetSongs?.let { songs ->
        val playlistUiState by playlistViewModel.uiState.collectAsStateWithLifecycle()
        PlaylistBottomSheet(
            playlistUiState = playlistUiState,
            songs = songs,
            onDismiss = { playlistSheetSongs = null },
            bottomBarHeight = bottomBarHeight,
            playerViewModel = playerViewModel
        )
    }
}
