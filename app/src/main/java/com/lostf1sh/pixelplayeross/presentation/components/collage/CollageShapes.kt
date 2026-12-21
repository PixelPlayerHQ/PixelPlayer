package com.lostf1sh.pixelplayeross.presentation.components.collage

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.foundation.shape.RoundedCornerShape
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
internal class CollageMask(polygon: RoundedPolygon, private val spins: Boolean) {
    private val base: Path = polygon.toPath().asComposePath()

    private val centerX = polygon.centerX
    private val centerY = polygon.centerY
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
            matrix.translate(-centerX, -centerY)
        } else {
            matrix.scale(size.width / boundsWidth, size.height / boundsHeight)
            matrix.translate(-left, -top)
        }
        return Path().apply {
            addPath(base)
            transform(matrix)
        }
    }

    /** A [Shape] for [angleDegrees]; cheap enough to build per frame for a handful of slots. */
    fun shapeAt(angleDegrees: Float = 0f): Shape = MaskShape(this, angleDegrees)
}

private class MaskShape(private val mask: CollageMask, private val angle: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(mask.path(size, angle))
}

/** A morph between two shapes, stretched over a slot's box; [progress] 0 is the first shape, 1 the second. */
internal class MorphMask(from: RoundedPolygon, to: RoundedPolygon) {
    private val morph = Morph(from.normalized(), to.normalized())

    fun path(size: Size, progress: Float): Path {
        val path = morph.toPath(progress.coerceIn(0f, 1f)).asComposePath()
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return path
    }

    fun shapeAt(progress: Float): Shape = MorphMaskShape(this, progress)
}

private class MorphMaskShape(private val mask: MorphMask, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(mask.path(size, progress))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal object CollageShapes {

    private val masks: Map<CollageShapeId, CollageMask> by lazy {
        CollageShapeId.entries
            .filter { it.corners == null }
            .associateWith { CollageMask(polygonFor(it), it.spins) }
    }

    private val morphs = HashMap<Pair<CollageShapeId, CollageShapeId>, MorphMask>()

    fun mask(id: CollageShapeId): CollageMask = masks.getValue(id)

    fun morph(from: CollageShapeId, to: CollageShapeId): MorphMask =
        morphs.getOrPut(from to to) { MorphMask(polygonFor(from), polygonFor(to)) }

    /** The resting shape of [id] as a clip. */
    fun fixedShape(id: CollageShapeId): Shape {
        val corners = id.corners ?: return mask(id).shapeAt(0f)
        return RoundedCornerShape(
            topStartPercent = corners[0],
            topEndPercent = corners[1],
            bottomEndPercent = corners[2],
            bottomStartPercent = corners[3],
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
