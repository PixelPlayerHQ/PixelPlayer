package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.isSmartPlaylist
import com.pixel.player.presentation.components.subcomps.LibraryActionRow
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.viewmodel.PlaylistUiState
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

private val SaveButtonHeight = 56.dp

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistBottomSheet(
    playlistUiState: PlaylistUiState,
    songs: ImmutableList<Song>,
    onDismiss: () -> Unit,
    bottomBarHeight: Dp,
    playerViewModel: PlayerViewModel,
    playlistViewModel: PlaylistViewModel = hiltViewModel()
) {
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)

    var searchQuery by remember { mutableStateOf("") }
    var isGridView by rememberSaveable { mutableStateOf(false) }
    val readOnlyServerPlaylistIds by playlistViewModel.readOnlyServerPlaylistIds.collectAsStateWithLifecycle()
    val editablePlaylists = remember(playlistUiState.playlists, readOnlyServerPlaylistIds) {
        playlistUiState.playlists
            .filterNot { it.isSmartPlaylist || it.id in readOnlyServerPlaylistIds }
            .toImmutableList()
    }
    val filteredPlaylists = remember(searchQuery, editablePlaylists) {
        if (searchQuery.isBlank()) editablePlaylists
        else editablePlaylists.filter { it.name.contains(searchQuery, true) }.toImmutableList()
    }
    val singleSong = songs.singleOrNull()
    val initialPlaylistIds = remember(editablePlaylists, singleSong?.id) {
        if (singleSong == null) emptySet()
        else buildSet {
            editablePlaylists.forEach { playlist ->
                if (singleSong.id in playlist.songIds) add(playlist.id)
            }
        }
    }
    val selectionEdits = rememberPlaylistPickerSelectionEdits(songs)
    val edits = selectionEdits.toMap()
    val selection = remember(initialPlaylistIds, edits, songs.size) {
        PlaylistPickerSelection(initialPlaylistIds, edits, songs.size)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        // The sheet fills the screen and cannot be dragged, so a close button replaces the handle.
        dragHandle = null,
        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val playlistCreatedToast = stringResource(R.string.playlist_created_songs_added_toast)
            val songsAddedToast = stringResource(R.string.playlist_songs_added_toast)
            val savedToast = stringResource(R.string.playlist_saved_toast)

            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SheetTitle(
                        text = if (songs.size > 1) {
                            stringResource(R.string.playlist_picker_add_songs_title, songs.size)
                        } else {
                            stringResource(R.string.playlist_picker_select_playlists)
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues()
                    )
                    IconButton(onClick = { sheetCloser.close() }, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.cd_close))
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                            unfocusedTrailingIconColor = Color.Transparent,
                            focusedSupportingTextColor = Color.Transparent,
                        ),
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.search_playlists_hint)) },
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        singleLine = true,
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    shapes = IconButtonDefaults.shapes()
                                ) {
                                    Icon(
                                        Icons.Filled.Clear,
                                        contentDescription = stringResource(R.string.cd_clear_search)
                                    )
                                }
                            }
                        }
                    )
                    val layoutDescription = stringResource(
                        if (isGridView) R.string.presentation_batch_d_view_grid
                        else R.string.presentation_batch_d_view_list
                    )
                    FilledTonalIconButton(
                        onClick = { isGridView = !isGridView },
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.semantics { stateDescription = layoutDescription }
                    ) {
                        Icon(
                            imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                            contentDescription = stringResource(R.string.cd_toggle_grid_list)
                        )
                    }
                }
                LibraryActionRow(
                    modifier = Modifier.padding(
                        top = 10.dp,
                        start = 10.dp,
                        end = 10.dp
                    ),
                    onMainActionClick = {
                        showCreatePlaylistDialog = true
                    },
                    iconRotation = { 0f },
                    showSortButton = false,
                    onSortClick = { },
                    isPlaylistTab = true,
                    isFoldersTab = false,
                    currentFolder = null,
                    folderRootPath = "",
                    folderRootLabel = stringResource(R.string.storage_internal),
                    onFolderClick = { },
                    onNavigateBack = { }
                )

                Spacer(modifier = Modifier.height(8.dp))

                PlaylistContainer(
                    playlistUiState = playlistUiState,
                    isRefreshing = false,
                    onRefresh = { },
                    bottomBarHeight = bottomBarHeight,
                    navController = null,
                    playerViewModel = playerViewModel,
                    isAddingToPlaylist = true,
                    filteredPlaylists = filteredPlaylists,
                    selectedPlaylistIds = selection.selectedPlaylistIds,
                    onPlaylistSelectionToggle = { playlist ->
                        val initiallySelected = playlist.id in initialPlaylistIds
                        val selected = !(selectionEdits[playlist.id] ?: initiallySelected)
                        if (selected == initiallySelected) {
                            selectionEdits.remove(playlist.id)
                        } else {
                            selectionEdits[playlist.id] = selected
                        }
                    },
                    isGridView = isGridView,
                    searchQuery = searchQuery
                )

                if (showCreatePlaylistDialog) {
                    CreatePlaylistDialogRedesigned(
                        onDismiss = { showCreatePlaylistDialog = false },
                        onCreate = { name ->
                            playlistViewModel.createPlaylist(
                                name,
                                songIds = songs.map { it.id },
                                notifyCreated = false,
                                onCreated = { playerViewModel.sendToast(playlistCreatedToast) }
                            )
                            showCreatePlaylistDialog = false
                            sheetCloser.close(playerViewModel.multiSelectionStateHolder::clearSelection)
                        }
                    )
                }
            }

            Button(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 18.dp, end = 8.dp)
                    .heightIn(min = SaveButtonHeight),
                shapes = ButtonDefaults.shapesFor(SaveButtonHeight),
                enabled = selection.canSave,
                onClick = {
                    if (singleSong != null) {
                        playlistViewModel.updatePlaylistsOfSong(
                            singleSong.id,
                            addTo = selection.selectedPlaylistIds - initialPlaylistIds,
                            removeFrom = initialPlaylistIds - selection.selectedPlaylistIds,
                            onSaved = { playerViewModel.sendToast(savedToast) }
                        )
                    } else {
                        playlistViewModel.addSongsToPlaylists(
                            songs.map { it.id },
                            selection.selectedPlaylistIds.toList(),
                            onSaved = { playerViewModel.sendToast(songsAddedToast) }
                        )
                    }
                    sheetCloser.close(playerViewModel.multiSelectionStateHolder::clearSelection)
                }
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (songs.size > 1) R.string.song_picker_action_add else R.string.action_save))
            }
        }
    }
}

@Composable
internal fun rememberPlaylistPickerSelectionEdits(
    songs: ImmutableList<Song>
): SnapshotStateMap<String, Boolean> {
    val songIds = remember(songs) {
        buildSet(songs.size) { songs.forEach { add(it.id) } }
    }
    return remember(songIds) { mutableStateMapOf() }
}

@androidx.compose.runtime.Immutable
internal class PlaylistPickerSelection(
    initialPlaylistIds: Set<String>,
    edits: Map<String, Boolean>,
    songCount: Int
) {
    val selectedPlaylistIds = buildSet {
        addAll(initialPlaylistIds)
        edits.forEach { (id, selected) ->
            if (selected) add(id) else remove(id)
        }
    }

    val canSave = when (songCount) {
        0 -> false
        1 -> selectedPlaylistIds != initialPlaylistIds
        else -> selectedPlaylistIds.isNotEmpty()
    }
}
