package com.pixel.player.presentation.components.subcomps

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import com.pixel.player.presentation.components.expressive.NowPlayingBars
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.size.Size
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.AutoScrollingText
import com.pixel.player.presentation.components.ShimmerBox
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.SwipeToQueueBox
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel

private val DefaultSongSurfaceShape = RoundedCornerShape(24.dp)
private val DefaultSongAlbumShape = RoundedCornerShape(10.dp)
private val SelectionBorderWidth = 2.5.dp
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
 * How far a row is into its two color changes. They run for every row they touch, so they are only
 * read while drawing: a row that changes does not recompose with every frame of it.
 */
@Stable
private class SongRowProgress(val highlight: State<Float>, val selection: State<Float>) {
    fun blend(resting: Color, highlighted: Color, selected: Color): Color {
        val highlightProgress = highlight.value
        val selectionProgress = selection.value
        val playing = if (highlightProgress <= IDLE) resting else lerpColor(resting, highlighted, highlightProgress)
        return if (selectionProgress <= IDLE) playing else lerpColor(playing, selected, selectionProgress)
    }

    companion object {
        const val IDLE = 0.001f
    }
}

/**
 * Morphs the corners of [base] into a fully rounded container as [progress] goes from 0 to 1, and
 * back to its own corners afterwards. Corner sizes are resolved for the size that is drawn, so
 * percent-based corners and any item height morph correctly. The clip and the backgrounds that use
 * this follow [progress] by themselves, because it is read when they ask for the outline.
 */
private class HighlightMorphShape(
    private val base: Shape,
    private val progress: State<Float>,
) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val fraction = progress.value
        if (fraction <= SongRowProgress.IDLE) return base.createOutline(size, layoutDirection, density)
        val corners = base as? CornerBasedShape ?: DefaultSongSurfaceShape
        val full = size.minDimension / 2f
        fun corner(cornerSize: CornerSize): CornerSize =
            CornerSize(lerpFloat(cornerSize.toPx(size, density), full, fraction))
        return corners.copy(
            topStart = corner(corners.topStart),
            topEnd = corner(corners.topEnd),
            bottomEnd = corner(corners.bottomEnd),
            bottomStart = corner(corners.bottomStart),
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
 * @param trackNumber Number in front of the title of a row without album art. 0 leaves its place
 * empty, so the titles of an album stay aligned; null shows no number at all
 * @param customShape Optional custom shape for the surface
 * @param isSelected Whether this item is selected in multi-selection mode
 * @param isSelectionMode Whether multi-selection mode is active
 * @param onLongPress Callback for long press gesture (activates selection)
 * @param supportingContent Takes the place of the artist under the title. Its color changes while
 * the row is drawn, like that of the artist
 * @param onSwipeToQueue Called when the row is swiped towards the end edge; null disables the swipe
 * @param onMoreOptionsClick Callback for more options button
 * @param onClick Callback for tap gesture
 */
@Composable
fun EnhancedSongListItem(
    modifier: Modifier = Modifier,
    song: Song,
    isPlaying: Boolean,
    isCurrentSong: Boolean = false,
    isLoading: Boolean = false,
    showAlbumArt: Boolean = true,
    albumArtSize: Dp = 50.dp,
    trackNumber: Int? = null,
    customShape: androidx.compose.ui.graphics.Shape? = null,
    containerColorOverride: Color? = null,
    isSelected: Boolean = false,
    selectionIndex: Int? = null,
    isSelectionMode: Boolean = false,
    showMoreOptionsButton: Boolean = true,
    supportingContent: (@Composable (color: ColorProducer) -> Unit)? = null,
    onLongPress: () -> Unit = {},
    onSwipeToQueue: (() -> Unit)? = null,
    onMoreOptionsClick: (Song) -> Unit,
    onClick: () -> Unit
) {
    // The tap detector below outlives recompositions: without these a row that shows another
    // song, or whose list changed, would keep calling the callbacks of its first touch.
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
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

    val highlightProgress = transition.animateFloat(
        transitionSpec = { tween(durationMillis = 400) },
        label = "highlightProgress"
    ) { state ->
        if (state.isHighlighted) 1f else 0f
    }
    val selectionProgress = transition.animateFloat(
        transitionSpec = { tween(durationMillis = 250) },
        label = "selectionProgress"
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

    val progress = remember(highlightProgress, selectionProgress) {
        SongRowProgress(highlightProgress, selectionProgress)
    }
    val showSelectionDecoration by remember(selectionProgress) {
        derivedStateOf { selectionProgress.value > SongRowProgress.IDLE }
    }

    val surfaceShape = remember(customShape, highlightProgress) {
        HighlightMorphShape(customShape ?: DefaultSongSurfaceShape, highlightProgress)
    }
    val albumShape = remember(highlightProgress) { HighlightMorphShape(DefaultSongAlbumShape, highlightProgress) }

    val colors = MaterialTheme.colorScheme
    val baseContainerColor = containerColorOverride ?: colors.surfaceContainerLow
    val contentColor = remember(progress, colors) {
        ColorProducer { progress.blend(colors.onSurface, colors.onPrimaryContainer, colors.onSecondaryContainer) }
    }

    if (isLoading) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = surfaceShape,
            color = baseContainerColor,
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
        onSwipe = onSwipeToQueue,
        modifier = modifier,
        // A swipe would fight the selection gestures.
        enabled = !isSelectionMode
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
                                currentOnLongPress()
                            } else {
                                currentOnClick()
                            }
                        },
                        onLongPress = {
                            currentOnLongPress()
                        }
                    )
                },
            shape = surfaceShape,
            // Painted by the row below, where the color can change without recomposing.
            color = Color.Transparent,
            contentColor = colors.onSurface,
        ) {
            Row(
                modifier = Modifier
                    .drawBehind {
                        drawRect(progress.blend(baseContainerColor, colors.primaryContainer, colors.secondaryContainer))
                    }
                    .then(
                        if (showSelectionDecoration) {
                            Modifier.drawWithContent {
                                drawContent()
                                val selection = selectionProgress.value
                                // The surface clips the outer half of the stroke.
                                drawOutline(
                                    outline = surfaceShape.createOutline(size, layoutDirection, this),
                                    color = colors.primary.copy(alpha = selection),
                                    style = Stroke(width = SelectionBorderWidth.toPx() * selection * 2f)
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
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
                                    .graphicsLayer { alpha = highlightProgress.value }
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
                                    .graphicsLayer { alpha = selectionProgress.value }
                                    .background(colors.primary.copy(alpha = 0.7f), albumShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selectionIndex != null && selectionIndex >= 0) {
                                    Text(
                                        text = selectionIndex.toString(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = stringResource(R.string.presentation_batch_g_list_cd_selected),
                                        tint = colors.onPrimary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                } else if (trackNumber != null) {
                    Text(
                        text = if (trackNumber > 0) trackNumber.toString() else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = { contentColor().copy(alpha = 0.7f) },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.widthIn(min = 24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                } else {
                    Spacer(modifier = Modifier.width(4.dp))
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                ) {
                    if (isHighlighted && !isSelectionMode) {
                        AutoScrollingText(
                            text = titleLabel(song.title),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = contentColor,
                            gradientEdgeColor = baseContainerColor,
                            canScroll = isPlaying
                        )

                    } else {
                        Text(
                            text = titleLabel(song.title),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            color = contentColor,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    if (supportingContent != null) {
                        supportingContent(remember(contentColor) { ColorProducer { contentColor().copy(alpha = 0.7f) } })
                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                        if (song.isExplicit) {
                            ExplicitBadge(tint = { contentColor().copy(alpha = 0.7f) })
                        }
                        Text(
                            text = artistLabel(song.displayArtist),
                            style = MaterialTheme.typography.bodyMedium,
                            color = { contentColor().copy(alpha = 0.7f) },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                
                // Rows with artwork show the bars on the artwork instead.
                val showPlayingIndicator = isCurrentSong && !isSelectionMode && !showAlbumArt
                val showTrailingAction = showMoreOptionsButton && !isSelectionMode

                if (showPlayingIndicator) {
                    NowPlayingBars(
                        isPlaying = isPlaying,
                        color = colors.onPrimaryContainer,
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
                            containerColor = Color.Transparent,
                            contentColor = colors.onSurface
                        ),
                        modifier = Modifier
                            .size(36.dp)
                            .drawBehind {
                                // The button reserves a larger touch target, which this layer spans too.
                                drawCircle(
                                    lerpColor(colors.surfaceContainerHigh, colors.onPrimaryContainer, highlightProgress.value),
                                    radius = 18.dp.toPx()
                                )
                            }
                    ) {
                        Icon(
                            painter = rememberVectorPainter(Icons.Rounded.MoreVert),
                            tint = { lerpColor(colors.onSurface, colors.primaryContainer, highlightProgress.value) },
                            contentDescription = stringResource(R.string.presentation_batch_g_list_cd_more_for_title, titleLabel(song.title)),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}
