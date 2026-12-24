package com.pixel.player.presentation.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.haptics.RhythmHapticsController
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.viewmodel.LoudnessScanViewModel
import com.pixel.player.presentation.viewmodel.SettingsUiState
import com.pixel.player.presentation.viewmodel.SettingsViewModel

/** ReplayGain section rows: loudness analysis for untagged songs, and its scan-now action. */
@Composable
internal fun LoudnessAnalysisSettingItems(
    uiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    highlightKey: String?,
) {
    SwitchSettingItem(
        title = stringResource(R.string.engine_loudness_analysis_title),
        subtitle = stringResource(R.string.engine_loudness_analysis_subtitle),
        checked = uiState.loudnessAnalysisEnabled,
        onCheckedChange = settingsViewModel::setLoudnessAnalysisEnabled,
        leadingIcon = { Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.secondary) },
        modifier = Modifier.settingHighlight("item_playback_loudness_analysis", highlightKey)
    )
    AnimatedVisibility(visible = uiState.loudnessAnalysisEnabled) {
        LoudnessScanNowItem(highlightKey)
    }
}

@Composable
private fun LoudnessScanNowItem(highlightKey: String?) {
    val viewModel: LoudnessScanViewModel = hiltViewModel()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val measuredCount by viewModel.measuredCount.collectAsStateWithLifecycle()
    val isWaitingForBattery by viewModel.isWaitingForBattery.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val modifier = Modifier.settingHighlight("item_playback_loudness_scan_now", highlightKey)

    val running = progress
    if (running != null) {
        SettingsItem(
            title = stringResource(R.string.engine_loudness_scan_running_title),
            subtitle = pluralStringResource(R.plurals.engine_loudness_scan_running_subtitle, running.total, running.done, running.total),
            leadingIcon = { Icon(Icons.Rounded.Analytics, null, tint = MaterialTheme.colorScheme.secondary) },
            trailingIcon = {
                CircularWavyProgressIndicator(
                    progress = { running.fraction },
                    modifier = Modifier.size(24.dp),
                    waveSpeed = 0.dp
                )
            },
            modifier = modifier,
            onClick = {}
        )
    } else {
        SettingsItem(
            title = stringResource(R.string.engine_loudness_scan_now_title),
            subtitle = if (isWaitingForBattery) {
                stringResource(R.string.engine_loudness_scan_waiting_battery)
            } else {
                pluralStringResource(R.plurals.engine_loudness_scan_now_subtitle, measuredCount, measuredCount)
            },
            leadingIcon = { Icon(Icons.Rounded.Analytics, null, tint = MaterialTheme.colorScheme.secondary) },
            modifier = modifier,
            onClick = {
                val message = if (viewModel.scanNow()) {
                    R.string.engine_loudness_scan_started
                } else {
                    R.string.engine_loudness_scan_waiting_battery
                }
                Toast.makeText(
                    context,
                    resources.getString(message),
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }
}

/** Skip silence and rhythm haptics. */
@Composable
internal fun PlaybackExtrasSettingItems(
    uiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    highlightKey: String?,
) {
    SwitchSettingItem(
        title = stringResource(R.string.engine_skip_silence_title),
        subtitle = stringResource(R.string.engine_skip_silence_subtitle),
        checked = uiState.skipSilenceEnabled,
        onCheckedChange = settingsViewModel::setSkipSilenceEnabled,
        leadingIcon = { Icon(Icons.Rounded.FastForward, null, tint = MaterialTheme.colorScheme.secondary) },
        modifier = Modifier.settingHighlight("item_playback_skip_silence", highlightKey)
    )
    val hapticsSupported = remember { RhythmHapticsController.isSupported() }
    SwitchSettingItem(
        title = stringResource(R.string.engine_rhythm_haptics_title),
        subtitle = stringResource(
            if (hapticsSupported) R.string.engine_rhythm_haptics_subtitle
            else R.string.engine_rhythm_haptics_unsupported
        ),
        checked = hapticsSupported && uiState.rhythmHapticsEnabled,
        onCheckedChange = settingsViewModel::setRhythmHapticsEnabled,
        enabled = hapticsSupported,
        leadingIcon = { Icon(Icons.Rounded.Vibration, null, tint = MaterialTheme.colorScheme.secondary) },
        modifier = Modifier.settingHighlight("item_playback_rhythm_haptics", highlightKey)
    )
}
