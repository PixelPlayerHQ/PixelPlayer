package com.pixel.player.presentation.components

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimeScroll
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import com.pixel.player.R
import com.pixel.player.data.service.SleepTimerCommands
import com.pixel.player.data.service.SleepTimerFormat
import com.pixel.player.data.service.SleepTimerSession
import com.pixel.player.presentation.utils.LocalAppHapticsConfig
import com.pixel.player.presentation.utils.performAppCompatHapticFeedback
import com.pixel.player.presentation.utils.rememberSystemAnimationsEnabled
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.SegmentedGroupCorner
import com.pixel.player.ui.theme.SegmentedRowCorner
import kotlinx.coroutines.delay
import java.util.Date
import kotlin.math.roundToInt

/** Durations offered as one-tap chips; a tap starts (or replaces) the timer right away. */
val sleepTimerPresetMinutes = listOf(5, 10, 15, 20, 30, 45, 60, 90)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerOptionsBottomSheet(
    durationTimer: SleepTimerSession.Timer.Duration?,
    isEndOfTrackTimerActive: Boolean,
    playCount: Float,
    isLiveStation: Boolean,
    onDismiss: () -> Unit,
    onStartTimer: (minutes: Int) -> Unit,
    onPauseTimer: () -> Unit,
    onResumeTimer: () -> Unit,
    onExtendTimer: (minutes: Int) -> Unit,
    onCancelTimer: () -> Unit,
    onSetEndOfTrackTimer: (enable: Boolean) -> Unit,
    onPlayCounter: (count: Int) -> Unit,
    onCancelCountedPlay: () -> Unit,
) {
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val countedPlayActive = playCount > 1f
    var showCustomDuration by rememberSaveable { mutableStateOf(false) }
    val confirmHaptic = {
        performAppCompatHapticFeedback(view, appHapticsConfig, HapticFeedbackConstantsCompat.CONFIRM)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        SheetTitle(stringResource(R.string.sleep_timer_ui_title))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedContent(
                targetState = durationTimer,
                contentKey = { it != null },
                transitionSpec = {
                    (fadeIn() + expandVertically()) togetherWith (fadeOut() + shrinkVertically())
                },
                label = "sleepTimerCountdown"
            ) { timer ->
                if (timer != null) {
                    SleepTimerCountdown(
                        timer = timer,
                        onPause = { confirmHaptic(); onPauseTimer() },
                        onResume = { confirmHaptic(); onResumeTimer() },
                        onExtend = { confirmHaptic(); onExtendTimer(SleepTimerCommands.EXTEND_STEP_MINUTES) },
                        onCancel = { confirmHaptic(); onCancelTimer() },
                    )
                } else {
                    Spacer(modifier = Modifier.fillMaxWidth())
                }
            }

            Text(
                text = stringResource(R.string.sleep_timer_presets_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, bottom = 8.dp)
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sleepTimerPresetMinutes.forEach { minutes ->
                    TimerChip(
                        label = stringResource(R.string.sleep_timer_preset_minutes, minutes),
                        selected = durationTimer?.totalMinutes == minutes,
                        enabled = !countedPlayActive,
                        onClick = {
                            confirmHaptic()
                            showCustomDuration = false
                            onStartTimer(minutes)
                        }
                    )
                }
                TimerChip(
                    label = stringResource(R.string.sleep_timer_ui_custom_time),
                    selected = showCustomDuration,
                    enabled = !countedPlayActive,
                    onClick = { showCustomDuration = !showCustomDuration }
                )
            }

            AnimatedVisibility(
                visible = showCustomDuration && !countedPlayActive,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                CustomDurationPicker(
                    onStart = { minutes ->
                        confirmHaptic()
                        showCustomDuration = false
                        onStartTimer(minutes)
                    }
                )
            }

            // A live stream has no end to stop at and cannot be played a number of times.
            if (!isLiveStation) {
                Spacer(modifier = Modifier.height(16.dp))

                SegmentedActionGroup {
                    SegmentedSwitchItem(
                        label = stringResource(R.string.sleep_timer_ui_end_of_current_track),
                        checked = isEndOfTrackTimerActive,
                        enabled = !countedPlayActive,
                        onCheckedChange = { enabled ->
                            performAppCompatHapticFeedback(
                                view,
                                appHapticsConfig,
                                HapticFeedbackConstantsCompat.GESTURE_START
                            )
                            onSetEndOfTrackTimer(enabled)
                        },
                        thumbContent = if (isEndOfTrackTimerActive) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = stringResource(R.string.cd_switch_on),
                                    modifier = Modifier.size(SwitchDefaults.IconSize)
                                )
                            }
                        } else {
                            null
                        }
                    )
                    PlayCountRow(
                        playCount = playCount,
                        enabled = durationTimer == null && !isEndOfTrackTimerActive,
                        onPlayCounter = onPlayCounter,
                        onCancelCountedPlay = onCancelCountedPlay,
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepTimerCountdown(
    timer: SleepTimerSession.Timer.Duration,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onExtend: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    // Ticks once per displayed second while running; a paused timer never changes.
    val remainingMillis by produceState(timer.remainingMillis(System.currentTimeMillis()), timer) {
        while (true) {
            value = timer.remainingMillis(System.currentTimeMillis())
            if (timer.isPaused || value <= 0L) break
            delay((value - 1L) % 1000L + 1L)
        }
    }
    val animationsEnabled = rememberSystemAnimationsEnabled()
    val waving = animationsEnabled && !timer.isPaused
    val density = LocalDensity.current
    val stroke = remember(density) {
        Stroke(width = with(density) { 10.dp.toPx() }, cap = StrokeCap.Round)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(232.dp)) {
            CircularWavyProgressIndicator(
                progress = { remainingMillis.toFloat() / timer.totalMillis.coerceAtLeast(1L) },
                modifier = Modifier.size(232.dp),
                color = if (timer.isPaused) {
                    MaterialTheme.colorScheme.outline
                } else {
                    MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                stroke = stroke,
                trackStroke = stroke,
                // The default amplitude flattens the wave near a full ring, which is where a
                // countdown spends its first minutes.
                amplitude = if (waving) FullAmplitude else NoAmplitude,
                waveSpeed = if (waving) WavyProgressIndicatorDefaults.CircularWavelength / 2 else 0.dp,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = SleepTimerFormat.clock(remainingMillis),
                    style = MaterialTheme.typography.displayMedium,
                    fontFamily = RoundedSans,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = if (timer.isPaused) {
                        stringResource(R.string.sleep_timer_notification_paused_chip)
                    } else {
                        stringResource(
                            R.string.sleep_timer_ends_at,
                            DateFormat.getTimeFormat(context).format(Date(timer.endsAtMillis))
                        )
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = onExtend,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.heightIn(min = 56.dp)
            ) {
                Text(stringResource(R.string.sleep_timer_action_extend, SleepTimerCommands.EXTEND_STEP_MINUTES))
            }
            Button(
                onClick = if (timer.isPaused) onResume else onPause,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
            ) {
                Text(
                    stringResource(
                        if (timer.isPaused) R.string.sleep_timer_action_resume else R.string.sleep_timer_action_pause
                    )
                )
            }
            FilledTonalButton(
                onClick = onCancel,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                modifier = Modifier.heightIn(min = 56.dp)
            ) {
                Text(stringResource(R.string.sleep_timer_action_cancel))
            }
        }
    }
}

private val FullAmplitude: (Float) -> Float = { 1f }
private val NoAmplitude: (Float) -> Float = { 0f }

@Composable
private fun TimerChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        leadingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            }
        } else {
            null
        },
        shape = CircleShape,
        modifier = Modifier.height(40.dp)
    )
}

@Composable
private fun CustomDurationPicker(onStart: (minutes: Int) -> Unit) {
    val timePickerState = rememberTimePickerState(initialHour = 0, initialMinute = 15, is24Hour = true)
    val totalMinutes = timePickerState.hour * 60 + timePickerState.minute
    Column(
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(SegmentedGroupCorner)
            )
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.sleep_timer_ui_set_custom_duration),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        // Scroll wheels only: a keyboard would raise the IME over the sheet. In 24-hour mode
        // the wheels read as hours and minutes.
        TimeScroll(state = timePickerState, shapes = TimePickerDefaults.shapes())
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = { onStart(totalMinutes) },
            enabled = totalMinutes > 0,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
        ) {
            Text(stringResource(R.string.sleep_timer_start))
        }
    }
}

/** One switch of a sheet, drawn as a list row of a [SegmentedActionGroup]. The whole row toggles. */
@Composable
internal fun SegmentedSwitchItem(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    supportingText: String? = null,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    switchColors: SwitchColors = SwitchDefaults.colors(),
    thumbContent: (@Composable () -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val contentAlpha = if (enabled) 1f else 0.38f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressMorphClip(interactionSource)
            .background(containerColor)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = iconTint.copy(alpha = iconTint.alpha * contentAlpha),
                modifier = Modifier.size(24.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor.copy(alpha = contentColor.alpha * contentAlpha)
            )
            if (supportingText != null) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
                )
            }
        }
        Switch(
            checked = checked,
            // The whole row toggles; the switch only shows the state.
            onCheckedChange = null,
            enabled = enabled,
            interactionSource = interactionSource,
            colors = switchColors,
            thumbContent = thumbContent
        )
    }
}

@Composable
private fun PlayCountRow(
    playCount: Float,
    enabled: Boolean,
    onPlayCounter: (count: Int) -> Unit,
    onCancelCountedPlay: () -> Unit,
) {
    val view = LocalView.current
    val appHapticsConfig = LocalAppHapticsConfig.current
    var sliderPosition by remember { mutableFloatStateOf(playCount) }
    var lastTickValue by rememberSaveable { mutableIntStateOf(playCount.roundToInt()) }
    LaunchedEffect(playCount) {
        sliderPosition = playCount
        lastTickValue = playCount.roundToInt().coerceIn(1, 10)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(SegmentedRowCorner)
            )
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        val currentPlayCount = sliderPosition.roundToInt()
        val timesPart = if (currentPlayCount == 1) {
            stringResource(R.string.sleep_timer_ui_play_count_one_time)
        } else {
            pluralStringResource(R.plurals.sleep_timer_play_count_times, currentPlayCount, currentPlayCount)
        }
        Text(
            text = stringResource(R.string.sleep_timer_ui_play_count_label, timesPart),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Slider(
            state = rememberSyncedSliderState(
                value = sliderPosition,
                steps = 8,
                valueRange = 1f..10f
            ),
            onValueChange = { newValue ->
                sliderPosition = newValue
                val rounded = newValue.roundToInt().coerceIn(1, 10)
                if (rounded != lastTickValue) {
                    lastTickValue = rounded
                    performAppCompatHapticFeedback(view, appHapticsConfig, HapticFeedbackConstantsCompat.CLOCK_TICK)
                }
            },
            enabled = enabled,
            onValueChangeFinished = {
                val count = sliderPosition.roundToInt().coerceIn(1, 10)
                // One play is the resting state: counted play off.
                if (count == 1) onCancelCountedPlay() else onPlayCounter(count)
            },
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    modifier = Modifier.heightIn(min = 32.dp),
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .sliderSemantics(
                    name = stringResource(R.string.sleep_timer_ui_play_count_label, timesPart),
                    value = timesPart
                )
        )
    }
}
