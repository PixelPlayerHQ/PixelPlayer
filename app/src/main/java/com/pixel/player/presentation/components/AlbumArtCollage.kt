package com.pixel.player.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.size.Size
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.CollageMotion
import com.pixel.player.data.preferences.CollagePattern
import com.pixel.player.data.preferences.CollageSpacing
import com.pixel.player.presentation.components.collage.CollageLayouts
import com.pixel.player.presentation.components.collage.CollageStage
import com.pixel.player.presentation.components.collage.rate
import com.pixel.player.presentation.components.collage.rememberCollageClock
import com.pixel.player.presentation.utils.rememberSystemAnimationsEnabled
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.sin

@Stable
data class Config(
    val size: Dp,
    val width: Dp,
    val height: Dp,
    val align: Alignment,
    val rot: Float,
    val shape: Shape,
    val offsetX: Dp,
    val offsetY: Dp,
    val motion: ClassicMotion = ClassicMotion.None,
)

/**
 * How a piece of the classic collage moves. Every motion is measured from the piece's original
 * pose and is exactly zero at the start of the clock (and always while motion is off), so the
 * classic collage at rest is the same picture it always was.
 */
sealed interface ClassicMotion {
    data object None : ClassicMotion

    /** Rocks the whole piece by up to [degrees] either way around its own rotation. */
    data class Rock(val degrees: Float, val frequency: Float = 1f) : ClassicMotion

    /** Drifts the piece along a small figure of eight, at most [x] and [y] from where it sits. */
    data class Drift(val x: Dp, val y: Dp, val frequency: Float = 1f) : ClassicMotion

    /** Turns the shape's outline (not the artwork) at [degreesPerSecond] by rebuilding it per frame. */
    class Turn(val degreesPerSecond: Float, val shapeAt: (angle: Float) -> Shape) : ClassicMotion
}

/**
 * Up to six album covers in the Home "Your Mix" collage.
 *
 * [CollagePattern.CLASSIC] is the original hand-placed layout; every other pattern is a set of
 * Material 3 Expressive shapes that never touch (see `CollageLayouts`): round ones turn, others
 * rock, breathe or morph, and two patterns are grids that resize. Either way a touch only reaches
 * the shape it lands on.
 *
 * @param animateEntrance whether the pieces of a shape pattern fly in when the collage first shows.
 */
@Composable
fun AlbumArtCollage(
    songs: ImmutableList<Song>,
    modifier: Modifier = Modifier,
    height: Dp = 400.dp,
    padding: Dp = 0.dp,
    pattern: CollagePattern = CollagePattern.default,
    motion: CollageMotion = CollageMotion.default,
    spacing: CollageSpacing = CollageSpacing.default,
    animate: Boolean = true,
    animateEntrance: Boolean = true,
    onSongLongClick: ((Song) -> Unit)? = null,
    onSongClick: (Song) -> Unit,
) {
    val density = LocalDensity.current
    val songsToShow = remember(songs) {
        (songs.take(6) + List(6 - songs.size.coerceAtMost(6)) { null }).toImmutableList()
    }

    Box(modifier) {
        // An empty slot is simply not tappable; its tonal shape keeps the pattern whole.
        CollageContent(
            pattern = pattern,
            motion = motion,
            spacing = spacing,
            height = height,
            padding = padding,
            animate = animate,
            animateEntrance = animateEntrance,
            onSlotClick = { index -> songsToShow.getOrNull(index)?.let(onSongClick) },
            onSlotLongClick = onSongLongClick?.let { longClick ->
                { index -> songsToShow.getOrNull(index)?.let(longClick) }
            },
            longClickLabel = stringResource(R.string.presentation_batch_b_more_options),
            slotDescription = { index -> songsToShow.getOrNull(index)?.title },
        ) { index, longestEdge ->
            songsToShow.getOrNull(index)?.let { song ->
                SmartImage(
                    model = song.albumArtUriString,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    targetSize = collageArtworkSize(with(density) { longestEdge.toPx() }),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (songs.isEmpty()) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.rounded_music_note_24),
                    contentDescription = null,
                    modifier = Modifier.size(100.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                )
            }
        }
    }
}

/** Few sizes, so a cover keeps its decoded bitmap when the pattern or the spacing changes. */
private val CollageArtworkSizesPx = intArrayOf(256, 512, 768)

private fun collageArtworkSize(longestEdgePx: Float): Size {
    val sizePx = CollageArtworkSizesPx.firstOrNull { it >= longestEdgePx } ?: CollageArtworkSizesPx.last()
    return Size(sizePx, sizePx)
}

/**
 * The collage itself: the layout, its motion and the touch handling, with the content of each
 * piece left to [slotContent]. Home fills the pieces with album art and the settings preview
 * with placeholders, so both draw exactly the same thing at the same proportions.
 *
 * Motion follows [motion] and stops entirely while the system's animations are off.
 *
 * @param slotDescription names a piece for screen readers; a piece without a name is empty and
 *   takes no touches.
 * @param slotContent fills a piece, given its index and the longest edge it is ever drawn at.
 */
@Composable
internal fun CollageContent(
    pattern: CollagePattern,
    motion: CollageMotion,
    spacing: CollageSpacing,
    height: Dp,
    padding: Dp,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    animateEntrance: Boolean = true,
    onSlotClick: ((Int) -> Unit)? = null,
    onSlotLongClick: ((Int) -> Unit)? = null,
    longClickLabel: String? = null,
    slotDescription: (Int) -> String? = { null },
    slotContent: @Composable (index: Int, longestEdge: Dp) -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .padding(padding)
    ) {
        val animationsEnabled = rememberSystemAnimationsEnabled()
        val rate = if (animationsEnabled) motion.rate() else 0f
        val clock = rememberCollageClock(running = animate && rate > 0f)
        if (pattern.isShapePattern) {
            val layout = remember(pattern) { CollageLayouts.layoutFor(pattern) }
            CollageStage(
                layout = layout,
                spacing = spacing,
                rate = rate,
                clock = clock,
                animateEntrance = animateEntrance && animationsEnabled,
                modifier = Modifier.matchParentSize(),
                onSlotClick = onSlotClick,
                onSlotLongClick = onSlotLongClick,
                longClickLabel = longClickLabel,
                slotDescription = slotDescription,
                slotContent = slotContent,
            )
        } else {
            ClassicCollage(
                height = height,
                clock = clock,
                rate = rate,
                modifier = Modifier.matchParentSize(),
                onSlotClick = onSlotClick,
                onSlotLongClick = onSlotLongClick,
                longClickLabel = longClickLabel,
                slotDescription = slotDescription,
                slotContent = slotContent,
            )
        }
    }
}

/**
 * The original collage: hand-placed shapes in two groups (top and bottom) so the groups don't
 * stack. Each piece clips *before* it takes touches, so it only answers where it is actually
 * drawn instead of in its whole rectangle.
 */
@Composable
private fun ClassicCollage(
    height: Dp,
    clock: () -> Float,
    rate: Float,
    modifier: Modifier = Modifier,
    onSlotClick: ((Int) -> Unit)?,
    onSlotLongClick: ((Int) -> Unit)?,
    longClickLabel: String?,
    slotDescription: (Int) -> String?,
    slotContent: @Composable (index: Int, longestEdge: Dp) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val boxMaxHeight = maxHeight
        val shapeConfigs = remember(boxMaxHeight, height) {
            classicCollageConfigs(minOf(300.dp, height), boxMaxHeight)
        }
        val (topConfigs, bottomConfigs) = shapeConfigs.take(3) to shapeConfigs.drop(3)
        val surface = MaterialTheme.colorScheme.surfaceContainerHigh

        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(boxMaxHeight * 0.6f)) {
                topConfigs.forEachIndexed { idx, cfg ->
                    ClassicPiece(idx, cfg, surface, clock, rate, onSlotClick, onSlotLongClick, longClickLabel, slotDescription(idx), slotContent)
                }
            }
            Box(Modifier.fillMaxWidth().height(boxMaxHeight * 0.4f)) {
                bottomConfigs.forEachIndexed { j, cfg ->
                    ClassicPiece(j + 3, cfg, null, clock, rate, onSlotClick, onSlotLongClick, longClickLabel, slotDescription(j + 3), slotContent)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.ClassicPiece(
    index: Int,
    cfg: Config,
    backdrop: Color?,
    clock: () -> Float,
    rate: Float,
    onSlotClick: ((Int) -> Unit)?,
    onSlotLongClick: ((Int) -> Unit)?,
    longClickLabel: String?,
    description: String?,
    slotContent: @Composable (index: Int, longestEdge: Dp) -> Unit,
) {
    val motion = cfg.motion
    // Cycles of this piece's motion; 0 while motion is off, which leaves the original pose.
    val cycle: () -> Float = { clock() * rate / CollageLayouts.CYCLE_SECONDS }
    val twoPi = 2f * Math.PI.toFloat()
    Box(
        modifier = Modifier
            .size(cfg.width, cfg.height)
            .align(cfg.align)
            .offset(cfg.offsetX, cfg.offsetY)
            .graphicsLayer {
                when (motion) {
                    is ClassicMotion.Rock -> {
                        rotationZ = cfg.rot + motion.degrees * sin(twoPi * cycle() * motion.frequency)
                    }
                    is ClassicMotion.Drift -> {
                        rotationZ = cfg.rot
                        val c = cycle() * motion.frequency
                        translationX = motion.x.toPx() * sin(twoPi * c)
                        translationY = motion.y.toPx() * sin(2f * twoPi * c)
                    }
                    else -> rotationZ = cfg.rot
                }
            }
            // Clip first: touches are tested against the clip's outline, so the click below
            // never reaches past the shape's own silhouette into a neighbour's.
            .then(
                if (motion is ClassicMotion.Turn) {
                    Modifier.graphicsLayer {
                        shape = motion.shapeAt((clock() * rate * motion.degreesPerSecond) % 360f)
                        clip = true
                    }
                } else {
                    Modifier.clip(cfg.shape)
                }
            )
            .then(
                if (onSlotClick != null && description != null) {
                    Modifier
                        .semantics { contentDescription = description }
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onLongClickLabel = longClickLabel,
                            onLongClick = onSlotLongClick?.let { { it(index) } },
                        ) { onSlotClick(index) }
                } else {
                    Modifier
                }
            )
            .then(if (backdrop != null) Modifier.background(backdrop) else Modifier)
    ) {
        slotContent(index, maxOf(cfg.width, cfg.height))
    }
}
