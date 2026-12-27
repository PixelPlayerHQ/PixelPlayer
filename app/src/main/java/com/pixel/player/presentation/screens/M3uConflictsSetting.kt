package com.pixel.player.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.playlist.M3uConflictChoice
import com.pixel.player.data.playlist.M3uConflictReason
import com.pixel.player.data.playlist.M3uSyncConflict
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.ui.theme.SegmentedRowGap

/** Entries of a file that the dialog names; the count covers the rest. */
private const val MAX_NAMED_ENTRIES = 3

/**
 * Leads to the playlists the last M3U sync left alone, where the user picks what to keep of each.
 * Shows nothing without any.
 */
@Composable
internal fun M3uConflictsSetting(
    conflicts: List<M3uSyncConflict>,
    isSyncing: Boolean,
    onResolve: (M3uSyncConflict, M3uConflictChoice) -> Unit,
) {
    var isSheetOpen by rememberSaveable { mutableStateOf(false) }
    if (conflicts.isNotEmpty()) {
        SettingsItem(
            title = stringResource(R.string.m3u_conflicts_title),
            subtitle = stringResource(R.string.m3u_conflicts_subtitle),
            leadingIcon = {
                Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            },
            trailingIcon = {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            onClick = { isSheetOpen = true },
        )
    }
    if (isSheetOpen) {
        M3uConflictsSheet(conflicts, isSyncing, onResolve, onDismiss = { isSheetOpen = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun M3uConflictsSheet(
    conflicts: List<M3uSyncConflict>,
    isSyncing: Boolean,
    onResolve: (M3uSyncConflict, M3uConflictChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(conflicts.isEmpty()) {
        if (conflicts.isEmpty()) {
            sheetState.hide()
            onDismiss()
        }
    }
    AppModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        ) {
            SheetTitle(
                text = stringResource(R.string.m3u_conflicts_title),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(0.dp),
            )
            if (isSyncing) LoadingIndicator(modifier = Modifier.size(32.dp))
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedRowGap),
        ) {
            itemsIndexed(conflicts, key = { _, it -> it.key }, contentType = { _, _ -> "conflict" }) { index, conflict ->
                Surface(
                    onClick = { openKey = conflict.key },
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = getSegmentedItemShape(index, conflicts.size),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            conflict.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            reasonText(conflict),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    conflicts.firstOrNull { it.key == openKey }?.let { conflict ->
        M3uConflictDialog(
            conflict = conflict,
            onResolve = { choice ->
                openKey = null
                onResolve(conflict, choice)
            },
            onDismiss = { openKey = null },
        )
    }
}

/** Every choice replaces or removes something, so it takes a second tap. */
@Composable
private fun M3uConflictDialog(
    conflict: M3uSyncConflict,
    onResolve: (M3uConflictChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by rememberSaveable(conflict.key) { mutableStateOf<M3uConflictChoice?>(null) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(conflict.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(reasonText(conflict))
                if (conflict.missingSongIds.isNotEmpty()) {
                    if (conflict.reason != M3uConflictReason.MISSING_SONGS) Text(missingSongsText(conflict))
                    Text(stringResource(R.string.m3u_conflict_missing_hint))
                }
                if (conflict.unmatchedEntries.isNotEmpty()) {
                    if (conflict.reason != M3uConflictReason.UNMATCHED_ENTRIES) Text(unmatchedEntriesText(conflict))
                    conflict.unmatchedEntries.take(MAX_NAMED_ENTRIES).forEach { entry ->
                        Text(
                            entry.substringAfterLast('/').substringAfterLast('\\'),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                    }
                }
                Column(Modifier.selectableGroup()) {
                    conflict.choices.forEach { choice ->
                        ChoiceRow(conflict, choice, isSelected = choice == selected, onSelect = { selected = choice })
                    }
                }
            }
        },
        confirmButton = {
            if (conflict.choices.isNotEmpty()) {
                TextButton(
                    onClick = { selected?.let(onResolve) },
                    enabled = selected != null,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.confirm))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(if (conflict.choices.isEmpty()) R.string.ok else R.string.cancel))
            }
        },
    )
}

@Composable
private fun ChoiceRow(
    conflict: M3uSyncConflict,
    choice: M3uConflictChoice,
    isSelected: Boolean,
    onSelect: () -> Unit,
) {
    val isAboutMissingSongs = conflict.reason == M3uConflictReason.MISSING_SONGS
    val title = when (choice) {
        M3uConflictChoice.WRITE_FILE ->
            if (isAboutMissingSongs) R.string.m3u_choice_write_without else R.string.m3u_choice_write
        M3uConflictChoice.READ_FILE -> R.string.m3u_choice_read
        M3uConflictChoice.REMOVE_MISSING_SONGS -> R.string.m3u_choice_remove_songs
        M3uConflictChoice.DELETE_PLAYLIST -> R.string.m3u_choice_delete_playlist
        M3uConflictChoice.REMOVE_FILE -> R.string.m3u_choice_remove_file
    }
    val body = when (choice) {
        M3uConflictChoice.WRITE_FILE ->
            if (conflict.missingSongIds.isEmpty()) R.string.m3u_choice_write_body else R.string.m3u_choice_write_without_body
        M3uConflictChoice.READ_FILE ->
            if (conflict.unmatchedEntries.isEmpty()) R.string.m3u_choice_read_body else R.string.m3u_choice_read_matched_body
        M3uConflictChoice.REMOVE_MISSING_SONGS -> R.string.m3u_choice_remove_songs_body
        M3uConflictChoice.DELETE_PLAYLIST -> R.string.m3u_choice_delete_playlist_body
        M3uConflictChoice.REMOVE_FILE -> R.string.m3u_choice_remove_file_body
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = isSelected, onClick = null)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(stringResource(body), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun reasonText(conflict: M3uSyncConflict): String = when (conflict.reason) {
    M3uConflictReason.BOTH_CHANGED -> stringResource(R.string.m3u_conflict_both_changed)
    M3uConflictReason.MISSING_SONGS -> missingSongsText(conflict)
    M3uConflictReason.UNMATCHED_ENTRIES -> unmatchedEntriesText(conflict)
    M3uConflictReason.FILE_DELETED -> stringResource(R.string.m3u_conflict_file_deleted)
    M3uConflictReason.PLAYLIST_DELETED -> stringResource(R.string.m3u_conflict_playlist_deleted)
    M3uConflictReason.DUPLICATE_FILES -> stringResource(R.string.m3u_conflict_duplicate_files)
    M3uConflictReason.ID_IN_USE -> stringResource(R.string.m3u_conflict_id_in_use)
    M3uConflictReason.UNREADABLE_FILE -> stringResource(R.string.m3u_conflict_unreadable_file)
}

@Composable
private fun missingSongsText(conflict: M3uSyncConflict): String {
    val count = conflict.missingSongIds.size
    return pluralStringResource(R.plurals.m3u_conflict_missing_songs, count, count)
}

@Composable
private fun unmatchedEntriesText(conflict: M3uSyncConflict): String {
    val count = conflict.unmatchedEntries.size
    return pluralStringResource(R.plurals.m3u_conflict_unmatched_entries, count, count)
}
