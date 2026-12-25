package com.pixel.player.presentation.components.player.seekbar

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.data.waveform.Waveform
import com.pixel.player.data.waveform.WaveformAccumulator
import com.pixel.player.presentation.utils.rememberSystemAnimationsEnabled

internal val WaveformContainerHeight = 32.dp
private val WaveformBarWidth = 3.dp
private val WaveformBarGap = 2.dp
private val PlayheadWidth = 2.dp

/** Share of the bar height kept by quiet passages, so silence still reads as a track. */
private const val MinBarFraction = 0.12f

/** Bars at or below this quantile of loudness drop to the minimum height. */
private const val StretchQuantile = 0.1f

/** Most of the loudness range [displayLevels] may cut away, so quiet tracks keep their shape. */
private const val MaxStretchFloor = 0.6f

/** Bar height of a track with steady loudness: clearly a waveform, not the loading dots. */
private const val SteadyLevel = 0.6f

/** Loudness spread (quiet bars against the loudest) from which bars use the full stretch. */
private const val FullContrastRange = 0.15f

/**
 * Rounded vertical bars following the song's loudness: played bars in [activeTrackColor], the rest
 * in [inactiveTrackColor]. A null [waveform] draws flat placeholder bars; when the waveform arrives
 * the bars grow to their heights (instantly with animations off). The bar geometry is built once
 * per size and waveform; drawing only reads [value] and clips, so progress never recomposes.
 */
@Composable
internal fun WaveformSeekbar(
    waveform: Waveform?,
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    onValueCommit: (Float) -> Unit,
    onValueCancel: () -> Unit,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    thumbColor: Color,
    isVisible: Boolean,
    trackEdgePadding: Dp,
    semanticsLabel: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    // Read only while drawing, so new colors leave the bar geometry in the draw cache alone.
    val latestActiveTrackColor by rememberUpdatedState(activeTrackColor)
    val latestInactiveTrackColor by rememberUpdatedState(inactiveTrackColor)
    val latestThumbColor by rememberUpdatedState(thumbColor)

    val density = LocalDensity.current
    val edgePaddingPx = with(density) { trackEdgePadding.coerceAtLeast(0.dp).toPx() }
    val barWidthPx = with(density) { WaveformBarWidth.toPx() }
    val barGapPx = with(density) { WaveformBarGap.toPx() }
    val playheadWidthPx = with(density) { PlayheadWidth.toPx() }

    val animationsEnabled by rememberUpdatedState(rememberSystemAnimationsEnabled())
    val revealSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val playheadSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    // A waveform present on first composition (player reopened) shows at once; later arrivals grow.
    val reveal = remember { Animatable(if (waveform != null) 1f else 0f) }
    var revealedWaveform by remember { mutableStateOf(waveform) }
    LaunchedEffect(waveform) {
        if (waveform == revealedWaveform) return@LaunchedEffect
        revealedWaveform = waveform
        when {
            waveform == null -> reveal.snapTo(0f)
            animationsEnabled -> {
                reveal.snapTo(0f)
                reveal.animateTo(1f, revealSpec)
            }
            else -> reveal.snapTo(1f)
        }
    }

    var isInteracting by remember { mutableStateOf(false) }
    val playheadAlpha = remember { Animatable(0f) }
    LaunchedEffect(isInteracting) {
        val target = if (isInteracting) 1f else 0f
        if (animationsEnabled) playheadAlpha.animateTo(target, playheadSpec) else playheadAlpha.snapTo(target)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(WaveformContainerHeight)
            .seekbarInput(
                value = value,
                enabled = enabled,
                edgePaddingPx = edgePaddingPx,
                semanticsLabel = semanticsLabel,
                focusColor = thumbColor,
                onValueChange = onValueChange,
                onValueCommit = onValueCommit,
                onValueCancel = onValueCancel,
                onInteractionChange = { isInteracting = it }
            )
            .drawWithCache {
                val trackStart = edgePaddingPx.coerceIn(0f, size.width / 2f)
                val trackWidth = (size.width - 2f * trackStart).coerceAtLeast(0f)
                val hasGeometry = trackWidth >= barWidthPx && size.height > 0f
                val barCount = if (hasGeometry) {
                    ((trackWidth + barGapPx) / (barWidthPx + barGapPx)).toInt().coerceAtLeast(1)
                } else {
                    0
                }
                val pitch = if (barCount > 1) (trackWidth - barWidthPx) / (barCount - 1) else 0f
                val levels = if (hasGeometry) waveform?.let { displayLevels(it.rms, barCount) } else null
                val minHeight = maxOf(barWidthPx, size.height * MinBarFraction)
                val barCorner = CornerRadius(barWidthPx / 2f)
                val bars = Path()
                var lastGrowth = Float.NaN
                val playheadCorner = CornerRadius(playheadWidthPx / 2f)
                onDrawBehind {
                    if (!isVisible || !hasGeometry) return@onDrawBehind
                    val growth = reveal.value
                    if (growth != lastGrowth) {
                        fillBarPath(
                            path = bars,
                            levels = levels,
                            growth = growth,
                            barCount = barCount,
                            pitch = pitch,
                            trackStart = trackStart,
                            height = size.height,
                            minHeight = minHeight,
                            barWidth = barWidthPx,
                            corner = barCorner
                        )
                        lastGrowth = growth
                    }
                    val playedX = trackStart + trackWidth * normalizedSeekValue(value())
                    drawPath(bars, latestInactiveTrackColor)
                    if (playedX > trackStart) {
                        clipRect(right = playedX) { drawPath(bars, latestActiveTrackColor) }
                    }
                    val alpha = playheadAlpha.value
                    if (alpha > 0f) {
                        drawRoundRect(
                            color = latestThumbColor,
                            alpha = alpha,
                            topLeft = Offset(playedX - playheadWidthPx / 2f, 0f),
                            size = Size(playheadWidthPx, size.height),
                            cornerRadius = playheadCorner
                        )
                    }
                }
            }
    )
}

/**
 * Reuses [path] to hold every bar: [barCount] bars of [barWidth] spread evenly across the track.
 * Heights come from the cached resampled [levels] scaled by [growth]; without levels every bar sits
 * at [minHeight].
 */
private fun fillBarPath(
    path: Path,
    levels: FloatArray?,
    growth: Float,
    barCount: Int,
    pitch: Float,
    trackStart: Float,
    height: Float,
    minHeight: Float,
    barWidth: Float,
    corner: CornerRadius
) {
    path.rewind()
    for (index in 0 until barCount) {
        val level = levels?.get(index)?.times(growth) ?: 0f
        // The expressive spring overshoots; keep bars inside the seek bar.
        val barHeight = (minHeight + (height - minHeight) * level).coerceIn(minHeight, height)
        val left = trackStart + pitch * index
        val top = (height - barHeight) / 2f
        path.addRoundRect(RoundRect(left, top, left + barWidth, top + barHeight, corner))
    }
}

/**
 * [rms] resampled to [barCount] bars, with the quietest [StretchQuantile] of bars moved to 0 and
 * the rest stretched to fill 0..1. Loudness-compressed masters sit near full scale for the whole
 * song; without the stretch every bar would be the same height.
 *
 * The stretch only applies as far as the track has dynamics: a steady track (its quiet bars close
 * to its loudest) has nothing to stretch, so its bars settle at [SteadyLevel] instead of filling
 * the seek bar as a solid block or collapsing to the placeholder's dots.
 */
internal fun displayLevels(rms: FloatArray, barCount: Int): FloatArray {
    val levels = WaveformAccumulator.resample(rms, barCount)
    if (levels.isEmpty()) return levels
    val sorted = levels.copyOf().also { it.sort() }
    val quiet = sorted[(sorted.size * StretchQuantile).toInt()]
    val loudest = sorted[sorted.lastIndex]
    if (loudest <= 0f) return levels
    val floor = quiet.coerceAtMost(MaxStretchFloor)
    // 0 for a steady track, 1 once its quiet bars sit FullContrastRange below its loudest.
    val contrast = ((loudest - quiet) / loudest / FullContrastRange).coerceIn(0f, 1f)
    for (index in levels.indices) {
        val stretched = ((levels[index] - floor) / (loudest - floor).coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
        levels[index] = SteadyLevel + (stretched - SteadyLevel) * contrast
    }
    return levels
}
