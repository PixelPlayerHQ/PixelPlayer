package com.pixel.player.presentation.components.player

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.preferences.PlayPauseShapeStyle
import com.pixel.player.presentation.components.LocalMaterialTheme
import com.pixel.player.presentation.components.scoped.animatePlayerColorAsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class PlaybackButtonType { PREVIOUS, PLAY_PAUSE, NEXT }

/**
 * The transport buttons. While a finger is on one of them it widens and its neighbours give way.
 *
 * @param playPauseWeight width of play/pause at rest, relative to its neighbours.
 * @param expansionWeight what the pressed button's width is multiplied by.
 * @param compressionWeight what the widths of its neighbours are multiplied by.
 * @param releaseDelay how long a skip keeps the play/pause icon from following the player, which
 * briefly reports "not playing" between two songs.
 */
@Composable
fun AnimatedPlaybackControls(
    isPlayingProvider: () -> Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 90.dp,
    playPauseWeight: Float = 1.25f,
    expansionWeight: Float = 1.1f,
    compressionWeight: Float = 0.65f,
    pressAnimationSpec: AnimationSpec<Float>,
    releaseDelay: Long = 220L,
    playPauseShapeStyle: PlayPauseShapeStyle = PlayPauseShapeStyle.DEFAULT,
    spinAllowed: Boolean = false,
    colorOtherButtons: Color = LocalMaterialTheme.current.secondaryContainer,
    colorPlayPause: Color = LocalMaterialTheme.current.primary,
    tintPlayPauseIcon: Color = LocalMaterialTheme.current.onPrimary,
    tintOtherIcons: Color = LocalMaterialTheme.current.onSecondaryContainer,
    colorPreviousButton: Color = colorOtherButtons,
    colorNextButton: Color = colorOtherButtons,
    tintPreviousIcon: Color = tintOtherIcons,
    tintNextIcon: Color = tintOtherIcons,
    playPauseIconSize: Dp = 36.dp,
    iconSize: Dp = 32.dp,
) {
    val isPlaying = isPlayingProvider()
    var lastClicked by remember { mutableStateOf<PlaybackButtonType?>(null) }
    val latestIsPlayingProvider by rememberUpdatedState(newValue = isPlayingProvider)
    val latestLastClicked by rememberUpdatedState(newValue = lastClicked)
    val isPlayPauseLocked =
        lastClicked == PlaybackButtonType.NEXT || lastClicked == PlaybackButtonType.PREVIOUS
    var playPauseVisualState by remember { mutableStateOf(isPlaying) }
    var pendingPlayPauseState by remember { mutableStateOf<Boolean?>(null) }
    var playPauseTapCount by remember { mutableIntStateOf(0) }
    val hapticFeedback = LocalHapticFeedback.current
    val previousInteraction = remember { MutableInteractionSource() }
    val playPauseInteraction = remember { MutableInteractionSource() }
    val nextInteraction = remember { MutableInteractionSource() }
    val squeezeScope = rememberCoroutineScope()
    val squeeze = remember(squeezeScope) { TransportSqueeze(squeezeScope) }

    LaunchedEffect(squeeze) {
        launch { squeeze.follow(previousInteraction, PlaybackButtonType.PREVIOUS) }
        launch { squeeze.follow(playPauseInteraction, PlaybackButtonType.PLAY_PAUSE) }
        launch { squeeze.follow(nextInteraction, PlaybackButtonType.NEXT) }
    }

    LaunchedEffect(lastClicked) {
        if (lastClicked != null) {
            delay(releaseDelay)
            lastClicked = null
        }
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            pendingPlayPauseState = true
            return@LaunchedEffect
        }

        val tapsBeforeDelay = playPauseTapCount
        val shouldDelay = latestLastClicked != PlaybackButtonType.PLAY_PAUSE
        if (shouldDelay) {
            delay(releaseDelay)
        }
        // A play/pause tap during the delay is newer than this "not playing" report.
        if (playPauseTapCount == tapsBeforeDelay && !latestIsPlayingProvider()) {
            pendingPlayPauseState = false
        }
    }

    LaunchedEffect(isPlayPauseLocked, pendingPlayPauseState) {
        if (!isPlayPauseLocked) {
            pendingPlayPauseState?.let {
                playPauseVisualState = it
                pendingPlayPauseState = null
            }
        }
    }

    // A tap flips the icon right away. If the player never follows (playback could not
    // start), fall back to its real state.
    LaunchedEffect(playPauseTapCount) {
        if (playPauseTapCount == 0) return@LaunchedEffect
        delay(PLAY_PAUSE_CONFIRM_TIMEOUT_MS)
        playPauseVisualState = latestIsPlayingProvider()
    }

    fun weightFor(button: PlaybackButtonType): Float {
        val restWeight = if (button == PlaybackButtonType.PLAY_PAUSE) playPauseWeight else 1f
        return when (squeeze.button) {
            null -> restWeight
            button -> restWeight * expansionWeight
            else -> restWeight * compressionWeight
        }
    }

    val prevWeight = animateFloatAsState(
        targetValue = weightFor(PlaybackButtonType.PREVIOUS),
        animationSpec = pressAnimationSpec,
        label = "prevWeight"
    )
    val playWeight = animateFloatAsState(
        targetValue = weightFor(PlaybackButtonType.PLAY_PAUSE),
        animationSpec = pressAnimationSpec,
        label = "playWeight"
    )
    val nextWeight = animateFloatAsState(
        targetValue = weightFor(PlaybackButtonType.NEXT),
        animationSpec = pressAnimationSpec,
        label = "nextWeight"
    )

    val previousButtonColor = animatePlayerColorAsState(colorPreviousButton)
    val nextButtonColor = animatePlayerColorAsState(colorNextButton)

    Layout(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        content = {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .drawBehind { drawRect(previousButtonColor.value) }
                    .clickable(interactionSource = previousInteraction) {
                        lastClicked = PlaybackButtonType.PREVIOUS
                        squeeze.click(PlaybackButtonType.PREVIOUS)
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        onPrevious()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.previous_track),
                    tint = tintPreviousIcon,
                    modifier = Modifier.size(iconSize)
                )
            }

            // The container morphs pill (paused) ↔ rounded square / cookie (playing) in the
            // draw phase, so neither the morph nor the press stretch recomposes the controls.
            PlayPauseMorphButton(
                isPlaying = playPauseVisualState,
                onClick = {
                    lastClicked = PlaybackButtonType.PLAY_PAUSE
                    squeeze.click(PlaybackButtonType.PLAY_PAUSE)
                    playPauseVisualState = !playPauseVisualState
                    // A state held back by a skip predates this tap.
                    pendingPlayPauseState = null
                    playPauseTapCount++
                    hapticFeedback.performHapticFeedback(
                        if (playPauseVisualState) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff
                    )
                    onPlayPause()
                },
                containerColor = colorPlayPause,
                contentColor = tintPlayPauseIcon,
                iconSize = playPauseIconSize,
                shapeStyle = playPauseShapeStyle,
                spinAllowed = spinAllowed,
                interactionSource = playPauseInteraction
            )

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .drawBehind { drawRect(nextButtonColor.value) }
                    .clickable(interactionSource = nextInteraction) {
                        lastClicked = PlaybackButtonType.NEXT
                        squeeze.click(PlaybackButtonType.NEXT)
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        onNext()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.next_track),
                    tint = tintNextIcon,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    ) { measurables, constraints ->
        // Weights are read during layout so the press stretch relayouts instead of
        // recomposing the controls on every frame.
        val weights = floatArrayOf(prevWeight.value, playWeight.value, nextWeight.value)
        val gap = ButtonGap.roundToPx()
        val available = (constraints.maxWidth - gap * (measurables.size - 1)).coerceAtLeast(0)
        val totalWeight = weights.sum()
        var cumulativeWeight = 0f
        var start = 0
        val placeables = measurables.mapIndexed { index, measurable ->
            cumulativeWeight += weights[index]
            val end = (available * cumulativeWeight / totalWeight).roundToInt()
            measurable.measure(Constraints.fixed(end - start, constraints.maxHeight))
                .also { start = end }
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            var x = 0
            placeables.forEach { placeable ->
                // Media transport controls stay left-to-right in RTL locales.
                placeable.place(x, 0)
                x += placeable.width + gap
            }
        }
    }
}

/**
 * Tracks which button is squeezing its neighbours: from finger-down until the finger lifts, but
 * for at least [SQUEEZE_MIN_HOLD_MS] so a quick tap still shows. It listens to the interactions
 * themselves because a tap that starts and ends within one frame never reaches composition as a
 * pressed state.
 */
@Stable
private class TransportSqueeze(private val scope: CoroutineScope) {
    var button by mutableStateOf<PlaybackButtonType?>(null)
        private set
    private var pressedButton: PlaybackButtonType? = null
    private var holdJob: Job? = null

    suspend fun follow(interactionSource: InteractionSource, target: PlaybackButtonType) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    pressedButton = target
                    hold(target)
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    if (pressedButton == target) {
                        pressedButton = null
                        if (holdJob?.isActive != true) button = null
                    }
                }
            }
        }
    }

    /** Shows a click that came without a press, such as one from TalkBack. */
    fun click(target: PlaybackButtonType) {
        if (pressedButton != target) hold(target)
    }

    private fun hold(target: PlaybackButtonType) {
        button = target
        holdJob?.cancel()
        holdJob = scope.launch {
            delay(SQUEEZE_MIN_HOLD_MS)
            if (pressedButton == null) button = null
        }
    }
}

private val ButtonGap = 6.dp
private const val SQUEEZE_MIN_HOLD_MS = 150L
private const val PLAY_PAUSE_CONFIRM_TIMEOUT_MS = 1_000L

