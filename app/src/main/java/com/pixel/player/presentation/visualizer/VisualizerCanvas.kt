package com.pixel.player.presentation.visualizer

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.preferences.VisualizerStyle
import com.pixel.player.data.service.player.visualizer.VisualizerFrame
import com.pixel.player.presentation.utils.LocalCoveredByPlayer
import com.pixel.player.presentation.utils.runOnDecorativeFrames

/** Frames further apart than this belong to a break, and nothing moved in it. */
private const val MAX_STEP_SECONDS = 0.1f

@get:StringRes
internal val VisualizerStyle.labelRes: Int
    get() = when (this) {
        VisualizerStyle.BARS -> R.string.visualizer_style_bars
        VisualizerStyle.WAVE -> R.string.visualizer_style_wave
        VisualizerStyle.RING -> R.string.visualizer_style_ring
        VisualizerStyle.AURORA -> R.string.visualizer_style_aurora
        VisualizerStyle.PARTICLES -> R.string.visualizer_style_particles
        VisualizerStyle.SHAPES -> R.string.visualizer_style_shapes
    }

/** Draws [motion] in [style]. [coverRadius] is the space left free for the cover in the center. */
@Composable
internal fun VisualizerCanvas(
    style: VisualizerStyle,
    motion: VisualizerMotion,
    modifier: Modifier = Modifier,
    coverRadius: Dp = 0.dp
) {
    val painter = remember { VisualizerPainter() }
    Spacer(
        modifier = modifier
            .clipToBounds()
            .drawBehind {
                motion.observe()
                with(painter) { draw(style, motion, coverRadius.toPx()) }
            }
    )
}

/**
 * A motion that follows [signal] on decorative frames while [isPlaying], settles afterwards and
 * then stops. [signal] gets the seconds since the previous frame. Nothing runs under the expanded
 * player.
 */
@Composable
internal fun rememberVisualizerMotion(
    palette: VisualizerPalette,
    response: VisualizerResponse,
    isPlaying: Boolean,
    signal: (seconds: Float) -> VisualizerFrame
): VisualizerMotion {
    // The first palette is set right here, so the first frame already has its colors.
    val motion = remember { VisualizerMotion().apply { setPalette(palette) } }
    val isCovered = LocalCoveredByPlayer.current.value
    LaunchedEffect(motion, palette, response, isPlaying, isCovered, signal) {
        motion.setPalette(palette)
        if (isCovered) return@LaunchedEffect
        var previousNanos = -1L
        // Not advanceOnDecorativeFrames: with system animations off there is a calm version to run.
        runOnDecorativeFrames { frameNanos ->
            val seconds = if (previousNanos < 0L) {
                0f
            } else {
                ((frameNanos - previousNanos) / 1e9f).coerceAtMost(MAX_STEP_SECONDS)
            }
            previousNanos = frameNanos
            motion.advance(if (isPlaying) signal(seconds) else null, response, seconds)
        }
    }
    return motion
}
