package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.ui.AppState

/** The player over the whole window: the record with its controls, and lyrics or the queue beside it. */
@Composable
fun NowPlayingScreen(app: AppState, door: StageDoor) {
    val metrics = LocalMetrics.current
    val sizes = remember(metrics) { StageSizes(metrics) }
    val playback by app.player.state.collectAsState()
    Row(Modifier.fillMaxSize()) {
        StageRecord(app, playback, sizes, door, Modifier.width(sizes.record).fillMaxHeight())
        StageReading(app, playback, sizes, door, Modifier.weight(1f).fillMaxHeight())
    }
}

/** Sizes that both halves share, so that their headers and their last rows line up. */
@Immutable
internal class StageSizes(val metrics: WindowMetrics) {
    val width = metrics.window.width
    val height = metrics.window.height
    val isShort = metrics.isShort

    val record: Dp = width * 0.47f
    val edge: Dp = (width * 0.04f).coerceIn(32.dp, 82.dp)
    val header: Dp = if (isShort) 68.dp else (height * 0.1f).coerceIn(72.dp, 104.dp)
    val transport: Dp = (height * 0.08f).coerceIn(52.dp, 82.dp)
    val bottom: Dp = height * if (isShort) 0.04f else 0.05f
}

/** What belongs to the player and is not there yet on the way to it. */
internal fun Modifier.arriving(light: AnimatedFloat, rise: AnimatedFloat? = null): Modifier = graphicsLayer {
    alpha = light.value
    // No texture as large as half the window.
    compositingStrategy = CompositingStrategy.ModulateAlpha
    if (rise != null) translationY = 8.dp.toPx() * (1f - rise.value)
}
