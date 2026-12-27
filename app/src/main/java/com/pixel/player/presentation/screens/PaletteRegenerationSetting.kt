package com.pixel.player.presentation.screens

import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.components.rememberSheetCloser
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Makes the saved colors of covers again, of all of them or of one picked song. Nearly every
 * local song has a cover of its own, so the list is as long as the library: the row only counts
 * the covers, and the songs are read for as long as the sheet or a run over all of them needs them.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun PaletteRegenerationSetting(
    playerViewModel: PlayerViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val coverCount by remember(playerViewModel) { playerViewModel.paletteCoverCount }
        .collectAsStateWithLifecycle(initialValue = null)
    var showSongSheet by remember { mutableStateOf(false) }
    var isSongRunning by remember { mutableStateOf(false) }
    var showAllDialog by remember { mutableStateOf(false) }
    var allSongsJob by remember { mutableStateOf<Job?>(null) }
    val isAllRunning = allSongsJob != null
    var completedCount by remember { mutableIntStateOf(0) }
    var totalCount by remember { mutableIntStateOf(0) }

    ActionSettingsItem(
        title = stringResource(R.string.setcat_force_palette_title),
        subtitle = if (coverCount == 0) {
            stringResource(R.string.setcat_force_palette_empty)
        } else {
            stringResource(R.string.setcat_force_palette_subtitle)
        },
        icon = { Icon(Icons.Outlined.Style, null, tint = MaterialTheme.colorScheme.secondary) },
        primaryActionLabel = if (isAllRunning) {
            stringResource(R.string.setcat_regenerating)
        } else {
            stringResource(R.string.setcat_regenerate_all)
        },
        onPrimaryAction = { showAllDialog = true },
        secondaryActionLabel = stringResource(R.string.setcat_choose_song),
        onSecondaryAction = { showSongSheet = true },
        enabled = (coverCount ?: 0) > 0 && !isSongRunning && !isAllRunning,
        modifier = modifier
    )

    if (showSongSheet) {
        PaletteSongSheet(
            playerViewModel = playerViewModel,
            isRunning = isSongRunning,
            canClose = { !isSongRunning },
            onDismiss = { showSongSheet = false },
            onSongClick = { song, closeSheet ->
                if (!isSongRunning) {
                    isSongRunning = true
                    coroutineScope.launch {
                        val success = playerViewModel.forceRegenerateAlbumPaletteForSong(song)
                        isSongRunning = false
                        if (success) closeSheet()
                        val message = if (success) {
                            R.string.dialog_palette_regenerated
                        } else {
                            R.string.dialog_palette_regenerate_failed
                        }
                        Toast.makeText(context, context.getString(message, song.title), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    if (showAllDialog) {
        RegenerateAllPalettesDialog(
            coverCount = if (isAllRunning) totalCount else coverCount ?: 0,
            completedCount = completedCount,
            isRunning = isAllRunning,
            // Covers made so far keep their new colors.
            onDismiss = {
                allSongsJob?.cancel()
                allSongsJob = null
                showAllDialog = false
            },
            onConfirm = {
                completedCount = 0
                totalCount = coverCount ?: 0
                allSongsJob = coroutineScope.launch(start = CoroutineStart.LAZY) {
                    val songs = playerViewModel.paletteRegenerationTargets()
                    totalCount = songs.size
                    val successCount = songs.count { song ->
                        ensureActive()
                        playerViewModel.forceRegenerateAlbumPaletteForSong(song).also { completedCount++ }
                    }
                    ensureActive()
                    allSongsJob = null
                    showAllDialog = false
                    val message = if (successCount == songs.size) {
                        context.getString(R.string.toast_regenerated_palettes_all, successCount)
                    } else {
                        context.getString(R.string.toast_regenerated_palettes_partial, successCount, songs.size)
                    }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }.also { it.start() }
            }
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RegenerateAllPalettesDialog(
    coverCount: Int,
    completedCount: Int,
    isRunning: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AppAlertDialog(
        icon = {
            Icon(
                Icons.Outlined.Style,
                null,
                tint = if (isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
            )
        },
        title = {
            Text(
                if (isRunning) {
                    stringResource(R.string.dialog_regenerating_palettes_title)
                } else {
                    stringResource(R.string.dialog_regenerate_palettes_title)
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (isRunning) {
                        stringResource(R.string.dialog_regenerate_palettes_progress_body, coverCount)
                    } else {
                        stringResource(R.string.dialog_regenerate_palettes_confirm_body, coverCount)
                    }
                )

                if (isRunning) {
                    LinearWavyProgressIndicator(
                        progress = { if (coverCount > 0) completedCount.toFloat() / coverCount else 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )

                    Text(
                        text = stringResource(R.string.dialog_palette_progress_format, completedCount, coverCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        // A stray tap outside must not stop a long run; Back and the button do.
        properties = DialogProperties(dismissOnClickOutside = !isRunning),
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !isRunning) {
                Text(
                    text = if (isRunning) {
                        stringResource(R.string.working_ellipsis)
                    } else {
                        stringResource(R.string.dialog_regenerate)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaletteSongSheet(
    playerViewModel: PlayerViewModel,
    isRunning: Boolean,
    canClose: () -> Boolean,
    onDismiss: () -> Unit,
    onSongClick: (song: Song, closeSheet: () -> Unit) -> Unit
) {
    // Stays open during a run, whose progress and result it shows.
    val sheetState = rememberModalSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || canClose() }
    )
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)
    val songs by produceState<ImmutableList<Song>?>(null, playerViewModel) {
        value = playerViewModel.paletteRegenerationTargets().toImmutableList()
    }
    var searchQuery by remember { mutableStateOf("") }
    val shownSongs = remember(songs, searchQuery) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            songs
        } else {
            songs?.filter { song ->
                song.title.contains(query, ignoreCase = true) ||
                    song.displayArtist.contains(query, ignoreCase = true) ||
                    song.album.contains(query, ignoreCase = true)
            }?.toImmutableList()
        }
    }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        PaletteSongSheetContent(
            songs = shownSongs,
            isRunning = isRunning,
            searchQuery = searchQuery,
            onSearchQueryChange = { searchQuery = it },
            onSongClick = { song -> onSongClick(song) { sheetCloser.close() } }
        )
    }
}

/** @param songs null while they are being read. */
@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PaletteSongSheetContent(
    songs: ImmutableList<Song>?,
    isRunning: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSongClick: (Song) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 600.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Scrolls with the songs: in a short window it would leave no room for them.
        item(key = "header", contentType = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.palette_force_regenerate_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.palette_force_regenerate_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !isRunning,
                    placeholder = { Text(stringResource(R.string.search_songs_by_title_artist_album)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                enabled = !isRunning
                            ) {
                                Icon(Icons.Outlined.ClearAll, contentDescription = stringResource(R.string.cd_clear_search))
                            }
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
                if (isRunning) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LoadingIndicator(modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.palette_regenerating_progress),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        when {
            songs == null -> item(key = "loading", contentType = "loading") {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
            }
            songs.isEmpty() -> item(key = "empty", contentType = "empty") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.search_no_songs_match),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            else -> items(songs, key = { it.id }, contentType = { "song_item" }) { song ->
                PaletteSongRow(song = song, enabled = !isRunning, onClick = { onSongClick(song) })
            }
        }
    }
}

@Composable
private fun PaletteSongRow(song: Song, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = titleLabel(song.title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = artistLabel(song.displayArtist),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (song.album.isNotBlank()) {
                Text(
                    text = albumLabel(song.album),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
