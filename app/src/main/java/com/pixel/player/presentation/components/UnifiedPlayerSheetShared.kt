@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.pixel.player.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularWavyProgressIndicator
import com.pixel.player.presentation.components.player.PlayPauseMorphButton
import com.pixel.player.presentation.components.player.SecondaryOnPrimaryContainerAlpha
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.MiniPlayerProgressStyle
import com.pixel.player.data.preferences.PlayPauseShapeStyle
import com.pixel.player.presentation.components.player.currentChapterName
import com.pixel.player.presentation.components.scoped.animatePlayerColorAsState
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel
import kotlin.math.roundToInt

internal val LocalMaterialTheme = compositionLocalOf<ColorScheme> { error("No ColorScheme provided") }

val MiniPlayerHeight = 64.dp
const val ANIMATION_DURATION_MS = 255
val MiniPlayerBottomSpacer = 8.dp

@Composable
fun getNavigationBarHeight(): Dp {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    return sanitizeNavigationBarBottomInset(insets.calculateBottomPadding())
}

@Composable
internal fun MiniPlayerContentInternal(
    song: Song,
    isPlaying: Boolean,
    isOutputConnecting: Boolean,
    isPreparingPlayback: Boolean,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    canScroll: Boolean = true,
    progressStyle: MiniPlayerProgressStyle = MiniPlayerProgressStyle.OFF,
    progressFractionProvider: () -> Float = { 0f },
    playPauseShapeStyle: PlayPauseShapeStyle = PlayPauseShapeStyle.DEFAULT,
    isVisible: Boolean = true,
    dockProgress: () -> Float = NoNavBarDock
) {
    val hapticFeedback = LocalHapticFeedback.current
    val controlsEnabled = !isOutputConnecting && !isPreparingPlayback

    val previousInteraction = remember { MutableInteractionSource() }
    val nextInteraction = remember { MutableInteractionSource() }
    val miniPlayerIndication = remember { ripple(bounded = false) }
    val progressColor = LocalMaterialTheme.current.primary
    val progressFillColor = progressColor.copy(alpha = 0.16f)
    val progressTrackColor = LocalMaterialTheme.current.onPrimaryContainer.copy(alpha = 0.14f)
    val skipButtonColor = animatePlayerColorAsState(LocalMaterialTheme.current.onPrimary)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(MiniPlayerHeight)
            // Progress is read only while drawing: a position tick redraws the mini player
            // without recomposing or relaying it out.
            .then(
                when (progressStyle) {
                    MiniPlayerProgressStyle.FILL -> Modifier.drawBehind {
                        drawProgressFill(progressFractionProvider(), progressFillColor)
                    }
                    MiniPlayerProgressStyle.LINE -> Modifier.drawBehind {
                        drawProgressLine(progressFractionProvider(), progressColor, progressTrackColor)
                    }
                    MiniPlayerProgressStyle.RING, MiniPlayerProgressStyle.OFF -> Modifier
                }
            )
            .padding(start = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val albumArtModel = song.albumArtUriString?.takeIf { it.isNotBlank() }
        Box(
            modifier = if (progressStyle == MiniPlayerProgressStyle.RING) {
                Modifier.drawWithCache {
                    val strokeWidth = MiniPlayerProgressRingStroke.toPx()
                    val diameter = size.minDimension + (MiniPlayerProgressRingGap.toPx() + strokeWidth / 2f) * 2f
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    val arcSize = GeometrySize(diameter, diameter)
                    val trackStroke = Stroke(strokeWidth)
                    val activeStroke = Stroke(strokeWidth, cap = StrokeCap.Round)
                    onDrawBehind {
                        drawArc(trackColor = progressTrackColor, startAngle = 0f, sweepAngle = 360f, topLeft = topLeft, arcSize = arcSize, stroke = trackStroke)
                        val sweep = 360f * progressFractionProvider().coerceIn(0f, 1f)
                        if (sweep > 0f) {
                            drawArc(
                                color = progressColor,
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = activeStroke
                            )
                        }
                    }
                }
            } else {
                Modifier
            },
            contentAlignment = Alignment.Center
        ) {
            key(song.id) {
                SmartImage(
                    model = albumArtModel,
                    contentDescription = stringResource(R.string.cd_album_art_for_title, song.title),
                    shape = CircleShape,
                    targetSize = Size(150, 150),
                    modifier = Modifier.size(44.dp)
                )
            }
            if (isOutputConnecting) {
                LoadingIndicator(
                    modifier = Modifier.size(24.dp),
                    color = LocalMaterialTheme.current.onPrimaryContainer
                )
            } else if (isPreparingPlayback) {
                CircularWavyProgressIndicator(modifier = Modifier.size(24.dp))
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            val typography = MaterialTheme.typography
            val fontFamily = RoundedSans
            val onPrimaryContainer = LocalMaterialTheme.current.onPrimaryContainer
            val titleStyle = remember(typography, fontFamily, onPrimaryContainer) {
                typography.titleSmall.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                    fontFamily = fontFamily,
                    color = onPrimaryContainer
                )
            }
            val artistStyle = remember(typography, fontFamily, onPrimaryContainer) {
                typography.bodySmall.copy(
                    fontSize = 13.sp,
                    letterSpacing = 0.sp,
                    fontFamily = fontFamily,
                    color = onPrimaryContainer.copy(alpha = SecondaryOnPrimaryContainerAlpha)
                )
            }

            AutoScrollingText(
                text = when {
                    isOutputConnecting -> stringResource(R.string.mini_player_connecting_device)
                    isPreparingPlayback -> stringResource(R.string.mini_player_preparing_playback)
                    else -> titleLabel(song.title)
                },
                style = titleStyle,
                gradientEdgeColor = LocalMaterialTheme.current.primaryContainer,
                canScroll = canScroll
            )
            AutoScrollingText(
                text = if (isPreparingPlayback) {
                    stringResource(R.string.mini_player_loading_audio)
                } else {
                    currentChapterName(song.id) ?: artistLabel(song.displayArtist)
                },
                style = artistStyle,
                gradientEdgeColor = LocalMaterialTheme.current.primaryContainer,
                canScroll = canScroll
            )
        }
        Spacer(modifier = Modifier.width(8.dp))

        // Media transport controls stay left-to-right in RTL locales.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .foldAway(dockProgress)
                        .size(MiniPlayerButtonSize)
                        .pressMorphClip(
                            interactionSource = previousInteraction,
                            restCorner = MiniPlayerButtonSize / 2,
                            pressedCorner = MiniPlayerButtonPressedCorner
                        )
                        .drawBehind { drawRect(skipButtonColor.value) }
                        .clickable(
                            interactionSource = previousInteraction,
                            indication = miniPlayerIndication,
                            enabled = controlsEnabled
                        ) {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            onPrevious()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.previous_track),
                        tint = LocalMaterialTheme.current.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.foldAway(dockProgress).width(8.dp))

                PlayPauseMorphButton(
                    isPlaying = isPlaying,
                    onClick = {
                        hapticFeedback.performHapticFeedback(
                            if (isPlaying) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                        )
                        onPlayPause()
                    },
                    containerColor = LocalMaterialTheme.current.primary,
                    contentColor = LocalMaterialTheme.current.onPrimary,
                    iconSize = 22.dp,
                    shapeStyle = playPauseShapeStyle,
                    // A song that is still loading can be paused already.
                    enabled = !isOutputConnecting,
                    spinAllowed = isVisible,
                    modifier = Modifier.size(MiniPlayerButtonSize)
                )

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .size(MiniPlayerButtonSize)
                        .pressMorphClip(
                            interactionSource = nextInteraction,
                            restCorner = MiniPlayerButtonSize / 2,
                            pressedCorner = MiniPlayerButtonPressedCorner
                        )
                        .drawBehind { drawRect(skipButtonColor.value) }
                        .clickable(
                            interactionSource = nextInteraction,
                            indication = miniPlayerIndication,
                            enabled = controlsEnabled
                        ) {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            onNext()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.next_track),
                        tint = LocalMaterialTheme.current.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * Gives the content's width away and fades it as [progress] goes from 0 to 1. Beside a collapsed
 * navigation bar the mini player needs that room for the title.
 */
private fun Modifier.foldAway(progress: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val shown = (1f - progress()).coerceIn(0f, 1f)
    layout((placeable.width * shown).roundToInt(), placeable.height) {
        if (shown == 1f) {
            placeable.place(0, 0)
        } else if (shown > 0f) {
            placeable.placeWithLayer(0, 0) { alpha = shown * shown }
        }
    }
}

private fun DrawScope.progressWidth(fraction: Float): Float = size.width * fraction.coerceIn(0f, 1f)

/** Tonal fill growing from the start edge behind the mini player content. */
private fun DrawScope.drawProgressFill(fraction: Float, color: Color) {
    val width = progressWidth(fraction)
    if (width <= 0f) return
    val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
    drawRect(color = color, topLeft = Offset(left, 0f), size = GeometrySize(width, size.height))
}

/** Thin rounded progress line inset along the bottom edge. */
private fun DrawScope.drawProgressLine(fraction: Float, color: Color, trackColor: Color) {
    val thickness = MiniPlayerProgressLineThickness.toPx()
    val inset = MiniPlayerProgressLineInset.toPx()
    val trackWidth = (size.width - inset * 2f).coerceAtLeast(0f)
    val top = size.height - thickness - MiniPlayerProgressLineBottomGap.toPx()
    val radius = CornerRadius(thickness / 2f)
    drawRoundRect(trackColor, Offset(inset, top), GeometrySize(trackWidth, thickness), radius)
    val width = trackWidth * fraction.coerceIn(0f, 1f)
    if (width <= 0f) return
    val left = if (layoutDirection == LayoutDirection.Rtl) inset + trackWidth - width else inset
    drawRoundRect(color, Offset(left, top), GeometrySize(width, thickness), radius)
}

/** Draws the circular track ring behind the artwork with a pre-allocated [Stroke]. */
private fun DrawScope.drawArc(
    trackColor: Color,
    startAngle: Float,
    sweepAngle: Float,
    topLeft: Offset,
    arcSize: GeometrySize,
    stroke: Stroke
) {
    drawArc(
        color = trackColor,
        startAngle = startAngle,
        sweepAngle = sweepAngle,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = stroke
    )
}

private val MiniPlayerButtonSize = 36.dp
private val MiniPlayerButtonPressedCorner = 10.dp
private val MiniPlayerProgressLineThickness = 3.dp
private val MiniPlayerProgressLineInset = 14.dp
private val MiniPlayerProgressLineBottomGap = 3.dp
private val MiniPlayerProgressRingStroke = 2.5.dp
private val MiniPlayerProgressRingGap = 2.5.dp
