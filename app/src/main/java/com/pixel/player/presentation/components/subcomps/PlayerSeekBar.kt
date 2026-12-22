package com.pixel.player.presentation.components.subcomps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import com.pixel.player.presentation.components.WavySliderExpressive
import com.pixel.player.utils.formatDuration
import kotlin.math.roundToLong

@Composable
fun PlayerSeekBar(
    backgroundColor: Color,
    onBackgroundColor: Color,
    primaryColor: Color,
    currentPosition: Long,
    totalDuration: Long,
    onSeek: (Long) -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onSeekPreview: ((Long?) -> Unit)? = null
) {
    val currentPositionState = androidx.compose.runtime.rememberUpdatedState(currentPosition)
    PlayerSeekBar(
        backgroundColor = backgroundColor,
        onBackgroundColor = onBackgroundColor,
        primaryColor = primaryColor,
        currentPositionProvider = { currentPositionState.value },
        totalDuration = totalDuration,
        onSeek = onSeek,
        isPlaying = isPlaying,
        modifier = modifier,
        onSeekPreview = onSeekPreview
    )
}

@Composable
fun PlayerSeekBar(
    backgroundColor: Color,
    onBackgroundColor: Color,
    primaryColor: Color,
    currentPositionProvider: () -> Long,
    totalDuration: Long,
    onSeek: (Long) -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onSeekPreview: ((Long?) -> Unit)? = null
) {
    val hapticFeedback = LocalHapticFeedback.current
    val latestPositionProvider = androidx.compose.runtime.rememberUpdatedState(currentPositionProvider)
    val progressFractionState = remember(totalDuration) {
        androidx.compose.runtime.derivedStateOf {
            if (totalDuration > 0L) {
                (latestPositionProvider.value().toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        }
    }

    var isUserSeeking by remember { mutableStateOf(false) }
    val lastSeekFinishedTime = remember { longArrayOf(0L) }
    val targetSeekFraction = remember { floatArrayOf(-1f) }
    var seekFraction by remember { mutableFloatStateOf(progressFractionState.value) }
    val lastHapticStep = remember { intArrayOf(-1) }

    // Keyed because progressFractionState is replaced when the duration changes. The lyrics sheet
    // starts with a duration of 0, and a provider holding on to that first state stays at 0.
    val displayFractionProvider = remember(progressFractionState) {
        {
            if (isUserSeeking) {
                seekFraction
            } else {
                val live = progressFractionState.value
                val target = targetSeekFraction[0]
                if (target < 0f) {
                    live
                } else {
                    val timeSinceSeek = System.currentTimeMillis() - lastSeekFinishedTime[0]
                    val diffFraction = kotlin.math.abs(live - target)
                    if (timeSinceSeek > 5000L || diffFraction < 0.04f) {
                        targetSeekFraction[0] = -1f
                        live
                    } else {
                        seekFraction
                    }
                }
            }
        }
    }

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
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 0.dp),
            value = displayFractionProvider,
            onValueChange = { newFraction ->
                isUserSeeking = true
                seekFraction = newFraction
                onSeekPreview?.invoke((newFraction * totalDuration).roundToLong())
                val quantized = (newFraction.coerceIn(0f, 1f) * 20f).toInt()
                if (quantized != lastHapticStep[0]) {
                    lastHapticStep[0] = quantized
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            },
            onValueCommit = { finalFraction ->
                seekFraction = finalFraction
                onSeek((finalFraction * totalDuration).roundToLong())
                onSeekPreview?.invoke(null)
                targetSeekFraction[0] = finalFraction
                lastSeekFinishedTime[0] = System.currentTimeMillis()
                isUserSeeking = false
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
