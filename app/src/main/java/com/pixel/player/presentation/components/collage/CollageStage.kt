package com.pixel.player.presentation.components.collage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pixel.player.data.preferences.CollageMotion
import com.pixel.player.data.preferences.CollageSpacing
import com.pixel.player.presentation.utils.LocalCoveredByPlayer
import com.pixel.player.presentation.utils.advanceOnDecorativeFrames
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How fast everything moves, relative to gentle; 0 holds the collage still. */
internal fun CollageMotion.rate(): Float = when (this) {
    CollageMotion.STILL -> 0f
    CollageMotion.GENTLE -> 1f
    CollageMotion.LIVELY -> 2.6f
}

/** Degrees per second a spinning piece turns at gentle speed. */
private const val SPIN_DEGREES_PER_SECOND = 12f

/**
 * Touches follow a moving outline in steps too small to notice under a finger, because every step
 * takes a new clip path.
 */
private const val TOUCH_STEP_DEGREES = 3f
private const val TOUCH_STEP_MORPH = 1f / 24f

/**
 * One clock for everything that moves, in seconds of gentle motion: [rate] of them pass per second.
 * It adds up what has passed, so neither pausing nor another [rate] makes a piece jump. It only
 * runs while the screen is resumed and not covered. It ticks 60 times a second however fast the
 * display is, on the same frames as the other decorative animations: a collage nobody touches must
 * not keep the whole screen drawing at 120 fps. The value is a plain state read from graphics
 * layers and layout blocks: ticking it redraws or relays out the pieces but never recomposes
 * anything.
 */
@Composable
internal fun rememberCollageClock(rate: Float): () -> Float {
    val time = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    val isMoving = rate > 0f && !LocalCoveredByPlayer.current.value
    LaunchedEffect(isMoving, rate, owner) {
        if (!isMoving) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            advanceOnDecorativeFrames { elapsedNanos ->
                time.floatValue += elapsedNanos / 1_000_000_000f * rate
                true
            }
        }
    }
    return remember { { time.floatValue } }
}

/** 0 -> 1 -> 0 with a pause at each end, so a morph rests on each of its shapes. */
private fun morphProgress(cycle: Float, phase: Float): Float {
    val raw = 0.5f + 0.75f * sin(2f * PI.toFloat() * (cycle + phase))
    val t = raw.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Lays a pattern out on a square stage, centred in the space it is given.
 *
 * Every piece takes touches on its own outline only, so a touch lands on exactly the shape it is
 * on, never on the empty corner of a neighbour's box.
 * Pieces only ever shrink (a press, a breath) or fade in, never grow past their slot, and the
 * resizing grids move along tracks that keep a gap between cells, so the clearance the layout
 * guarantees holds through every animation.
 *
 * @param isMoving whether [clock] runs; a tap turns a spinning piece only then.
 * @param clock seconds of motion; read only while drawing and laying out.
 * @param slotDescription names a piece for screen readers; a piece without a name is empty and
 *   takes no touches.
 * @param slotContent fills a piece, given its index and the longest edge it is ever drawn at.
 */
@Composable
internal fun CollageStage(
    layout: CollageLayout,
    spacing: CollageSpacing,
    isMoving: Boolean,
    clock: () -> Float,
    animateEntrance: Boolean,
    modifier: Modifier = Modifier,
    onSlotClick: ((Int) -> Unit)? = null,
    onSlotLongClick: ((Int) -> Unit)? = null,
    longClickLabel: String? = null,
    slotDescription: (Int) -> String? = { null },
    slotContent: @Composable (index: Int, longestEdge: Dp) -> Unit,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        // One value for the cycle of everything periodic: the grids' breathing and the morphs.
        val cycle: () -> Float = remember(clock) { { clock() / CollageLayouts.CYCLE_SECONDS } }
        // The rectangles of resizing grids are filled once per frame into a reusable primitive
        // FloatArray (cx, cy, w, h per slot) — zero heap allocations at 60-120 fps.
        val dynamicFrameCache = remember(layout) {
            if (layout.isDynamic) DynamicCollageFrameCache(layout) else null
        }
        Box(Modifier.size(side)) {
            layout.slots.forEachIndexed { index, slot ->
                val description = slotDescription(index)
                CollageSlotItem(
                    index = index,
                    slot = slot,
                    side = side,
                    scale = spacing.shapeScale,
                    isMoving = isMoving,
                    clock = clock,
                    cycle = cycle,
                    dynamicFrameCache = dynamicFrameCache,
                    animateEntrance = animateEntrance,
                    onClick = onSlotClick?.takeIf { description != null }?.let { click -> { click(index) } },
                    onLongClick = onSlotLongClick?.let { longClick -> { longClick(index) } },
                    longClickLabel = longClickLabel,
                    description = description,
                    content = { slotContent(index, side * (layout.longestEdges[index] * spacing.shapeScale)) },
                )
            }
        }
    }
}

private class DynamicCollageFrameCache(private val layout: CollageLayout) {
    private var lastCycle: Float = Float.NaN
    val coords: FloatArray = FloatArray(layout.slots.size * 4)

    fun evaluate(cycle: Float): FloatArray {
        if (cycle != lastCycle) {
            layout.fillRects(cycle, coords)
            lastCycle = cycle
        }
        return coords
    }
}

@Composable
private fun CollageSlotItem(
    index: Int,
    slot: CollageSlot,
    side: Dp,
    scale: Float,
    isMoving: Boolean,
    clock: () -> Float,
    cycle: () -> Float,
    dynamicFrameCache: DynamicCollageFrameCache?,
    animateEntrance: Boolean,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    longClickLabel: String?,
    description: String?,
    content: @Composable () -> Unit,
) {
    val spinMask = remember(slot.shape, slot.motion) {
        if (slot.motion == SlotMotion.SPIN) CollageShapes.mask(slot.shape) else null
    }
    val morphMask = remember(slot.shape, slot.morphTo) {
        slot.morphTo?.let { CollageShapes.morph(slot.shape, it) }
    }
    val fixedShape = remember(slot.shape) { CollageShapes.fixedShape(slot.shape) }
    val scope = rememberCoroutineScope()

    // Fades and grows into place without overshoot: a bounce would carry a piece past its slot.
    val entrance = remember { Animatable(if (animateEntrance) 0f else 1f) }
    LaunchedEffect(animateEntrance) {
        if (animateEntrance && entrance.value < 1f) {
            delay(index * 55L)
            entrance.animateTo(1f, spring(stiffness = Spring.StiffnessLow))
        } else {
            entrance.snapTo(1f)
        }
    }

    // A tap gives a spinning piece a push that eases to rest.
    val kick = remember { Animatable(0f) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "collagePress",
    )

    val sidePx = with(LocalDensity.current) { side.toPx() }
    val phase = index * 0.37f
    val degreesPerSecond = SPIN_DEGREES_PER_SECOND * (0.14f / (slot.w / 2f)).coerceIn(0.6f, 1.4f)
    val angle: () -> Float = remember(slot, clock, phase) {
        { (slot.dir * clock() * degreesPerSecond + phase * 100f + kick.value) % 360f }
    }
    val morph: () -> Float = remember(cycle, phase) { { morphProgress(cycle(), phase) } }

    val move: GraphicsLayerScope.() -> Unit = {
        val e = entrance.value.coerceIn(0f, 1f)
        var s = (0.6f + 0.4f * e) * press.value
        alpha = e
        when (slot.motion) {
            SlotMotion.SWAY -> rotationZ = CollageLayouts.MAX_SWAY_DEGREES * 0.9f *
                sin(2f * PI.toFloat() * (cycle() * 0.8f + phase))
            // Shrinks to 94% and back: never past the slot.
            SlotMotion.BREATHE -> s *= 1f - 0.06f * (0.5f + 0.5f * sin(2f * PI.toFloat() * (cycle() * 0.8f + phase)))
            SlotMotion.SPIN, SlotMotion.MORPH, SlotMotion.NONE -> Unit
        }
        scaleX = s
        scaleY = s
    }
    val ring = remember { OutlineRing() }
    val corners = slot.shape.corners
    val silhouette = when {
        spinMask != null -> Modifier.cutOut(ring, move, degrees = angle) { size -> spinMask.addTo(this, size) }
        morphMask != null -> Modifier.cutOut(ring, move) { size -> morphMask.addTo(this, size, morph()) }
        dynamicFrameCache == null -> Modifier.movingPicture(move).clip(fixedShape)
        // A picture of a resizing piece would never be finished. The GPU clips an even, upright
        // rounded rectangle by itself, but not one with different corners.
        corners != null && corners.distinct().size > 1 ->
            Modifier.cutOut(ring, move) { size -> addRoundedBox(size.width, size.height, corners) }
        else -> Modifier.graphicsLayer(move).clip(fixedShape)
    }
    val touchOutline = when {
        spinMask != null -> {
            val touchAngle = remember(angle) {
                derivedStateOf { (angle() / TOUCH_STEP_DEGREES).roundToInt() * TOUCH_STEP_DEGREES }
            }
            Modifier.graphicsLayer {
                shape = spinMask.shapeAt(touchAngle.value)
                clip = true
            }
        }
        morphMask != null -> {
            val touchMorph = remember(morph) {
                derivedStateOf { (morph() / TOUCH_STEP_MORPH).roundToInt() * TOUCH_STEP_MORPH }
            }
            Modifier.graphicsLayer {
                shape = morphMask.shapeAt(touchMorph.value)
                clip = true
            }
        }
        else -> Modifier.clip(fixedShape)
    }

    Box(
        Modifier
            .layout { measurable, _ ->
                // Measure and position in one pass with zero per-frame allocations.
                val cx: Float
                val cy: Float
                val rw: Float
                val rh: Float
                if (dynamicFrameCache != null) {
                    val coords = dynamicFrameCache.evaluate(cycle())
                    val o = index * 4
                    cx = coords[o]
                    cy = coords[o + 1]
                    rw = coords[o + 2]
                    rh = coords[o + 3]
                } else {
                    cx = slot.cx
                    cy = slot.cy
                    rw = slot.w
                    rh = slot.h
                }
                val w = rw * scale * sidePx
                val h = rh * scale * sidePx
                val widthPx = w.roundToInt().coerceAtLeast(1)
                val heightPx = h.roundToInt().coerceAtLeast(1)
                val leftPx = (cx * sidePx - w / 2f).roundToInt()
                val topPx = (cy * sidePx - h / 2f).roundToInt()
                val placeable = measurable.measure(Constraints.fixed(widthPx, heightPx))
                layout(placeable.width, placeable.height) { placeable.place(leftPx, topPx) }
            }
            .then(silhouette)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        content()
        if (onClick != null && description != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .then(touchOutline)
                    .pieceClickable(description, interaction, longClickLabel, onLongClick) {
                        if (slot.motion == SlotMotion.SPIN && isMoving) {
                            scope.launch {
                                kick.animateTo(
                                    kick.value + 140f * slot.dir,
                                    spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessVeryLow),
                                )
                            }
                        }
                        onClick()
                    }
            )
        }
    }
}

/** Fills used by the collage's placeholders, cycling through the palette's accent containers. */
@Composable
internal fun collagePlaceholderColors(): List<Pair<Color, Color>> {
    val c = MaterialTheme.colorScheme
    return listOf(
        c.primaryContainer to c.onPrimaryContainer,
        c.tertiaryContainer to c.onTertiaryContainer,
        c.secondaryContainer to c.onSecondaryContainer,
        c.primary to c.onPrimary,
        c.tertiary to c.onTertiary,
        c.secondary to c.onSecondary,
    )
}
