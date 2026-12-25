package com.pixel.player.presentation.components.player.seekbar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.data.preferences.SeekbarStyle
import com.pixel.player.data.waveform.WaveformState
import com.pixel.player.presentation.components.WavySliderExpressive

/**
 * The full player's seek bar in the style picked in Now Playing settings. Takes the same arguments
 * as [WavySliderExpressive], which it uses for the wavy style and whenever the waveform style has no
 * local audio to draw from.
 */
@Composable
fun PlayerSeekbar(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueCommit: (Float) -> Unit,
    onValueCancel: () -> Unit,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    thumbColor: Color,
    isPlaying: Boolean,
    isVisible: Boolean,
    trackEdgePadding: Dp,
    semanticsLabel: String?,
    modifier: Modifier = Modifier,
    viewModel: SeekbarStyleViewModel = hiltViewModel()
) {
    val style by viewModel.seekbarStyle.collectAsStateWithLifecycle()
    val wavy: @Composable (Modifier) -> Unit = { wavyModifier ->
        WavySliderExpressive(
            value = value,
            onValueChange = onValueChange,
            onValueCommit = onValueCommit,
            onValueCancel = onValueCancel,
            activeTrackColor = activeTrackColor,
            inactiveTrackColor = inactiveTrackColor,
            thumbColor = thumbColor,
            isPlaying = isPlaying,
            isVisible = isVisible,
            trackEdgePadding = trackEdgePadding,
            semanticsLabel = semanticsLabel,
            modifier = wavyModifier
        )
    }
    when (style) {
        // The preference is read once per process; hold the wavy bar's height until it is known.
        null -> Spacer(modifier.fillMaxWidth().height(PendingStyleHeight))
        SeekbarStyle.WAVY -> wavy(modifier)
        SeekbarStyle.FLAT -> FlatSeekbar(
            value = value,
            onValueChange = onValueChange,
            onValueCommit = onValueCommit,
            onValueCancel = onValueCancel,
            activeTrackColor = activeTrackColor,
            inactiveTrackColor = inactiveTrackColor,
            isVisible = isVisible,
            trackEdgePadding = trackEdgePadding,
            semanticsLabel = semanticsLabel,
            modifier = modifier
        )
        SeekbarStyle.WAVEFORM -> {
            val waveformState by viewModel.waveform.collectAsStateWithLifecycle()
            when (val state = waveformState) {
                // As tall as the waveform, so the times below stay put from song to song.
                WaveformState.Unavailable -> Box(
                    modifier = modifier.fillMaxWidth().height(WaveformContainerHeight),
                    contentAlignment = Alignment.Center
                ) {
                    wavy(Modifier)
                }
                WaveformState.Loading, is WaveformState.Ready -> WaveformSeekbar(
                    waveform = (state as? WaveformState.Ready)?.waveform,
                    value = value,
                    onValueChange = onValueChange,
                    onValueCommit = onValueCommit,
                    onValueCancel = onValueCancel,
                    activeTrackColor = activeTrackColor,
                    inactiveTrackColor = inactiveTrackColor,
                    thumbColor = thumbColor,
                    isVisible = isVisible,
                    trackEdgePadding = trackEdgePadding,
                    semanticsLabel = semanticsLabel,
                    modifier = modifier
                )
            }
        }
    }
}

/** Height of [WavySliderExpressive]'s container with its default thumb sizes. */
private val PendingStyleHeight = 24.dp
