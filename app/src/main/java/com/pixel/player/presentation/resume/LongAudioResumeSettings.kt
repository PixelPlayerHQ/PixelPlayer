package com.pixel.player.presentation.resume

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.LongAudioResumeMode
import com.pixel.player.data.preferences.LongAudioResumeSettings as ResumeSettings
import com.pixel.player.presentation.screens.SliderSettingsItem
import com.pixel.player.presentation.screens.ThemeSelectorItem
import com.pixel.player.presentation.settings.search.settingHighlight
import kotlin.math.roundToInt

/** The rows for resuming long songs, to be placed in a settings group. */
@Composable
fun LongAudioResumeSettings(highlightKey: String? = null) {
    val viewModel: LongAudioResumeViewModel = hiltViewModel()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val iconTint = MaterialTheme.colorScheme.secondary

    ThemeSelectorItem(
        label = stringResource(R.string.long_audio_resume_title),
        description = stringResource(R.string.long_audio_resume_desc),
        options = mapOf(
            LongAudioResumeMode.OFF.storageKey to stringResource(R.string.long_audio_resume_mode_off),
            LongAudioResumeMode.ASK.storageKey to stringResource(R.string.long_audio_resume_mode_ask),
            LongAudioResumeMode.AUTOMATIC.storageKey to stringResource(R.string.long_audio_resume_mode_automatic)
        ),
        optionDescriptions = mapOf(
            LongAudioResumeMode.OFF.storageKey to stringResource(R.string.long_audio_resume_mode_off_desc),
            LongAudioResumeMode.ASK.storageKey to stringResource(R.string.long_audio_resume_mode_ask_desc),
            LongAudioResumeMode.AUTOMATIC.storageKey to
                stringResource(R.string.long_audio_resume_mode_automatic_desc)
        ),
        selectedKey = settings.mode.storageKey,
        onSelectionChanged = { viewModel.setMode(LongAudioResumeMode.fromStorageKey(it)) },
        leadingIcon = { Icon(Icons.Rounded.Restore, null, tint = iconTint) },
        modifier = Modifier.settingHighlight("item_playback_long_audio_resume", highlightKey)
    )
    if (!settings.isOn) return

    val step = ResumeSettings.MIN_MINUTES_STEP
    val range = ResumeSettings.MIN_MINUTES_RANGE
    var minutesDraft by remember(settings.minMinutes) { mutableFloatStateOf(settings.minMinutes.toFloat()) }
    SliderSettingsItem(
        label = stringResource(R.string.long_audio_resume_min_length),
        value = minutesDraft,
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first) / step - 1,
        onValueChange = { minutesDraft = ((it / step).roundToInt() * step).toFloat() },
        onValueChangeFinished = { viewModel.setMinMinutes(minutesDraft.roundToInt()) },
        valueText = { resources.getString(R.string.long_audio_resume_minutes, it.roundToInt()) },
        modifier = Modifier.settingHighlight("item_playback_long_audio_min_length", highlightKey)
    )
    ThemeSelectorItem(
        label = stringResource(R.string.long_audio_resume_rewind),
        description = stringResource(R.string.long_audio_resume_rewind_desc),
        options = ResumeSettings.REWIND_SECONDS_OPTIONS.associate { seconds ->
            seconds.toString() to if (seconds == 0) {
                stringResource(R.string.long_audio_resume_rewind_none)
            } else {
                stringResource(R.string.duration_seconds_medium, seconds)
            }
        },
        selectedKey = settings.rewindSeconds.toString(),
        onSelectionChanged = { viewModel.setRewindSeconds(it.toInt()) },
        leadingIcon = { Icon(Icons.Rounded.FastRewind, null, tint = iconTint) },
        modifier = Modifier.settingHighlight("item_playback_long_audio_rewind", highlightKey)
    )
}
