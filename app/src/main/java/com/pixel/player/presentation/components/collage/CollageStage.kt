package com.pixel.player.presentation.components.collage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

/** How fast everything moves, relative to gentle; 0 freezes the collage in its first pose. */
internal fun CollageMotion.rate(): Float = when (this) {
    CollageMotion.STILL -> 0f
    CollageMotion.GENTLE -> 1f
    CollageMotion.LIVELY -> 2.6f
}

/** Degrees per second a spinning piece turns at gentle speed. */
private const val SPIN_DEGREES_PER_SECOND = 12f

/**
 * One clock for everything that moves, in seconds. It only runs while [running] and the screen is
 * resumed, and accumulates its own delta, so pausing never makes a piece jump. It ticks 60 times a
 * second however fast the display is, on the same frames as the other decorative animations: a
 * collage nobody touches must not keep the whole screen drawing at 120 fps. The value is a
 * plain state read from graphics layers and layout blocks: ticking it redraws or relays out the
 * pieces but never recomposes anything.
 */
@Composable
internal fun rememberCollageClock(running: Boolean): () -> Float {
    val time = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(running, owner) {
        if (!running) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            advanceOnDecorativeFrames { elapsedNanos ->
                time.floatValue += elapsedNanos / 1_000_000_000f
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
 * Every piece clips and hit-tests on its own outline (the clip comes before the click), so a
 * touch lands on exactly the shape it is on, never on the empty corner of a neighbour's box.
 * Pieces only ever shrink (a press, a breath) or fade in, never grow past their slot, and the
 * resizing grids move along tracks that keep a gap between cells, so the clearance the layout
 * guarantees holds through every animation.
 *
 * @param rate speed of the motion relative to gentle; 0 holds every piece in its first pose.
 * @param clock seconds of motion; read only while drawing and laying out.
 * @param slotDescription names a piece for screen readers; a piece without a name is empty and
 *   takes no touches.
 * @param slotContent fills a piece, given its index and the longest edge it is ever drawn at.
 */
@Composable
internal fun CollageStage(
    layout: CollageLayout,
    spacing: CollageSpacing,
    rate: Float,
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
        val cycle: () -> Float = remember(clock, rate) { { clock() * rate / CollageLayouts.CYCLE_SECONDS } }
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
                    rate = rate,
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
    rate: Float,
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
    val scratchPath = remember { Path() }
    val scratchMatrix = remember(spinMask) { if (spinMask != null) Matrix() else null }
    val scratchAndroidMatrix = remember(morphMask) {
        if (morphMask != null) android.graphics.Matrix() else null
    }

    val phase = index * 0.37f
    val degreesPerSecond = SPIN_DEGREES_PER_SECOND * rate * (0.14f / (slot.w / 2f)).coerceIn(0.6f, 1.4f)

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
            .graphicsLayer {
                val e = entrance.value.coerceIn(0f, 1f)
                var s = (0.6f + 0.4f * e) * press.value
                alpha = e
                when (slot.motion) {
                    SlotMotion.SPIN -> shape = spinMask!!.shapeAt(
                        angleDegrees = (slot.dir * clock() * degreesPerSecond + phase * 100f + kick.value) % 360f,
                        scratchPath = scratchPath,
                        scratchMatrix = scratchMatrix,
                    )
                    SlotMotion.MORPH -> shape = morphMask!!.shapeAt(
                        progress = morphProgress(cycle(), phase),
                        scratchPath = scratchPath,
                        scratchAndroidMatrix = scratchAndroidMatrix,
                    )
                    SlotMotion.SWAY -> {
                        shape = fixedShape
                        rotationZ = CollageLayouts.MAX_SWAY_DEGREES * 0.9f *
                            sin(2f * PI.toFloat() * (cycle() * 0.8f + phase))
                    }
                    SlotMotion.BREATHE -> {
                        shape = fixedShape
                        // Shrinks to 94% and back: never past the slot.
                        s *= 1f - 0.06f * (0.5f + 0.5f * sin(2f * PI.toFloat() * (cycle() * 0.8f + phase)))
                    }
                    SlotMotion.NONE -> shape = fixedShape
                }
                scaleX = s
                scaleY = s
                clip = true
            }
            .then(
                if (onClick != null) {
                    Modifier
                        .semantics { if (description != null) contentDescription = description }
                        .combinedClickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Button,
                            onLongClickLabel = longClickLabel,
                            onLongClick = onLongClick,
                        ) {
                            if (slot.motion == SlotMotion.SPIN && degreesPerSecond > 0f) {
                                scope.launch {
                                    kick.animateTo(
                                        kick.value + 140f * slot.dir,
                                        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessVeryLow),
                                    )
                                }
                            }
                            onClick()
                        }
                } else {
                    Modifier
                }
            )
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        content()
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
