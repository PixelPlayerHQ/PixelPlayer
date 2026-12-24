package com.pixel.player.presentation.components.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.toPath
import androidx.graphics.shapes.transformed
import com.pixel.player.data.preferences.PlayPauseShapeStyle
import com.pixel.player.presentation.components.scoped.animatePlayerColorAsState
import com.pixel.player.presentation.utils.advanceOnDecorativeFrames
import com.pixel.player.presentation.utils.rememberSystemAnimationsEnabled
import com.pixel.player.presentation.utils.withDecorativeFrames
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Play/pause button whose container changes shape with the playback state, like the Android 16
 * media controls: a pill while paused, a rounded square (or a Material cookie) while playing.
 *
 * The morph and the optional cookie spin are read only inside [graphicsLayer], so neither
 * recomposes nor relayouts the button; an outline is rebuilt only while the morph runs.
 *
 * @param spinAllowed whether the caller is on screen; the cookie spins only then, only for
 * [PlayPauseShapeStyle.SPINNING_COOKIE], and never while system animations are off.
 */
@Composable
internal fun PlayPauseMorphButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    iconSize: Dp,
    shapeStyle: PlayPauseShapeStyle,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    spinAllowed: Boolean = false,
    interactionSource: MutableInteractionSource? = null
) {
    val shapes = remember(shapeStyle) { PlayPauseMorphShapes(shapeStyle) }
    val progress = animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "playPauseContainerMorph"
    )
    val spins = shapeStyle == PlayPauseShapeStyle.SPINNING_COOKIE &&
        spinAllowed &&
        isPlaying &&
        rememberSystemAnimationsEnabled()
    val spinAngle = rememberCookieSpinAngle(spins)
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val animatedContainerColor = animatePlayerColorAsState(containerColor)

    Box(
        modifier = modifier.clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick
        ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val fraction = progress.value
                    shape = shapes.shapeAt(fraction)
                    clip = true
                    // Weighted by the morph so a pill never turns; the cookie's 9-fold symmetry
                    // hides the wrap from one lobe to the next.
                    rotationZ = spinAngle.floatValue * fraction.coerceIn(0f, 1f)
                }
                .drawBehind { drawRect(animatedContainerColor.value) }
                .indication(interaction, ripple())
        )
        MorphingPlayPauseIcon(
            isPlaying = isPlaying,
            tint = contentColor,
            size = iconSize
        )
    }
}

/** Angle within one cookie lobe; turns slowly while [spinning], else eases forward and rests. */
@Composable
private fun rememberCookieSpinAngle(spinning: Boolean): FloatState {
    val angle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        if (spinning) {
            advanceOnDecorativeFrames { elapsedNanos ->
                val step = elapsedNanos / 1_000_000f / SPIN_MS_PER_LOBE * COOKIE_LOBE_DEGREES
                angle.floatValue = (angle.floatValue + step) % COOKIE_LOBE_DEGREES
                true
            }
        } else if (angle.floatValue != 0f) {
            withDecorativeFrames {
                animate(
                    initialValue = angle.floatValue,
                    targetValue = COOKIE_LOBE_DEGREES,
                    animationSpec = spring(stiffness = Spring.StiffnessVeryLow)
                ) { value, _ -> angle.floatValue = value }
            }
            angle.floatValue = 0f
        }
    }
    return angle
}

/**
 * Outlines for every in-between state of one style. Morphs are built in a box of height 1 and
 * the button's aspect ratio (quantised, so a press squish reuses a handful of them); the playing
 * cookie stays square and centred so it can turn in place.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal class PlayPauseMorphShapes(private val style: PlayPauseShapeStyle) {
    private val morphs = HashMap<Int, Morph>()
    internal val scratchMatrix = android.graphics.Matrix()

    /**
     * Shared by every in-between frame. The layer copies a path when it takes an outline and
     * compares generic outlines by identity, so a new [Outline] around the rewritten path is
     * enough for it to notice the change.
     */
    internal val morphPath = android.graphics.Path()
    internal val morphComposePath = morphPath.asComposePath()
    private val pausedShape: Shape = MorphFrameShape(this, 0f, cacheRestingOutline = true)
    private val playingShape: Shape = MorphFrameShape(this, 1f, cacheRestingOutline = true)

    /** Resting states return shared instances so their outline stays cached. */
    fun shapeAt(progress: Float): Shape = when (progress) {
        0f -> pausedShape
        1f -> playingShape
        else -> MorphFrameShape(this, progress, cacheRestingOutline = false)
    }

    fun morphFor(aspectKey: Int): Morph = morphs.getOrPut(aspectKey) {
        val aspect = aspectKey / ASPECT_STEPS
        val pill = RoundedPolygon.rectangle(
            width = aspect,
            height = 1f,
            rounding = CornerRounding(0.5f),
            centerX = aspect / 2f,
            centerY = 0.5f
        )
        val playing = if (style.isCookie) {
            val side = min(aspect, 1f)
            val fit = android.graphics.Matrix().apply {
                setScale(side, side)
                postTranslate((aspect - side) / 2f, (1f - side) / 2f)
            }
            MaterialShapes.Cookie9Sided.transformed(fit)
        } else {
            RoundedPolygon.rectangle(
                width = aspect,
                height = 1f,
                rounding = CornerRounding(PLAYING_CORNER_FRACTION),
                centerX = aspect / 2f,
                centerY = 0.5f
            )
        }
        Morph(pill, playing)
    }
}

private class MorphFrameShape(
    private val shapes: PlayPauseMorphShapes,
    private val progress: Float,
    private val cacheRestingOutline: Boolean
) : Shape {
    private var cachedSizePacked: Long = Long.MIN_VALUE
    private var cachedOutline: Outline? = null

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (size.width <= 0f || size.height <= 0f) return Outline.Rectangle(Rect(Offset.Zero, size))
        if (cacheRestingOutline) {
            val packed = size.packedValue
            val existing = cachedOutline
            if (existing != null && cachedSizePacked == packed) return existing
        }
        val aspectKey = (size.width / size.height * ASPECT_STEPS).roundToInt()
            .coerceIn(MIN_ASPECT_KEY, MAX_ASPECT_KEY)
        // A cached outline outlives the frame, so it needs a path of its own.
        val path = if (cacheRestingOutline) android.graphics.Path() else shapes.morphPath
        shapes.morphFor(aspectKey).toPath(progress, path)
        val matrix = shapes.scratchMatrix
        matrix.setScale(size.width / (aspectKey / ASPECT_STEPS), size.height)
        path.transform(matrix)
        val outline = Outline.Generic(
            if (cacheRestingOutline) path.asComposePath() else shapes.morphComposePath
        )
        if (cacheRestingOutline) {
            cachedSizePacked = size.packedValue
            cachedOutline = outline
        }
        return outline
    }
}

private const val ASPECT_STEPS = 20f
private const val MIN_ASPECT_KEY = 10 // 0.5
private const val MAX_ASPECT_KEY = 80 // 4.0
private const val PLAYING_CORNER_FRACTION = 0.3f
private const val COOKIE_LOBE_DEGREES = 40f
private const val SPIN_MS_PER_LOBE = 1_600
