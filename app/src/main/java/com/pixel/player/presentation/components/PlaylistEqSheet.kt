package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.presentation.viewmodel.PlaylistEqViewModel

/** Lets the user attach an equalizer preset that plays while the playlist is playing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistEqSheet(
    playlistId: String,
    playlistName: String?,
    onDismiss: () -> Unit,
    viewModel: PlaylistEqViewModel = hiltViewModel()
) {
    val presets by viewModel.availablePresets.collectAsStateWithLifecycle()
    val presetNames by viewModel.presetNames.collectAsStateWithLifecycle()
    val selectedName = presetNames[playlistId]?.takeIf { name -> presets.any { it.name == name } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SheetTitle(
                text = stringResource(R.string.playlist_action_eq_preset),
                contentPadding = PaddingValues()
            )
            if (!playlistName.isNullOrBlank()) {
                Text(
                    text = playlistName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = stringResource(R.string.playlist_eq_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SegmentedActionGroup(modifier = Modifier.padding(top = 12.dp).selectableGroup()) {
                SheetChoiceRow(
                    label = stringResource(R.string.playlist_eq_none),
                    selected = selectedName == null,
                    onClick = { viewModel.setPlaylistPreset(playlistId, null) }
                )
                presets.forEach { preset ->
                    SheetChoiceRow(
                        label = preset.label(),
                        selected = selectedName == preset.name,
                        onClick = { viewModel.setPlaylistPreset(playlistId, preset.name) }
                    )
                }
            }
        }
    }
}
