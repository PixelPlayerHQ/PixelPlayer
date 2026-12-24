package com.pixel.player.presentation.components.player

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.abloop.AbLoopController
import com.pixel.player.data.abloop.AbLoopMarkers
import com.pixel.player.presentation.components.ButtonLabel
import com.pixel.player.utils.formatDuration
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AbLoopEntryPoint {
    fun abLoopController(): AbLoopController
}

/** The app-wide A-B loop; the player UI reads it without threading it through view models. */
@Composable
fun rememberAbLoopController(): AbLoopController {
    val appContext = LocalContext.current.applicationContext
    return remember(appContext) {
        EntryPointAccessors.fromApplication(appContext, AbLoopEntryPoint::class.java).abLoopController()
    }
}

/**
 * Draws the A-B loop over a seek bar: the looped span as a soft band and A and B as ticks.
 * Seek bar styles stay unaware of it; the markers sit on the same full-width, left-to-right
 * track geometry. [markers] for another song than [songId] are ignored.
 */
fun Modifier.abLoopMarkers(
    markers: AbLoopMarkers?,
    songId: String,
    durationMs: Long,
    color: Color,
): Modifier {
    if (markers == null || markers.mediaId != songId || durationMs <= 0L) return this
    return drawWithContent {
        drawContent()
        val width = size.width
        val centerY = size.height / 2f
        fun xOf(positionMs: Long) = width * (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val tickHalfHeight = 10.dp.toPx()
        val tickWidth = 3.dp.toPx()
        val startX = xOf(markers.startMs)
        markers.endMs?.let { end ->
            val endX = xOf(end)
            val bandHalfHeight = 7.dp.toPx()
            drawRoundRect(
                color = color.copy(alpha = 0.22f),
                topLeft = Offset(startX, centerY - bandHalfHeight),
                size = Size((endX - startX).coerceAtLeast(0f), bandHalfHeight * 2f),
                cornerRadius = CornerRadius(bandHalfHeight, bandHalfHeight),
            )
            drawLine(color, Offset(endX, centerY - tickHalfHeight), Offset(endX, centerY + tickHalfHeight), tickWidth, StrokeCap.Round)
        }
        drawLine(color, Offset(startX, centerY - tickHalfHeight), Offset(startX, centerY + tickHalfHeight), tickWidth, StrokeCap.Round)
    }
}

/** Long-press sets A, then B, then clears the loop; also offered to accessibility services. */
@Composable
fun Modifier.abLoopLongPress(controller: AbLoopController): Modifier {
    val haptics = LocalHapticFeedback.current
    val currentController by rememberUpdatedState(controller)
    val label = stringResource(R.string.engine_ab_loop_long_press_label)
    return this
        .pointerInput(Unit) {
            detectTapGestures(onLongPress = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                currentController.cycle()
            })
        }
        .semantics {
            onLongClick(label) {
                currentController.cycle()
                true
            }
        }
}

/** A-B repeat controls for the playback speed sheet. */
@Composable
fun AbLoopSheetSection(modifier: Modifier = Modifier) {
    val controller = rememberAbLoopController()
    val markers by controller.markers.collectAsStateWithLifecycle()
    var bTooClose by remember { mutableStateOf(false) }
    val current = markers

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.engine_ab_loop_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = when {
                bTooClose -> stringResource(R.string.engine_ab_loop_b_too_close)
                current == null -> stringResource(R.string.engine_ab_loop_idle)
                current.endMs == null -> stringResource(R.string.engine_ab_loop_a_only, formatDuration(current.startMs))
                else -> stringResource(
                    R.string.engine_ab_loop_active,
                    formatDuration(current.startMs),
                    formatDuration(current.endMs),
                )
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (bTooClose) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            ToggleButton(
                checked = current != null,
                onCheckedChange = {
                    bTooClose = false
                    controller.markA()
                },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) { ButtonLabel(stringResource(R.string.engine_ab_loop_set_a)) }
            ToggleButton(
                checked = current?.isLooping == true,
                onCheckedChange = { bTooClose = !controller.markB() },
                enabled = current != null,
                shapes = ButtonGroupDefaults.connectedMiddleButtonShapes(),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) { ButtonLabel(stringResource(R.string.engine_ab_loop_set_b)) }
            ToggleButton(
                checked = false,
                onCheckedChange = {
                    bTooClose = false
                    controller.clear()
                },
                enabled = current != null,
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) { ButtonLabel(stringResource(R.string.engine_ab_loop_clear)) }
        }
    }
}
