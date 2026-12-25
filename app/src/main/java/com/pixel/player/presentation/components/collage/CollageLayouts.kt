package com.pixel.player.presentation.components.collage

import androidx.compose.runtime.Immutable

import com.pixel.player.data.preferences.CollagePattern
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The Material 3 Expressive shapes the collage patterns are built from.
 *
 * [spins] marks the round, radial 1:1 shapes (cookies, flowers, suns...) that can turn their mask
 * about the shape's own centre. A shape with [corners] is not a polygon but a rounded box whose
 * corner radii are percentages of its shorter side (top-start, top-end, bottom-end,
 * bottom-start); it keeps its character at any width and height, which is what the resizing
 * grids need.
 */
enum class CollageShapeId(val spins: Boolean, val corners: List<Int>? = null) {
    COOKIE_4(true),
    COOKIE_6(true),
    COOKIE_7(true),
    COOKIE_9(true),
    COOKIE_12(true),
    SUNNY(true),
    VERY_SUNNY(true),
    FLOWER(true),
    SOFT_BURST(true),
    CLOVER_4(true),
    CLOVER_8(true),
    CIRCLE(false),
    SQUIRCLE(false),
    HEART(false),
    PUFFY(false),
    DIAMOND(false),
    CELL_SQUIRCLE(false, listOf(28, 28, 28, 28)),
    CELL_STADIUM(false, listOf(50, 50, 50, 50)),
    CELL_LEAF_A(false, listOf(50, 12, 50, 12)),
    CELL_LEAF_B(false, listOf(12, 50, 12, 50)),
    CELL_ARCH_UP(false, listOf(50, 50, 14, 14)),
    CELL_ARCH_DOWN(false, listOf(14, 14, 50, 50)),
}

/** What a slot does while the collage is alive. Every one of them stays inside the slot's footprint. */
enum class SlotMotion {
    NONE,

    /** The shape's mask turns about its centre; the artwork stays upright. */
    SPIN,

    /** The whole tile rocks a few degrees either way. */
    SWAY,

    /** The tile shrinks a little and comes back; it never grows past its slot. */
    BREATHE,

    /** The mask morphs between [CollageSlot.shape] and [CollageSlot.morphTo]. */
    MORPH,
}

/**
 * One piece of a pattern, in "stage units": the stage is a square of side 1 and every pattern
 * keeps all pieces inside it. A spinning piece is a circle of diameter [w] around ([cx], [cy]);
 * any other piece fills the [w] x [h] box around that centre.
 *
 * @param dir 1 turns clockwise, -1 counter-clockwise (spinning pieces only).
 */
@Immutable
data class CollageSlot(
    val shape: CollageShapeId,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float = w,
    val dir: Int = 1,
    val motion: SlotMotion = if (shape.spins) SlotMotion.SPIN else SlotMotion.NONE,
    val morphTo: CollageShapeId? = null,
)

/** Where a piece sits at one moment, in stage units. */
@Immutable
data class SlotRect(val cx: Float, val cy: Float, val w: Float, val h: Float)

/**
 * A pattern: its pieces, and for the grids that resize, how their rectangles change over time.
 *
 * @param rectsAt rectangles of every piece after [Float] cycles of the motion (1 cycle = one full
 *   breathing of the grid); null for patterns whose pieces keep their place.
 */
@Immutable
class CollageLayout(
    val slots: List<CollageSlot>,
    val rectsAt: ((cycle: Float) -> List<SlotRect>)? = null,
    internal val rectsInto: ((cycle: Float, out: FloatArray) -> Unit)? = null,
) {
    val isDynamic: Boolean get() = rectsInto != null || rectsAt != null

    /** The longest edge each piece reaches at any moment of its motion, for sizing its artwork. */
    internal val longestEdges: FloatArray by lazy(LazyThreadSafetyMode.NONE) {
        FloatArray(slots.size).also { longest ->
            val samples = if (isDynamic) EDGE_SAMPLES else 1
            for (sample in 0 until samples) {
                rects(sample / samples.toFloat()).forEachIndexed { i, rect ->
                    longest[i] = maxOf(longest[i], rect.w, rect.h)
                }
            }
        }
    }

    fun rects(cycle: Float): List<SlotRect> {
        rectsAt?.let { return it(cycle) }
        val into = rectsInto
        if (into != null) {
            val coords = FloatArray(slots.size * 4)
            into(cycle, coords)
            return List(slots.size) { i ->
                val o = i * 4
                SlotRect(coords[o], coords[o + 1], coords[o + 2], coords[o + 3])
            }
        }
        return slots.map { SlotRect(it.cx, it.cy, it.w, it.h) }
    }

    internal fun fillRects(cycle: Float, out: FloatArray) {
        val into = rectsInto
        if (into != null) {
            into(cycle, out)
            return
        }
        val list = rects(cycle)
        for (i in list.indices) {
            val r = list[i]
            val o = i * 4
            out[o] = r.cx
            out[o + 1] = r.cy
            out[o + 2] = r.w
            out[o + 3] = r.h
        }
    }

    private companion object {
        /** Moments of a cycle to look at; the grids' tracks are widest and narrowest on twelfths. */
        const val EDGE_SAMPLES = 12
    }
}

/** The space a piece can occupy at any moment of its motion; a circle or a box. */
@Immutable
data class Footprint(val cx: Float, val cy: Float, val hw: Float, val hh: Float, val circle: Boolean)

/** Authored layouts. Six pieces each, one per song. */
object CollageLayouts {

    /** The smallest clear distance between two pieces, in stage units, at the tightest spacing. */
    const val MIN_GAP = 0.03f

    /** The most a swaying tile rocks, in degrees; the footprint of a swaying piece allows for it. */
    const val MAX_SWAY_DEGREES = 7f

    /** Seconds of one cycle of the grids' breathing and of the morphs, at gentle speed. */
    const val CYCLE_SECONDS = 7f

    fun layoutFor(pattern: CollagePattern): CollageLayout = when (pattern) {
        CollagePattern.CLASSIC -> CollageLayout(emptyList())
        CollagePattern.COOKIE_GARDEN -> cookieGarden
        CollagePattern.ORBIT -> orbit
        CollagePattern.PYRAMID -> pyramid
        CollagePattern.PLAYGROUND -> playground
        CollagePattern.CASCADE -> cascade
        CollagePattern.GALLERY -> gallery
        CollagePattern.CONFETTI -> confetti
        CollagePattern.SHAPESHIFT -> shapeshift
        CollagePattern.FLUX -> flux
        CollagePattern.SEESAW -> seesaw
    }

    fun slotsFor(pattern: CollagePattern): List<CollageSlot> = layoutFor(pattern).slots

    private fun slot(
        shape: CollageShapeId, cx: Float, cy: Float, w: Float, h: Float = w, dir: Int = 1,
        motion: SlotMotion = if (shape.spins) SlotMotion.SPIN else SlotMotion.NONE,
        morphTo: CollageShapeId? = null,
    ) = CollageSlot(shape, cx, cy, w, h, dir, motion, morphTo)

    /** A big cookie leading a loose scatter of smaller ones: the all-turning pattern. */
    private val cookieGarden = CollageLayout(
        listOf(
            slot(CollageShapeId.COOKIE_9, 0.34f, 0.36f, 0.54f, dir = 1),
            slot(CollageShapeId.COOKIE_6, 0.80f, 0.20f, 0.30f, dir = -1),
            slot(CollageShapeId.COOKIE_12, 0.83f, 0.56f, 0.26f, dir = 1),
            slot(CollageShapeId.COOKIE_7, 0.17f, 0.81f, 0.30f, dir = -1),
            slot(CollageShapeId.COOKIE_4, 0.52f, 0.80f, 0.32f, dir = 1),
            slot(CollageShapeId.SUNNY, 0.88f, 0.86f, 0.20f, dir = -1),
        )
    )

    /** A sun in the middle with a ring of five: some turn, some rock, one breathes. */
    private val orbit = CollageLayout(
        buildList {
            add(slot(CollageShapeId.VERY_SUNNY, 0.5f, 0.5f, 0.32f, dir = 1))
            val ring = listOf(
                slot(CollageShapeId.SQUIRCLE, 0f, 0f, 0.22f, motion = SlotMotion.SWAY),
                slot(CollageShapeId.COOKIE_7, 0f, 0f, 0.24f, dir = -1),
                slot(CollageShapeId.HEART, 0f, 0f, 0.22f, motion = SlotMotion.BREATHE),
                slot(CollageShapeId.COOKIE_12, 0f, 0f, 0.24f, dir = 1),
                slot(CollageShapeId.PUFFY, 0f, 0f, 0.22f, motion = SlotMotion.SWAY),
            )
            ring.forEachIndexed { index, piece ->
                val angle = (-90.0 + index * 72.0) * PI / 180.0
                add(
                    piece.copy(
                        cx = 0.5f + 0.37f * cos(angle).toFloat(),
                        cy = 0.5f + 0.37f * sin(angle).toFloat(),
                    )
                )
            }
        }
    )

    /** Three small pieces over two medium ones over one big one; the top row is the lively one. */
    private val pyramid = CollageLayout(
        listOf(
            slot(CollageShapeId.SQUIRCLE, 0.15f, 0.14f, 0.20f, motion = SlotMotion.BREATHE),
            slot(CollageShapeId.COOKIE_6, 0.50f, 0.14f, 0.24f, motion = SlotMotion.MORPH, morphTo = CollageShapeId.SQUIRCLE),
            slot(CollageShapeId.PUFFY, 0.85f, 0.14f, 0.20f, motion = SlotMotion.SWAY),
            slot(CollageShapeId.FLOWER, 0.28f, 0.47f, 0.34f, dir = -1),
            slot(CollageShapeId.SUNNY, 0.72f, 0.47f, 0.34f, dir = 1),
            slot(CollageShapeId.COOKIE_12, 0.50f, 0.80f, 0.36f, dir = -1),
        )
    )

    /** Turning, rocking, breathing and morphing pieces side by side. */
    private val playground = CollageLayout(
        listOf(
            slot(CollageShapeId.SQUIRCLE, 0.20f, 0.22f, 0.36f, motion = SlotMotion.BREATHE),
            slot(CollageShapeId.COOKIE_9, 0.70f, 0.24f, 0.44f, dir = 1),
            slot(CollageShapeId.CELL_STADIUM, 0.30f, 0.61f, 0.56f, 0.22f, motion = SlotMotion.BREATHE),
            slot(CollageShapeId.FLOWER, 0.80f, 0.66f, 0.28f, dir = -1),
            slot(CollageShapeId.HEART, 0.14f, 0.88f, 0.20f, motion = SlotMotion.SWAY),
            slot(CollageShapeId.COOKIE_12, 0.50f, 0.87f, 0.22f, motion = SlotMotion.MORPH, morphTo = CollageShapeId.SQUIRCLE),
        )
    )

    /** Pieces tumbling down the stage from big to small. */
    private val cascade = CollageLayout(
        listOf(
            slot(CollageShapeId.COOKIE_7, 0.24f, 0.24f, 0.44f, dir = 1),
            slot(CollageShapeId.COOKIE_12, 0.66f, 0.17f, 0.28f, dir = -1),
            slot(CollageShapeId.SUNNY, 0.82f, 0.48f, 0.30f, dir = 1),
            slot(CollageShapeId.HEART, 0.50f, 0.58f, 0.24f, motion = SlotMotion.BREATHE),
            slot(CollageShapeId.SQUIRCLE, 0.18f, 0.68f, 0.24f, motion = SlotMotion.SWAY),
            slot(CollageShapeId.FLOWER, 0.74f, 0.84f, 0.30f, dir = -1),
        )
    )

    /** Mostly still, soft-edged pieces with a single cookie turning among them. */
    private val gallery = CollageLayout(
        listOf(
            slot(CollageShapeId.SQUIRCLE, 0.25f, 0.25f, 0.46f, motion = SlotMotion.BREATHE),
            slot(CollageShapeId.CELL_STADIUM, 0.76f, 0.12f, 0.44f, 0.20f, motion = SlotMotion.BREATHE),
            slot(CollageShapeId.PUFFY, 0.65f, 0.38f, 0.18f, motion = SlotMotion.SWAY),
            slot(CollageShapeId.COOKIE_9, 0.88f, 0.40f, 0.18f, dir = 1),
            slot(CollageShapeId.HEART, 0.19f, 0.74f, 0.34f, motion = SlotMotion.BREATHE),
            slot(CollageShapeId.CELL_ARCH_UP, 0.70f, 0.75f, 0.46f, 0.36f, motion = SlotMotion.BREATHE),
        )
    )

    /** Small pieces of every kind, scattered. */
    private val confetti = CollageLayout(
        listOf(
            slot(CollageShapeId.CLOVER_8, 0.20f, 0.20f, 0.30f, dir = 1),
            slot(CollageShapeId.DIAMOND, 0.62f, 0.14f, 0.22f, motion = SlotMotion.SWAY),
            slot(CollageShapeId.COOKIE_6, 0.88f, 0.34f, 0.22f, dir = -1),
            slot(CollageShapeId.SQUIRCLE, 0.50f, 0.50f, 0.28f, motion = SlotMotion.BREATHE),
            slot(CollageShapeId.HEART, 0.17f, 0.74f, 0.26f, motion = SlotMotion.SWAY),
            slot(CollageShapeId.SOFT_BURST, 0.78f, 0.82f, 0.32f, dir = 1),
        )
    )

    /** Six squares that each morph between two shapes, out of step with one another. */
    private val shapeshift = CollageLayout(
        listOf(
            slot(CollageShapeId.COOKIE_9, 0.27f, 0.27f, 0.50f, motion = SlotMotion.MORPH, morphTo = CollageShapeId.SQUIRCLE),
            slot(CollageShapeId.FLOWER, 0.775f, 0.225f, 0.41f, motion = SlotMotion.MORPH, morphTo = CollageShapeId.CIRCLE),
            slot(CollageShapeId.CLOVER_4, 0.66f, 0.57f, 0.18f, motion = SlotMotion.MORPH, morphTo = CollageShapeId.SQUIRCLE),
            slot(CollageShapeId.SUNNY, 0.89f, 0.57f, 0.18f, motion = SlotMotion.MORPH, morphTo = CollageShapeId.CIRCLE),
            slot(CollageShapeId.PUFFY, 0.18f, 0.73f, 0.32f, motion = SlotMotion.MORPH, morphTo = CollageShapeId.COOKIE_7),
            slot(CollageShapeId.HEART, 0.515f, 0.855f, 0.25f, motion = SlotMotion.MORPH, morphTo = CollageShapeId.PUFFY),
        )
    )

    private const val GRID_GAP = 0.035f
    private const val GRID_MARGIN = 0.01f

    private fun oscillation(cycle: Float): Float = 0.5f - 0.5f * cos(2f * PI.toFloat() * cycle)

    /** First and last column, first and last row of a cell. */
    private class Cell(val c0: Int, val c1: Int, val r0: Int, val r1: Int)

    /**
     * A bento grid whose columns and rows trade space: while the big tile gives up width the right
     * column takes it, and the rows do the same a quarter of a cycle later. Every cell is a track
     * span, so cells are always a grid gap apart however far the tracks have moved.
     */
    private val flux: CollageLayout = run {
        val cells = arrayOf(
            Cell(0, 1, 0, 1), Cell(2, 2, 0, 0), Cell(2, 2, 1, 1),
            Cell(0, 0, 2, 2), Cell(1, 1, 2, 2), Cell(2, 2, 2, 2),
        )
        val shapes = listOf(
            CollageShapeId.CELL_SQUIRCLE, CollageShapeId.CELL_ARCH_DOWN, CollageShapeId.CELL_LEAF_A,
            CollageShapeId.CELL_LEAF_B, CollageShapeId.CELL_STADIUM, CollageShapeId.CELL_ARCH_UP,
        )
        // Thread-local scratch arrays keep 60-120fps layout evaluation allocation-free and thread-safe.
        val scratch = ThreadLocal.withInitial { FloatArray(12) } // [xs(3), xw(3), ys(3), yh(3)]
        fun fill(cycle: Float, out: FloatArray) {
            val buf = scratch.get()!!
            // Compute x tracks into buf[0..2] / buf[3..5] and y tracks into buf[6..8] / buf[9..11]
            val tx = oscillation(cycle)
            val wx0 = 1f + (0.7f - 1f) * tx
            val wx1 = 1f + (0.7f - 1f) * tx
            val wx2 = 0.7f + (1.2f - 0.7f) * tx
            val avail = 1f - 2f * GRID_MARGIN - GRID_GAP * 2f
            val invX = avail / (wx0 + wx1 + wx2)
            val xw0 = wx0 * invX
            val xw1 = wx1 * invX
            val xw2 = wx2 * invX
            buf[0] = GRID_MARGIN
            buf[1] = GRID_MARGIN + xw0 + GRID_GAP
            buf[2] = buf[1] + xw1 + GRID_GAP
            buf[3] = xw0; buf[4] = xw1; buf[5] = xw2

            val ty = oscillation(cycle - 0.25f)
            val wy0 = 1f + (0.7f - 1f) * ty
            val wy1 = 1f + (0.7f - 1f) * ty
            val wy2 = 0.7f + (1.2f - 0.7f) * ty
            val invY = avail / (wy0 + wy1 + wy2)
            val yh0 = wy0 * invY
            val yh1 = wy1 * invY
            val yh2 = wy2 * invY
            buf[6] = GRID_MARGIN
            buf[7] = GRID_MARGIN + yh0 + GRID_GAP
            buf[8] = buf[7] + yh1 + GRID_GAP
            buf[9] = yh0; buf[10] = yh1; buf[11] = yh2

            for (i in cells.indices) {
                val cell = cells[i]
                val x0 = buf[cell.c0]
                val x1 = buf[cell.c1] + buf[3 + cell.c1]
                val y0 = buf[6 + cell.r0]
                val y1 = buf[6 + cell.r1] + buf[9 + cell.r1]
                val o = i * 4
                out[o] = (x0 + x1) * 0.5f
                out[o + 1] = (y0 + y1) * 0.5f
                out[o + 2] = x1 - x0
                out[o + 3] = y1 - y0
            }
        }
        val firstCoords = FloatArray(cells.size * 4)
        fill(0f, firstCoords)
        CollageLayout(
            slots = shapes.mapIndexed { i, shape ->
                val o = i * 4
                CollageSlot(shape, firstCoords[o], firstCoords[o + 1], firstCoords[o + 2], firstCoords[o + 3], motion = SlotMotion.NONE)
            },
            rectsInto = ::fill,
        )
    }

    /**
     * Three columns, each split in two; the splits slide in a wave so that while one column's top
     * tile swells its bottom tile gives way, and the neighbour does the opposite a beat later.
     */
    private val seesaw: CollageLayout = run {
        val shapes = listOf(
            CollageShapeId.CELL_LEAF_A, CollageShapeId.CELL_STADIUM,
            CollageShapeId.CELL_STADIUM, CollageShapeId.CELL_LEAF_B,
            CollageShapeId.CELL_ARCH_UP, CollageShapeId.CELL_SQUIRCLE,
        )
        val columnWidth = (1f - 2f * GRID_MARGIN - 2f * GRID_GAP) / 3f
        val halfColumnWidth = columnWidth * 0.5f
        val height = 1f - 2f * GRID_MARGIN - GRID_GAP
        val twoPi = 2f * PI.toFloat()
        fun fill(cycle: Float, out: FloatArray) {
            for (column in 0 until 3) {
                val fraction = 0.5f + 0.2f * sin(twoPi * (cycle + column / 3f))
                val top = height * fraction
                val bottom = height - top
                val cx = GRID_MARGIN + column * (columnWidth + GRID_GAP) + halfColumnWidth
                val topOffset = column * 8
                out[topOffset] = cx
                out[topOffset + 1] = GRID_MARGIN + top * 0.5f
                out[topOffset + 2] = columnWidth
                out[topOffset + 3] = top
                val bottomOffset = topOffset + 4
                out[bottomOffset] = cx
                out[bottomOffset + 1] = GRID_MARGIN + top + GRID_GAP + bottom * 0.5f
                out[bottomOffset + 2] = columnWidth
                out[bottomOffset + 3] = bottom
            }
        }
        val firstCoords = FloatArray(shapes.size * 4)
        fill(0f, firstCoords)
        CollageLayout(
            slots = shapes.mapIndexed { i, shape ->
                val o = i * 4
                CollageSlot(shape, firstCoords[o], firstCoords[o + 1], firstCoords[o + 2], firstCoords[o + 3], motion = SlotMotion.NONE)
            },
            rectsInto = ::fill,
        )
    }

    /**
     * The space piece [index] can occupy at [cycle], with every piece shrunk by [scale] about its
     * own centre. A turning piece counts as its circle, a rocking one as its rotated box at the
     * furthest it rocks, the rest as their box, so a clearance holds at every moment of a motion.
     */
    fun footprints(layout: CollageLayout, cycle: Float, scale: Float): List<Footprint> {
        val rects = layout.rects(cycle)
        return layout.slots.mapIndexed { i, slot ->
            val r = rects[i]
            val w = r.w * scale
            val h = r.h * scale
            when (slot.motion) {
                SlotMotion.SPIN -> Footprint(r.cx, r.cy, w / 2f, w / 2f, circle = true)
                SlotMotion.SWAY -> {
                    val a = Math.toRadians(MAX_SWAY_DEGREES.toDouble())
                    val c = cos(a).toFloat()
                    val s = sin(a).toFloat()
                    Footprint(r.cx, r.cy, (w * c + h * s) / 2f, (w * s + h * c) / 2f, circle = false)
                }
                else -> Footprint(r.cx, r.cy, w / 2f, h / 2f, circle = false)
            }
        }
    }

    /** Clear distance between two footprints; negative when they overlap. */
    fun clearance(a: Footprint, b: Footprint): Float = when {
        a.circle && b.circle -> hypot(a.cx - b.cx, a.cy - b.cy) - a.hw - b.hw
        a.circle != b.circle -> {
            val (circle, box) = if (a.circle) a to b else b to a
            val nx = circle.cx.coerceIn(box.cx - box.hw, box.cx + box.hw)
            val ny = circle.cy.coerceIn(box.cy - box.hh, box.cy + box.hh)
            hypot(circle.cx - nx, circle.cy - ny) - circle.hw
        }
        else -> {
            val dx = abs(a.cx - b.cx) - a.hw - b.hw
            val dy = abs(a.cy - b.cy) - a.hh - b.hh
            if (dx > 0f && dy > 0f) hypot(dx, dy) else maxOf(dx, dy)
        }
    }

    /** The smallest distance from a footprint to the edge of the stage. */
    fun edgeClearance(f: Footprint): Float =
        minOf(f.cx - f.hw, 1f - f.cx - f.hw, f.cy - f.hh, 1f - f.cy - f.hh)
}
