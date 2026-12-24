package com.pixel.player.presentation.components

import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.pixel.player.presentation.components.CoverArtCropperDialog
import com.pixel.player.presentation.components.CoverArtCropResult
import com.pixel.player.presentation.utils.rememberAcrossRecreation
import com.pixel.player.presentation.utils.rememberPickerLauncher
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.media.CoverArtUpdate
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.withEditableTags
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.appCornerShape
import androidx.compose.ui.graphics.ImageBitmap
import android.net.Uri
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * Data class representing a field that can have mixed values across multiple songs
 */
private data class MixedValueField<T>(
    val value: T?,
    val isMixed: Boolean,
    val isModified: Boolean = false
)

private fun <T> List<T?>.toMixedValueField(): MixedValueField<T> {
    val distinct = this.distinct()
    return when {
        distinct.isEmpty() -> MixedValueField(null, false)
        distinct.size == 1 -> MixedValueField(distinct.first(), false)
        else -> MixedValueField(null, true)
    }
}

/** Everything typed or chosen in the bulk tag editor. A field left alone is null. */
@Stable
private class BulkEditDraft {
    var artist by mutableStateOf<String?>(null)
    var album by mutableStateOf<String?>(null)
    var albumArtist by mutableStateOf<String?>(null)
    var composer by mutableStateOf<String?>(null)
    var genre by mutableStateOf<String?>(null)
    var replayGainTrackGainDb by mutableStateOf<String?>(null)
    var replayGainAlbumGainDb by mutableStateOf<String?>(null)
    var coverArtUpdate by mutableStateOf<CoverArtUpdate?>(null)
    var coverArtPreview by mutableStateOf<ImageBitmap?>(null)
    var isCoverArtDeleted by mutableStateOf(false)

    /** The picked image, while it is being cropped. */
    var pendingCoverArtUri by mutableStateOf<Uri?>(null)
}

/** Compose it whether or not it is [visible], so that closing it can play its animation. */
@Composable
fun EditMultipleSongsSheet(
    visible: Boolean,
    songs: ImmutableList<Song>,
    onDismiss: () -> Unit,
    onSave: (selectedSongs: ImmutableList<Song>, changes: SongTagChanges) -> Unit
) {
    // Saving clears the selection, and with it [songs], before the editor has left the screen.
    val editedSongs = rememberLastShown(songs.takeIf { visible }) ?: return

    MetadataEditorDialog(visible, onDismiss) {
        val appStorage = LocalContext.current.dataDir
        val editableSongs = remember(editedSongs) { editedSongs.withEditableTags(appStorage).toImmutableList() }
        EditMultipleSongsContent(
            songs = editableSongs,
            skippedCount = editedSongs.size - editableSongs.size,
            onDismiss = onDismiss,
            onSave = onSave
        )
    }
}

@Composable
private fun EditMultipleSongsContent(
    songs: ImmutableList<Song>,
    skippedCount: Int,
    onDismiss: () -> Unit,
    onSave: (selectedSongs: ImmutableList<Song>, changes: SongTagChanges) -> Unit,
) {
    val artistField = remember(songs) { songs.map { it.displayArtist }.toMixedValueField() }
    val albumField = remember(songs) { songs.map { it.album }.toMixedValueField() }
    val albumArtistField = remember(songs) { songs.map { it.albumArtist }.toMixedValueField() }
    val genreField = remember(songs) { songs.map { it.genre }.toMixedValueField() }
    // Every song has an address of its own for the cover it shares with the rest of its album.
    val albumCovers = remember(songs) {
        songs.filterNot { it.albumArtUriString.isNullOrBlank() }.distinctBy { it.albumId }
            .mapNotNull { it.albumArtUriString }.toImmutableList()
    }

    val draft = rememberAcrossRecreation("bulk_edit_draft") { BulkEditDraft() }
    var artist by draft::artist
    var album by draft::album
    var albumArtist by draft::albumArtist
    var composer by draft::composer
    var genre by draft::genre
    var replayGainTrackGainDb by draft::replayGainTrackGainDb
    var replayGainAlbumGainDb by draft::replayGainAlbumGainDb
    var coverArtUpdate by draft::coverArtUpdate
    var coverArtPreview by draft::coverArtPreview
    var isCoverArtDeleted by draft::isCoverArtDeleted
    var pendingCoverArtUri by draft::pendingCoverArtUri

    val pickCoverArtLauncher = rememberPickerLauncher(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) pendingCoverArtUri = uri
    }

    val changes = SongTagChanges(
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        composer = composer,
        genre = genre,
        replayGainTrackGainDb = replayGainTrackGainDb,
        replayGainAlbumGainDb = replayGainAlbumGainDb,
        coverArt = coverArtUpdate
    )

    val textFieldColors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
    )

    val textFieldShape = appCornerShape(10.dp)

    pendingCoverArtUri?.let { uri ->
        CoverArtCropperDialog(
            sourceUri = uri,
            onDismiss = { pendingCoverArtUri = null },
            onConfirm = { result ->
                coverArtPreview = result.preview
                coverArtUpdate = result.update
                isCoverArtDeleted = false
                pendingCoverArtUri = null
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        modifier = Modifier.padding(start = 10.dp),
                        text = pluralStringResource(R.plurals.bulk_tag_edit_title, songs.size, songs.size),
                        fontFamily = RoundedSans,
                        style = MaterialTheme.typography.displaySmall,
                        autoSize = EditorTitleAutoSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.statusBars
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                )
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = 8.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 2.dp,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.batch_edit_info_message),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                if (skippedCount > 0) {
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.songs_left_out_of_edit,
                                            skippedCount,
                                            skippedCount
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    BatchCoverArtEditorCard(
                        modifier = Modifier.fillMaxWidth(),
                        songsCount = songs.size,
                        albumCovers = albumCovers,
                        preview = coverArtPreview,
                        isDeleted = isCoverArtDeleted,
                        onPickNewArt = {
                            pickCoverArtLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onDelete = {
                            coverArtPreview = null
                            isCoverArtDeleted = true
                            coverArtUpdate = CoverArtUpdate(isDeletion = true)
                        },
                        onReset = {
                            coverArtPreview = null
                            coverArtUpdate = null
                            isCoverArtDeleted = false
                        }
                    )
                }

                item {
                    BatchEditField(
                        value = artist ?: "",
                        onValueChange = { artist = it.ifBlank { null } },
                        label = stringResource(R.string.song_field_artist),
                        placeholder = if (artistField.isMixed)
                            stringResource(R.string.batch_edit_mixed_values)
                        else
                            artistField.value ?: "",
                        icon = Icons.Rounded.Person,
                        tint = MaterialTheme.colorScheme.primary,
                        textFieldColors = textFieldColors,
                        textFieldShape = textFieldShape
                    )
                }

                item {
                    BatchEditField(
                        value = album ?: "",
                        onValueChange = { album = it.ifBlank { null } },
                        label = stringResource(R.string.song_field_album),
                        placeholder = if (albumField.isMixed)
                            stringResource(R.string.batch_edit_mixed_values)
                        else
                            albumField.value ?: "",
                        icon = Icons.Rounded.Album,
                        tint = MaterialTheme.colorScheme.tertiary,
                        textFieldColors = textFieldColors,
                        textFieldShape = textFieldShape
                    )
                }

                item {
                    BatchEditField(
                        value = albumArtist ?: "",
                        onValueChange = { albumArtist = it.ifBlank { null } },
                        label = stringResource(R.string.song_field_album_artist),
                        placeholder = if (albumArtistField.isMixed)
                            stringResource(R.string.batch_edit_mixed_values)
                        else
                            albumArtistField.value ?: "",
                        icon = Icons.Rounded.Person,
                        tint = MaterialTheme.colorScheme.secondary,
                        textFieldColors = textFieldColors,
                        textFieldShape = textFieldShape
                    )
                }

                item {
                    BatchEditField(
                        value = genre ?: "",
                        onValueChange = { genre = it.ifBlank { null } },
                        label = stringResource(R.string.song_field_genre),
                        placeholder = if (genreField.isMixed)
                            stringResource(R.string.batch_edit_mixed_values)
                        else
                            genreField.value ?: "",
                        icon = Icons.Rounded.Category,
                        tint = MaterialTheme.colorScheme.secondary,
                        textFieldColors = textFieldColors,
                        textFieldShape = textFieldShape
                    )
                }

                item {
                    BatchEditField(
                        value = composer ?: "",
                        onValueChange = { composer = it.ifBlank { null } },
                        label = stringResource(R.string.song_field_composer),
                        placeholder = stringResource(R.string.batch_edit_optional),
                        icon = Icons.Rounded.MusicNote,
                        tint = MaterialTheme.colorScheme.tertiary,
                        textFieldColors = textFieldColors,
                        textFieldShape = textFieldShape
                    )
                }

                item {
                    BatchEditField(
                        value = replayGainTrackGainDb ?: "",
                        onValueChange = { replayGainTrackGainDb = it.ifBlank { null } },
                        label = stringResource(R.string.song_field_replaygain_track_db),
                        placeholder = stringResource(R.string.batch_edit_optional),
                        icon = Icons.Rounded.RepeatOne,
                        tint = MaterialTheme.colorScheme.primary,
                        textFieldColors = textFieldColors,
                        textFieldShape = textFieldShape
                    )
                }

                item {
                    BatchEditField(
                        value = replayGainAlbumGainDb ?: "",
                        onValueChange = { replayGainAlbumGainDb = it.ifBlank { null } },
                        label = stringResource(R.string.song_field_replaygain_album_db),
                        placeholder = stringResource(R.string.batch_edit_optional),
                        icon = Icons.Rounded.Repeat,
                        tint = MaterialTheme.colorScheme.tertiary,
                        textFieldColors = textFieldColors,
                        textFieldShape = textFieldShape
                    )
                }
            }

            HorizontalFloatingToolbar(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp, bottom = 24.dp),
                expandedShadowElevation = 0.dp,
                colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                    toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                expanded = true,
                scrollBehavior = FloatingToolbarDefaults.exitAlwaysScrollBehavior(
                    exitDirection = FloatingToolbarExitDirection.Bottom
                ),
                content = {
                    FilledTonalButton(
                        onClick = onDismiss,
                        modifier = Modifier.height(48.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onSave(songs, changes) },
                        enabled = !changes.isEmpty,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            )
        }
    }
}

@Composable
private fun BatchEditField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    textFieldColors: TextFieldColors,
    textFieldShape: androidx.compose.ui.graphics.Shape
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            modifier = Modifier.padding(start = 4.dp),
            text = label,
            color = tint,
            style = MaterialTheme.typography.labelLarge
        )
        OutlinedTextField(
            value = value,
            shape = textFieldShape,
            colors = textFieldColors,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder) },
            leadingIcon = { Icon(icon, tint = tint, contentDescription = label) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
    }
}

@Composable
private fun BatchCoverArtEditorCard(
    modifier: Modifier = Modifier,
    songsCount: Int,
    albumCovers: ImmutableList<String>,
    preview: ImageBitmap?,
    isDeleted: Boolean,
    onPickNewArt: () -> Unit,
    onDelete: () -> Unit,
    onReset: () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = appCornerShape(12.dp),
        tonalElevation = 6.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.batch_edit_cover_art_heading),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val cropSize = minOf(maxWidth, 220.dp)
                Box(
                    modifier = Modifier
                        .size(cropSize)
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isDeleted -> {
                            Icon(
                                painter = painterResource(id = R.drawable.rounded_music_note_24),
                                contentDescription = null,
                                modifier = Modifier.size(72.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        preview != null -> {
                            Image(
                                bitmap = preview,
                                contentDescription = stringResource(R.string.cd_cover_art_preview),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }

                        albumCovers.size <= 1 -> {
                            SmartImage(
                                model = albumCovers.firstOrNull(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                targetSize = coil.size.Size(512, 512),
                                placeholderResId = R.drawable.rounded_music_note_24,
                                errorResId = R.drawable.rounded_music_note_24
                            )
                        }

                        else -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(72.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(R.string.batch_edit_multiple_covers),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.25f),
                                    )
                                )
                            )
                    )
                }
            }

            Text(
                text = pluralStringResource(R.plurals.bulk_tag_edit_cover_hint, songsCount, songsCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
            ) {
                FilledTonalButton(onClick = onPickNewArt) {
                    Icon(Icons.Rounded.Image, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.batch_edit_set_cover_art),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    if (preview != null || isDeleted) {
                        TextButton(onClick = onReset) {
                            Icon(Icons.Rounded.Restore, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                stringResource(R.string.action_reset),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.batch_edit_remove_all_art),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
