package com.lostf1sh.pixelplayeross.presentation.components

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.service.SleepTimerCommands
import com.lostf1sh.pixelplayeross.data.service.SleepTimerFormat
import com.lostf1sh.pixelplayeross.data.service.SleepTimerSession
import com.lostf1sh.pixelplayeross.presentation.utils.LocalAppHapticsConfig
import com.lostf1sh.pixelplayeross.presentation.utils.performAppCompatHapticFeedback
import com.lostf1sh.pixelplayeross.presentation.utils.rememberSystemAnimationsEnabled
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import kotlinx.coroutines.delay
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import java.util.Date
import kotlin.math.roundToInt

/** Durations offered as one-tap chips; a tap starts (or replaces) the timer right away. */
val sleepTimerPresetMinutes = listOf(5, 10, 15, 20, 30, 45, 60, 90)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TimerOptionsBottomSheet(
    durationTimer: SleepTimerSession.Timer.Duration?,
    isEndOfTrackTimerActive: Boolean,
    playCount: Float,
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.background(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = CircleShape
                )
            ) {
                Text(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    text = stringResource(R.string.sleep_timer_ui_title),
                    fontFamily = RoundedSans,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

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
                    Spacer(modifier = Modifier.fillMaxWidth().height(16.dp))
                }
            }

            Text(
                text = stringResource(R.string.sleep_timer_presets_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, bottom = 8.dp)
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

            Spacer(modifier = Modifier.height(16.dp))

            EndOfTrackRow(
                checked = isEndOfTrackTimerActive,
                enabled = !countedPlayActive,
                onCheckedChange = { enabled ->
                    performAppCompatHapticFeedback(
                        view,
                        appHapticsConfig,
                        HapticFeedbackConstantsCompat.GESTURE_START
                    )
                    onSetEndOfTrackTimer(enabled)
                }
            )

            Spacer(modifier = Modifier.height(16.dp))

            PlayCountSlider(
                playCount = playCount,
                enabled = durationTimer == null && !isEndOfTrackTimerActive,
                onPlayCounter = onPlayCounter,
                onCancelCountedPlay = onCancelCountedPlay,
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
            .padding(top = 20.dp, bottom = 24.dp),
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
                shape = RoundedCornerShape(24.dp)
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

@Composable
private fun EndOfTrackRow(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val backgroundColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "endOfTrackBackground"
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (checked) 18.dp else 50.dp,
        label = "endOfTrackCorner"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(
                AbsoluteSmoothCornerShape(
                    cornerRadiusBL = cornerRadius,
                    smoothnessAsPercentBR = 60,
                    cornerRadiusTR = cornerRadius,
                    smoothnessAsPercentTL = 60,
                    cornerRadiusTL = cornerRadius,
                    smoothnessAsPercentBL = 60,
                    cornerRadiusBR = cornerRadius,
                    smoothnessAsPercentTR = 60
                )
            )
            .background(color = backgroundColor)
            .clickable(enabled = enabled, onClick = { onCheckedChange(!checked) })
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.sleep_timer_ui_end_of_current_track),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                color = if (checked) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface
            )
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.tertiary,
                    checkedTrackColor = MaterialTheme.colorScheme.tertiaryContainer,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                thumbContent = if (checked) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.cd_switch_on),
                            tint = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else {
                    null
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayCountSlider(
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

    Column(modifier = Modifier.fillMaxWidth()) {
        val currentPlayCount = sliderPosition.roundToInt()
        val timesPart = if (currentPlayCount == 1) {
            stringResource(R.string.sleep_timer_ui_play_count_one_time)
        } else {
            pluralStringResource(R.plurals.sleep_timer_play_count_times, currentPlayCount, currentPlayCount)
        }
        Text(
            text = stringResource(R.string.sleep_timer_ui_play_count_label, timesPart),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(18.dp)
                )
        ) {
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
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            )
        }
    }
}
