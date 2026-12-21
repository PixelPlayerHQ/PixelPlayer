package com.lostf1sh.pixelplayeross.presentation.components.subcomps

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import com.lostf1sh.pixelplayeross.presentation.components.expressive.NowPlayingBars
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import coil.size.Size
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.presentation.components.AutoScrollingText
import com.lostf1sh.pixelplayeross.presentation.components.ShimmerBox
import androidx.compose.ui.res.stringResource
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.presentation.components.SmartImage
import com.lostf1sh.pixelplayeross.presentation.components.SwipeToQueueBox

private val DefaultSongSurfaceShape = RoundedCornerShape(24.dp)
private val HighlightedSongSurfaceShape = RoundedCornerShape(50.dp)
private val DefaultSongAlbumShape = RoundedCornerShape(10.dp)
private val HighlightedSongAlbumShape = RoundedCornerShape(50.dp)
private val SongLoadingShimmerShape = RoundedCornerShape(4.dp)

@Immutable
private data class EnhancedSongAnimationTarget(
    val isHighlighted: Boolean = false,
    val isSelected: Boolean = false
)

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float {
    return start + (stop - start) * fraction
}

/**
 * Morphs the corners of a segmented [base] shape into a fully rounded container as
 * [progress] goes from 0 to 1. Corner sizes are resolved per-measure, so percent-based
 * corners and any item height morph correctly.
 */
private class HighlightMorphShape(
    private val base: CornerBasedShape,
    private val progress: Float,
) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val full = size.minDimension / 2f
        fun corner(cornerSize: CornerSize): CornerSize =
            CornerSize(lerpFloat(cornerSize.toPx(size, density), full, progress))
        return base.copy(
            topStart = corner(base.topStart),
            topEnd = corner(base.topEnd),
            bottomEnd = corner(base.bottomEnd),
            bottomStart = corner(base.bottomStart),
        ).createOutline(size, layoutDirection, density)
    }
}

/**
 * Enhanced song list item with multi-selection support.
 * 
 * @param song The song to display
 * @param isPlaying Whether this song is currently playing
 * @param isCurrentSong Whether this is the current song in the queue (may be paused)
 * @param isLoading Whether to show loading shimmer state
 * @param showAlbumArt Whether to show the album art
 * @param albumArtSize Size of the album art thumbnail when shown
 * @param customShape Optional custom shape for the surface
 * @param isSelected Whether this item is selected in multi-selection mode
 * @param isSelectionMode Whether multi-selection mode is active
 * @param onLongPress Callback for long press gesture (activates selection)
 * @param onSwipeToQueue Called when the row is swiped towards the end edge; null disables the swipe
 * @param onMoreOptionsClick Callback for more options button
 * @param onClick Callback for tap gesture
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnhancedSongListItem(
    modifier: Modifier = Modifier,
    song: Song,
    isPlaying: Boolean,
    isCurrentSong: Boolean = false,
    isLoading: Boolean = false,
    showAlbumArt: Boolean = true,
    albumArtSize: Dp = 50.dp,
    customShape: androidx.compose.ui.graphics.Shape? = null,
    containerColorOverride: Color? = null,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    isSelectionMode: Boolean = false,
    showMoreOptionsButton: Boolean = true,
    onLongPress: () -> Unit = {},
    onSwipeToQueue: (() -> Unit)? = null,
    onMoreOptionsClick: (Song) -> Unit,
    onClick: () -> Unit
) {
    val albumArtTargetSizePx = with(LocalDensity.current) { albumArtSize.roundToPx() }
    val albumArtTargetSize = remember(albumArtTargetSizePx) { Size(albumArtTargetSizePx, albumArtTargetSizePx) }
    val isHighlighted = isCurrentSong && !isLoading
    val transition = updateTransition(
        targetState = EnhancedSongAnimationTarget(
            isHighlighted = isHighlighted,
            isSelected = isSelected
        ),
        label = "EnhancedSongListItemTransition"
    )

    val highlightProgress by transition.animateFloat(
        transitionSpec = { tween(durationMillis = 400) },
        label = "highlightProgress"
    ) { state ->
        if (state.isHighlighted) 1f else 0f
    }
    val selectionVisualProgress by transition.animateFloat(
        transitionSpec = { tween(durationMillis = 250) },
        label = "selectionVisualProgress"
    ) { state ->
        if (state.isSelected) 1f else 0f
    }
    val selectionScaleProgressState = transition.animateFloat(
        transitionSpec = {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            )
        },
        label = "selectionScaleProgress"
    ) { state ->
        if (state.isSelected) 1f else 0f
    }

    val isIdleHighlight = highlightProgress <= 0.001f
    val isFullHighlight = highlightProgress >= 0.999f
    val showSelectionDecoration = selectionVisualProgress > 0.001f

    val surfaceShape = remember(customShape, highlightProgress, isIdleHighlight, isFullHighlight, isHighlighted) {
        when {
            customShape == null -> when {
                isIdleHighlight -> DefaultSongSurfaceShape
                isFullHighlight -> HighlightedSongSurfaceShape
                else -> RoundedCornerShape(lerpDp(24.dp, 50.dp, highlightProgress))
            }
            // Segmented list corners relax towards a fully rounded container while the
            // song is highlighted, and return to the segment's own corners afterwards.
            customShape is CornerBasedShape && isIdleHighlight -> customShape
            customShape is CornerBasedShape && isFullHighlight -> CircleShape
            customShape is CornerBasedShape -> HighlightMorphShape(customShape, highlightProgress)
            isHighlighted -> if (isFullHighlight) HighlightedSongSurfaceShape else RoundedCornerShape(lerpDp(24.dp, 50.dp, highlightProgress))
            else -> customShape
        }
    }

    val albumShape = remember(highlightProgress, isIdleHighlight, isFullHighlight) {
        when {
            isIdleHighlight -> DefaultSongAlbumShape
            isFullHighlight -> HighlightedSongAlbumShape
            else -> RoundedCornerShape(lerpDp(10.dp, 50.dp, highlightProgress))
        }
    }

    val colors = MaterialTheme.colorScheme
    val baseContainerColor = containerColorOverride ?: colors.surfaceContainerLow
    val baseContentColor = colors.onSurface

    val containerColor = if (isIdleHighlight && !showSelectionDecoration) {
        baseContainerColor
    } else {
        val playbackContainerColor = if (isIdleHighlight) {
            baseContainerColor
        } else {
            lerpColor(baseContainerColor, colors.primaryContainer, highlightProgress)
        }
        if (showSelectionDecoration) {
            lerpColor(playbackContainerColor, colors.secondaryContainer, selectionVisualProgress)
        } else {
            playbackContainerColor
        }
    }

    val contentColor = if (isIdleHighlight && !showSelectionDecoration) {
        baseContentColor
    } else {
        val playbackContentColor = if (isIdleHighlight) {
            baseContentColor
        } else {
            lerpColor(baseContentColor, colors.onPrimaryContainer, highlightProgress)
        }
        if (showSelectionDecoration) {
            lerpColor(playbackContentColor, colors.onSecondaryContainer, selectionVisualProgress)
        } else {
            playbackContentColor
        }
    }

    val mvContainerColor = if (isIdleHighlight) colors.onSurface else lerpColor(colors.onSurface, colors.primaryContainer, highlightProgress)
    val mvContentColor = if (isIdleHighlight) colors.surfaceContainerHigh else lerpColor(colors.surfaceContainerHigh, colors.onPrimaryContainer, highlightProgress)
    val selectionBorderWidth = if (showSelectionDecoration) lerpDp(0.dp, 2.5.dp, selectionVisualProgress) else 0.dp
    val selectionBorderColor = if (showSelectionDecoration) {
        lerpColor(colors.primary.copy(alpha = 0f), colors.primary, selectionVisualProgress)
    } else {
        Color.Transparent
    }
    val selectionOverlayColor = if (showSelectionDecoration) {
        lerpColor(Color.Transparent, colors.primary.copy(alpha = 0.7f), selectionVisualProgress)
    } else {
        Color.Transparent
    }
    val selectionOverlayContentColor = if (showSelectionDecoration) {
        lerpColor(Color.Transparent, colors.onPrimary, selectionVisualProgress)
    } else {
        Color.Transparent
    }

    if (isLoading) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = surfaceShape,
            color = containerColorOverride ?: colors.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if(showAlbumArt) {
                    ShimmerBox(
                        modifier = Modifier
                            .size(albumArtSize)
                            .clip(CircleShape)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }
                
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = if(showAlbumArt) 0.dp else 4.dp)
                ) {
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .height(20.dp)
                            .clip(SongLoadingShimmerShape)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.5f)
                            .height(16.dp)
                            .clip(SongLoadingShimmerShape)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.3f)
                            .height(16.dp)
                            .clip(SongLoadingShimmerShape)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                ShimmerBox(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                )
            }
        }
    } else SwipeToQueueBox(
        // A swipe would fight the selection gestures.
        onSwipe = onSwipeToQueue?.takeUnless { isSelectionMode },
        modifier = modifier
    ) { rowModifier ->
        Surface(
            modifier = rowModifier
                .fillMaxWidth()
                .then(
                    if (isSelectionMode || showSelectionDecoration) {
                        Modifier.graphicsLayer {
                            val s = lerpFloat(1f, 0.98f, selectionScaleProgressState.value)
                            scaleX = s
                            scaleY = s
                        }
                    } else {
                        Modifier
                    }
                )
                .then(
                    if (showSelectionDecoration) {
                        Modifier.border(
                            width = selectionBorderWidth,
                            color = selectionBorderColor,
                            shape = surfaceShape
                        )
                    } else {
                        Modifier
                    }
                )
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    if (isSelectionMode) selected = isSelected
                    onClick {
                        if (isSelectionMode) {
                            onLongPress()
                        } else {
                            onClick()
                        }
                        true
                    }
                    onLongClick { onLongPress(); true }
                }
                .pointerInput(isSelectionMode) {
                    detectTapGestures(
                        onTap = {
                            if (isSelectionMode) {
                                onLongPress()
                            } else {
                                onClick()
                            }
                        },
                        onLongPress = {
                            onLongPress()
                        }
                    )
                },
            shape = surfaceShape,
            color = containerColor,
            // The animated container is rarely an exact theme colour, so the default
            // contentColorFor() would fall back to the parent's LocalContentColor.
            contentColor = contentColor,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showAlbumArt) {
                    Box(
                        modifier = Modifier
                            .size(albumArtSize)
                            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                    ) {
                        SmartImage(
                            model = song.albumArtUriString,
                            contentDescription = null,
                            shape = albumShape,
                            targetSize = albumArtTargetSize,
                            modifier = Modifier.fillMaxSize()
                        )

                        // The playing row trades its artwork for equalizer bars; only this row
                        // ever animates, and pausing freezes the bars.
                        if (isCurrentSong && !isSelectionMode) {
                            val nowPlayingDescription = stringResource(R.string.library_m3e_now_playing)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = highlightProgress }
                                    .background(colors.primary.copy(alpha = 0.78f), albumShape)
                                    .semantics { contentDescription = nowPlayingDescription },
                                contentAlignment = Alignment.Center
                            ) {
                                NowPlayingBars(
                                    isPlaying = isPlaying,
                                    color = colors.onPrimary,
                                    modifier = Modifier.size(albumArtSize * 0.42f)
                                )
                            }
                        }

                        if (showSelectionDecoration) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        color = selectionOverlayColor,
                                        shape = albumShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selectionIndex != null && selectionIndex >= 0) {
                                    Text(
                                        text = selectionIndex.toString(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = selectionOverlayContentColor
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = stringResource(R.string.presentation_batch_g_list_cd_selected),
                                        tint = selectionOverlayContentColor,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                } else {
                    Spacer(modifier = Modifier.width(4.dp))
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                ) {
                    if (isHighlighted && !isSelectionMode) {
                        AutoScrollingText(
                            text = song.title,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            gradientEdgeColor = containerColor,
                            canScroll = isPlaying
                        )

                    } else {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            color = contentColor,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = song.displayArtist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                
                // Rows with artwork show the bars on the artwork instead.
                val showPlayingIndicator = isCurrentSong && !isSelectionMode && !showAlbumArt
                val showTrailingAction = showMoreOptionsButton && !isSelectionMode

                if (showPlayingIndicator) {
                    NowPlayingBars(
                        isPlaying = isPlaying,
                        color = contentColor,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .size(width = 18.dp, height = 16.dp)
                    )
                }

                if (showPlayingIndicator || showTrailingAction) {
                    Spacer(modifier = Modifier.width(12.dp))
                }

                if (showTrailingAction) {
                    FilledIconButton(
                        onClick = { onMoreOptionsClick(song) },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = mvContentColor,
                            contentColor = mvContainerColor
                        ),
                        modifier = Modifier
                            .size(36.dp)
                            .padding(end = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.presentation_batch_g_list_cd_more_for_title, song.title),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}
