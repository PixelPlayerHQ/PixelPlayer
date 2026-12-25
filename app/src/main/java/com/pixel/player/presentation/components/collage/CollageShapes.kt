package com.pixel.player.presentation.components.collage

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Immutable
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.toPath

/**
 * A collage shape as a mask. A spinning mask is scaled so the circle it sweeps when turned about
 * its own centre ([reach]) exactly fills the slot: the slot's circle is therefore the true limit
 * of the shape at every angle, which is what the layouts are checked against. A fixed mask is
 * stretched over its slot's box.
 */
@Immutable
internal class CollageMask(private val polygon: RoundedPolygon, private val spins: Boolean) {
    private val reach: Float
    private val left: Float
    private val top: Float
    private val boundsWidth: Float
    private val boundsHeight: Float

    init {
        val max = polygon.calculateMaxBounds(FloatArray(4))
        reach = ((max[2] - max[0]) / 2f).coerceAtLeast(1e-4f)
        val bounds = polygon.calculateBounds(FloatArray(4))
        left = bounds[0]
        top = bounds[1]
        boundsWidth = (bounds[2] - bounds[0]).coerceAtLeast(1e-4f)
        boundsHeight = (bounds[3] - bounds[1]).coerceAtLeast(1e-4f)
    }

    /** The mask's outline inside a [size] box, turned [angleDegrees] about its centre. */
    fun path(size: Size, angleDegrees: Float = 0f): Path {
        val matrix = Matrix()
        if (spins) {
            val scale = minOf(size.width, size.height) / (2f * reach)
            matrix.translate(size.width / 2f, size.height / 2f)
            if (angleDegrees != 0f) matrix.rotateZ(angleDegrees)
            matrix.scale(scale, scale)
            matrix.translate(-polygon.centerX, -polygon.centerY)
        } else {
            matrix.scale(size.width / boundsWidth, size.height / boundsHeight)
            matrix.translate(-left, -top)
        }
        return polygon.toPath().asComposePath().apply { transform(matrix) }
    }

    /** Adds the outline of [path] to [ring], not turned. */
    fun addTo(ring: OutlineRing, size: Size) {
        if (spins) {
            val scale = minOf(size.width, size.height) / (2f * reach)
            val x = size.width / 2f - polygon.centerX * scale
            val y = size.height / 2f - polygon.centerY * scale
            polygon.cubics.forEach { ring.addCurve(it, scale, scale, x, y) }
        } else {
            val scaleX = size.width / boundsWidth
            val scaleY = size.height / boundsHeight
            polygon.cubics.forEach { ring.addCurve(it, scaleX, scaleY, -left * scaleX, -top * scaleY) }
        }
    }

    /** A [Shape] for [angleDegrees]. */
    fun shapeAt(angleDegrees: Float = 0f): Shape = PathShape { size -> path(size, angleDegrees) }
}

/** A morph between two shapes, stretched over a slot's box; progress 0 is the first shape, 1 the second. */
@Immutable
internal class MorphMask(from: RoundedPolygon, to: RoundedPolygon) {
    private val morph = Morph(from.normalized(), to.normalized())

    /** Adds the outline at [progress] to [ring], for a box of [size]. */
    fun addTo(ring: OutlineRing, size: Size, progress: Float) {
        morph.forEachCubic(progress.coerceIn(0f, 1f)) { ring.addCurve(it, size.width, size.height, 0f, 0f) }
    }

    fun shapeAt(progress: Float): Shape = PathShape { size ->
        val path = morph.toPath(progress.coerceIn(0f, 1f))
        path.transform(android.graphics.Matrix().apply { setScale(size.width, size.height) })
        path.asComposePath()
    }
}

private class PathShape(private val path: (Size) -> Path) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(path(size))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal object CollageShapes {

    private val masks = HashMap<CollageShapeId, CollageMask>()
    private val fixedShapes = HashMap<CollageShapeId, Shape>()
    private val morphs = HashMap<Pair<CollageShapeId, CollageShapeId>, MorphMask>()

    fun mask(id: CollageShapeId): CollageMask =
        masks.getOrPut(id) { CollageMask(polygonFor(id), id.spins) }

    fun morph(from: CollageShapeId, to: CollageShapeId): MorphMask =
        morphs.getOrPut(from to to) { MorphMask(polygonFor(from), polygonFor(to)) }

    /** The resting shape of [id] as a clip. */
    fun fixedShape(id: CollageShapeId): Shape = fixedShapes.getOrPut(id) {
        val corners = id.corners ?: return@getOrPut mask(id).shapeAt(0f)
        AbsoluteRoundedCornerShape(
            topLeftPercent = corners[0],
            topRightPercent = corners[1],
            bottomRightPercent = corners[2],
            bottomLeftPercent = corners[3],
        )
    }

    /** The resting outline of [id] inside [size], for drawings of a pattern. */
    fun path(id: CollageShapeId, size: Size): Path {
        val corners = id.corners ?: return mask(id).path(size)
        val shorter = minOf(size.width, size.height)
        fun radius(percent: Int) = CornerRadius(shorter * percent / 100f)
        return Path().apply {
            addRoundRect(
                RoundRect(
                    0f, 0f, size.width, size.height,
                    radius(corners[0]), radius(corners[1]), radius(corners[2]), radius(corners[3]),
                )
            )
        }
    }

    private fun polygonFor(id: CollageShapeId): RoundedPolygon = when (id) {
        CollageShapeId.COOKIE_4 -> MaterialShapes.Cookie4Sided
        CollageShapeId.COOKIE_6 -> MaterialShapes.Cookie6Sided
        CollageShapeId.COOKIE_7 -> MaterialShapes.Cookie7Sided
        CollageShapeId.COOKIE_9 -> MaterialShapes.Cookie9Sided
        CollageShapeId.COOKIE_12 -> MaterialShapes.Cookie12Sided
        CollageShapeId.SUNNY -> MaterialShapes.Sunny
        CollageShapeId.VERY_SUNNY -> MaterialShapes.VerySunny
        CollageShapeId.FLOWER -> MaterialShapes.Flower
        CollageShapeId.SOFT_BURST -> MaterialShapes.SoftBurst
        CollageShapeId.CLOVER_4 -> MaterialShapes.Clover4Leaf
        CollageShapeId.CLOVER_8 -> MaterialShapes.Clover8Leaf
        CollageShapeId.CIRCLE -> MaterialShapes.Circle
        CollageShapeId.SQUIRCLE ->
            RoundedPolygon.rectangle(width = 2f, height = 2f, rounding = CornerRounding(0.62f, smoothing = 1f))
        CollageShapeId.HEART -> MaterialShapes.Heart
        CollageShapeId.PUFFY -> MaterialShapes.Puffy
        CollageShapeId.DIAMOND -> MaterialShapes.Diamond
        else -> error("$id is a rounded box, not a polygon")
    }
}
