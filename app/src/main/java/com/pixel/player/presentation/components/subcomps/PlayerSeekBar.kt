package com.pixel.player.presentation.components.subcomps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.presentation.components.WavySliderExpressive
import com.pixel.player.presentation.components.player.seekbar.rememberSeekbarScrub
import kotlin.math.roundToLong

/** The seek bar of the lyrics screen. [songId] is the song [totalDuration] belongs to. */
@Composable
fun PlayerSeekBar(
    backgroundColor: Color,
    primaryColor: Color,
    songId: String?,
    currentPositionProvider: () -> Long,
    totalDuration: Long,
    onSeek: (Long) -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onSeekPreview: ((Long?) -> Unit)? = null
) {
    val hapticFeedback = LocalHapticFeedback.current
    val latestPositionProvider = rememberUpdatedState(currentPositionProvider)
    val progressFractionState = remember(totalDuration) {
        derivedStateOf {
            if (totalDuration > 0L) {
                (latestPositionProvider.value().toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        }
    }
    // The lyrics sheet starts with a duration of 0, so the state behind the progress is replaced.
    val scrub = rememberSeekbarScrub(songId) { progressFractionState.value }
    val lastHapticStep = remember { intArrayOf(-1) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                shape = CircleShape,
                clip = false
            )
            .clip(CircleShape)
            .background(backgroundColor)
            .padding(horizontal = 16.dp, vertical = 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WavySliderExpressive(
            modifier = Modifier.fillMaxWidth(),
            value = scrub::shown,
            onValueChange = { newFraction ->
                if (scrub.drag(newFraction)) {
                    onSeekPreview?.invoke((newFraction * totalDuration).roundToLong())
                    val quantized = (newFraction * 20f).toInt()
                    if (quantized != lastHapticStep[0]) {
                        lastHapticStep[0] = quantized
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            },
            onValueCommit = { finalFraction ->
                if (scrub.release(finalFraction)) onSeek((finalFraction * totalDuration).roundToLong())
                onSeekPreview?.invoke(null)
            },
            onValueCancel = {
                scrub.cancel()
                onSeekPreview?.invoke(null)
            },
            strokeWidth = 5.dp,
            thumbRadius = 8.dp,
            activeTrackColor = primaryColor,
            inactiveTrackColor = primaryColor.copy(alpha = 0.2f),
            thumbColor = primaryColor,
            wavelength = 30.dp,
            isPlaying = isPlaying,
            semanticsLabel = stringResource(R.string.cd_playback_position)
        )
    }
}
