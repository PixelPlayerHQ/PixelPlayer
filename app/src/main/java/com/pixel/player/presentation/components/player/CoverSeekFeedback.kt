package com.pixel.player.presentation.components.player

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.presentation.viewmodel.PlayerSheetState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One double-tap seek on the cover; [id] changes per tap so repeats replay the feedback. */
@Immutable
internal data class CoverSeekEvent(val forward: Boolean, val seconds: Int, val id: Long)

/** Taps in the same direction within this window add up ("20 s", "30 s"). */
internal const val COVER_SEEK_STREAK_WINDOW_MS = 1_000L
internal const val COVER_SEEK_STEP_MS = 10_000L

/** Seeking with double taps on the cover; [onDoubleTap] is null while that is off. */
@Stable
internal class CoverSeekGesture(
    event: State<CoverSeekEvent?>,
    val onDoubleTap: ((forward: Boolean) -> Unit)?
) {
    val event: CoverSeekEvent? by event
}

@Composable
internal fun rememberCoverSeekGesture(
    onCoverSeek: ((forward: Boolean) -> Unit)?,
    currentSheetState: PlayerSheetState
): CoverSeekGesture {
    val hapticFeedback = LocalHapticFeedback.current
    val eventState = remember { mutableStateOf<CoverSeekEvent?>(null) }
    var lastSeekAtMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(currentSheetState) {
        // The overlay plays its event whenever it is composed, which a reopened player does again.
        if (currentSheetState != PlayerSheetState.EXPANDED) eventState.value = null
    }
    val latestOnCoverSeek by rememberUpdatedState(onCoverSeek)
    val isEnabled = onCoverSeek != null
    return remember(isEnabled) {
        val onDoubleTap = { forward: Boolean ->
            val now = SystemClock.uptimeMillis()
            val previous = eventState.value
            val stepSeconds = (COVER_SEEK_STEP_MS / 1000L).toInt()
            // Repeated taps the same way add up in the label, like a video player.
            val earlierSeconds = previous
                ?.takeIf { it.forward == forward && now - lastSeekAtMs <= COVER_SEEK_STREAK_WINDOW_MS }
                ?.seconds ?: 0
            eventState.value = CoverSeekEvent(
                forward = forward,
                seconds = earlierSeconds + stepSeconds,
                id = (previous?.id ?: 0L) + 1L
            )
            lastSeekAtMs = now
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            latestOnCoverSeek?.invoke(forward)
            Unit
        }
        CoverSeekGesture(eventState, onDoubleTap.takeIf { isEnabled })
    }
}

/** The cover shrinks a little while playback is paused. Read it only while drawing. */
@Composable
internal fun pausedCoverScaleAsState(
    isPlayingProvider: () -> Boolean,
    playWhenReadyProvider: () -> Boolean
): State<Float> = animateFloatAsState(
    targetValue = if (!isPlayingProvider() && !playWhenReadyProvider()) 0.95f else 1f,
    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
    label = "AlbumArtScale"
)

/**
 * Auxio-style feedback for a cover double tap: a tonal half-pill swells from the tapped edge
 * with the seek icon and the accumulated amount, then fades. All motion is in graphicsLayer.
 */
@Composable
internal fun CoverSeekFeedbackOverlay(
    event: CoverSeekEvent?,
    cornerRadius: Dp,
    modifier: Modifier = Modifier
) {
    if (event == null) return
    val alpha = remember { Animatable(0f) }
    val swell = remember { Animatable(0f) }
    val motion = MaterialTheme.motionScheme
    LaunchedEffect(event.id) {
        launch {
            swell.snapTo(0.82f)
            swell.animateTo(1f, motion.fastSpatialSpec())
        }
        alpha.animateTo(1f, tween(90))
        delay(FEEDBACK_HOLD_MS)
        alpha.animateTo(0f, tween(260))
    }
    // The right side seeks forward in every language, like the seek bar.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(cornerRadius))
                .graphicsLayer { this.alpha = alpha.value }
        ) {
            val forward = event.forward
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.42f)
                    .align(if (forward) Alignment.CenterEnd else Alignment.CenterStart)
                    .graphicsLayer {
                        scaleX = swell.value
                        scaleY = swell.value
                        transformOrigin = TransformOrigin(if (forward) 1f else 0f, 0.5f)
                    }
                    .background(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = if (forward) {
                            RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
                        } else {
                            RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (forward) Icons.Rounded.Forward10 else Icons.Rounded.Replay10,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = stringResource(R.string.player_cover_seek_seconds, event.seconds),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private const val FEEDBACK_HOLD_MS = 520L
