package com.pixel.player.presentation.components.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.PlaybackSpeedControls
import com.pixel.player.presentation.components.SegmentedActionGroup
import com.pixel.player.presentation.components.SegmentedSwitchItem
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.components.rememberSheetCloser

/**
 * The playback speed picker, reachable from the player. It edits the same persisted
 * preference as Settings, so the speed survives player swaps, crossfades and restarts.
 * With [currentSongOnly] on, the speed belongs to the playing song alone and the default
 * speed comes back when another song starts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSpeedBottomSheet(
    speed: Float,
    currentSongOnly: Boolean,
    onSpeedChange: (Float) -> Unit,
    onCurrentSongOnlyChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Draws the sheet title itself, next to the current speed.
            PlaybackSpeedControls(
                speed = speed,
                onSpeedChange = onSpeedChange,
                titleStyle = MaterialTheme.typography.headlineSmallEmphasized,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            SegmentedActionGroup {
                SegmentedSwitchItem(
                    label = stringResource(R.string.playback_speed_current_song_only),
                    supportingText = stringResource(R.string.playback_speed_current_song_only_description),
                    checked = currentSongOnly,
                    onCheckedChange = onCurrentSongOnlyChange
                )
            }

            AbLoopSheetSection(modifier = Modifier.padding(horizontal = 8.dp))

            Button(
                onClick = { sheetCloser.close() },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_done))
            }
        }
    }
}
