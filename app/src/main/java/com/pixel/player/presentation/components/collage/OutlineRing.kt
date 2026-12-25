package com.pixel.player.presentation.components.collage

import androidx.graphics.shapes.Cubic
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** How far, in pixels, the straight pieces of an outline may be from the curve they stand for. */
private const val FLATNESS_PX = 0.1f
private const val MAX_CURVE_STEPS = 32

/** Points closer than this to the one before add nothing but edges without a direction. */
private const val MIN_EDGE_PX = 0.02f

private const val VERTICES_PER_POINT = 3
private const val INDICES_PER_POINT = 12
private const val CLEAR = 0
private const val OPAQUE = 0xFF000000.toInt()

/**
 * Everything around a closed outline, as triangles that erase it.
 *
 * On the GPU, Skia only clips to upright rectangles, circles and evenly rounded rectangles. For
 * any other outline it rasterises a mask on the CPU and uploads it, again for every frame in which
 * that outline has moved. Triangles never need one.
 *
 * All of the outline has to be visible from the centre of its box, which holds for the collage's
 * shapes at every moment of a morph. Triangles are not antialiased, so the first of the two bands
 * around the outline is a ramp one pixel wide.
 */
internal class OutlineRing {
    private var points = FloatArray(512)
    private var pointCount = 0

    /** x and y of every vertex. */
    var positions = FloatArray(0)
        private set
    var colors = IntArray(0)
        private set
    var indices = ShortArray(0)
        private set
    var vertexCount = 0
        private set
    var indexCount = 0
        private set

    fun clear() {
        pointCount = 0
    }

    fun addPoint(x: Float, y: Float) {
        if (pointCount > 0 && isNear(x, y, pointCount - 1)) return
        if (pointCount * 2 == points.size) points = points.copyOf(points.size * 2)
        points[pointCount * 2] = x
        points[pointCount * 2 + 1] = y
        pointCount++
    }

    /** Adds [cubic] without its end, scaled and then moved. */
    fun addCurve(cubic: Cubic, scaleX: Float, scaleY: Float, offsetX: Float, offsetY: Float) {
        val x0 = cubic.anchor0X * scaleX + offsetX
        val y0 = cubic.anchor0Y * scaleY + offsetY
        val x1 = cubic.control0X * scaleX + offsetX
        val y1 = cubic.control0Y * scaleY + offsetY
        val x2 = cubic.control1X * scaleX + offsetX
        val y2 = cubic.control1Y * scaleY + offsetY
        val x3 = cubic.anchor1X * scaleX + offsetX
        val y3 = cubic.anchor1Y * scaleY + offsetY

        val bend = max(hypot(x0 - 2f * x1 + x2, y0 - 2f * y1 + y2), hypot(x1 - 2f * x2 + x3, y1 - 2f * y2 + y3))
        val steps = ceil(sqrt(0.75f * bend / FLATNESS_PX)).toInt().coerceIn(1, MAX_CURVE_STEPS)
        for (step in 0 until steps) {
            val t = step / steps.toFloat()
            val u = 1f - t
            val b0 = u * u * u
            val b1 = 3f * u * u * t
            val b2 = 3f * u * t * t
            val b3 = t * t * t
            addPoint(b0 * x0 + b1 * x1 + b2 * x2 + b3 * x3, b0 * y0 + b1 * y1 + b2 * y2 + b3 * y3)
        }
    }

    /**
     * Adds a box that fills [width] x [height], its [corners] in the order and the unit of
     * [CollageShapeId.corners].
     */
    fun addRoundedBox(width: Float, height: Float, corners: List<Int>) {
        val shorter = minOf(width, height)
        addCorner(0f, 0f, 1f, 1f, shorter * corners[0] / 100f, 180f)
        addCorner(width, 0f, -1f, 1f, shorter * corners[1] / 100f, 270f)
        addCorner(width, height, -1f, -1f, shorter * corners[2] / 100f, 0f)
        addCorner(0f, height, 1f, -1f, shorter * corners[3] / 100f, 90f)
    }

    /** A quarter circle in the corner at ([x], [y]); the box lies towards [inX] and [inY]. */
    private fun addCorner(x: Float, y: Float, inX: Float, inY: Float, radius: Float, startDegrees: Float) {
        val steps = ceil(sqrt(radius / FLATNESS_PX) * 0.56f).toInt().coerceIn(1, MAX_CURVE_STEPS)
        for (step in 0..steps) {
            val angle = Math.toRadians(startDegrees + 90.0 * step / steps)
            addPoint(
                x + radius * (inX + cos(angle).toFloat()),
                y + radius * (inY + sin(angle).toFloat()),
            )
        }
    }

    /** Builds the triangles once all points are in, for a box of [width] x [height]. */
    fun close(width: Float, height: Float) {
        while (pointCount > 1 && isNear(points[0], points[1], pointCount - 1)) pointCount--
        val count = pointCount
        reserve(count)
        vertexCount = count * VERTICES_PER_POINT
        indexCount = count * INDICES_PER_POINT

        val centerX = width / 2f
        val centerY = height / 2f
        // Reaches past the corners of the box however far the ring is turned.
        val reach = width + height
        val outwards = turningDirection()
        for (i in 0 until count) {
            val x = points[i * 2]
            val y = points[i * 2 + 1]
            val before = (if (i == 0) count - 1 else i - 1) * 2
            val after = (if (i == count - 1) 0 else i + 1) * 2
            val inX = x - points[before]
            val inY = y - points[before + 1]
            val outX = points[after] - x
            val outY = points[after + 1] - y
            val inLength = hypot(inX, inY)
            val outLength = hypot(outX, outY)
            // Half a pixel along the normal, which is the direction of the outline turned by 90°.
            val alongX = inX / inLength + outX / outLength
            val alongY = inY / inLength + outY / outLength
            val half = outwards * 0.5f / hypot(alongX, alongY).coerceAtLeast(0.1f)
            val rampX = alongY * half
            val rampY = -alongX * half

            val far = reach / hypot(x - centerX, y - centerY).coerceAtLeast(1f)
            val at = i * VERTICES_PER_POINT * 2
            positions[at] = x - rampX
            positions[at + 1] = y - rampY
            positions[at + 2] = x + rampX
            positions[at + 3] = y + rampY
            positions[at + 4] = centerX + (x - centerX) * far
            positions[at + 5] = centerY + (y - centerY) * far
        }
    }

    private fun isNear(x: Float, y: Float, index: Int): Boolean =
        abs(points[index * 2] - x) < MIN_EDGE_PX && abs(points[index * 2 + 1] - y) < MIN_EDGE_PX

    /** 1 for an outline that runs clockwise on screen, -1 for the other way round. */
    private fun turningDirection(): Float {
        var area = 0f
        var previous = pointCount - 1
        for (i in 0 until pointCount) {
            area += points[previous * 2] * points[i * 2 + 1] - points[i * 2] * points[previous * 2 + 1]
            previous = i
        }
        return sign(area)
    }

    /** Vertex colours and triangles depend on nothing but the number of points. */
    private fun reserve(count: Int) {
        if (vertexCount == count * VERTICES_PER_POINT) return
        if (colors.size < count * VERTICES_PER_POINT) {
            val capacity = count + count / 4
            positions = FloatArray(capacity * VERTICES_PER_POINT * 2)
            colors = IntArray(capacity * VERTICES_PER_POINT) { if (it % VERTICES_PER_POINT == 0) CLEAR else OPAQUE }
            indices = ShortArray(capacity * INDICES_PER_POINT)
        }
        for (i in 0 until count) {
            val inner = i * VERTICES_PER_POINT
            val nextInner = (if (i == count - 1) 0 else i + 1) * VERTICES_PER_POINT
            addSquare(i * INDICES_PER_POINT, inner, inner + 1, nextInner, nextInner + 1)
            addSquare(i * INDICES_PER_POINT + 6, inner + 1, inner + 2, nextInner + 1, nextInner + 2)
        }
    }

    private fun addSquare(at: Int, inner: Int, outer: Int, nextInner: Int, nextOuter: Int) {
        indices[at] = inner.toShort()
        indices[at + 1] = outer.toShort()
        indices[at + 2] = nextInner.toShort()
        indices[at + 3] = nextInner.toShort()
        indices[at + 4] = outer.toShort()
        indices[at + 5] = nextOuter.toShort()
    }
}
