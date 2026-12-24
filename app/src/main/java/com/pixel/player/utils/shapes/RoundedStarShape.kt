package com.pixel.player.utils.shapes

import android.graphics.Matrix
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Shape describing star with rounded corners.
 *
 * Precomputes and caches the unit star [android.graphics.Path] per `(sides, curve, iterations)`
 * and applies rotation/scale/translation via [Matrix] so rotating stars (e.g. Home collage)
 * avoid per-frame trig loops and boxed Pair allocations, while static stars cache their [Outline].
 *
 * Note: The shape draws within the minimum of provided width and height so can't be used to create stretched shape.
 *
 * @param sides number of sides.
 * @param curve a double value between 0.0 - 1.0 for modifying star curve.
 * @param rotation  value between 0 - 360
 * @param iterations a value between 0 - 360 that determines the quality of star shape.
 */
class RoundedStarShape(
    private val sides: Int,
    private val curve: Double = 0.09,
    private val rotation: Float = 0f,
    iterations: Int = 360,
) : Shape {

    private data class UnitStarKey(
        val sides: Int,
        val curveBits: Long,
        val iterations: Int,
    )

    private companion object {
        const val TWO_PI = 2.0 * PI
        val unitPathCache = ConcurrentHashMap<UnitStarKey, android.graphics.Path>()

        fun getOrCreateUnitPath(sides: Int, curve: Double, clampedIterations: Int): android.graphics.Path {
            val key = UnitStarKey(sides, curve.toBits(), clampedIterations)
            return unitPathCache.getOrPut(key) {
                val steps = TWO_PI / clampedIterations
                android.graphics.Path().apply {
                    val startRadius = 1.0 + curve
                    moveTo(startRadius.toFloat(), 0f)
                    var t = steps
                    while (t < TWO_PI) {
                        val radial = 1.0 + curve * cos(sides * t)
                        lineTo((radial * cos(t)).toFloat(), (radial * sin(t)).toFloat())
                        t += steps
                    }
                    close()
                }
            }
        }
    }

    private val clampedIterations = min(iterations, 360).coerceAtLeast(1)
    private val radiusFactor = (0.4 * mapRange(1.0, 0.0, 0.5, 1.0, curve)).toFloat()

    private var cachedSizePacked: Long = Long.MIN_VALUE
    private var cachedOutline: Outline? = null

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val packed = size.packedValue
        val existing = cachedOutline
        if (existing != null && cachedSizePacked == packed) return existing

        val r = min(size.height, size.width) * radiusFactor
        val unitPath = getOrCreateUnitPath(sides, curve, clampedIterations)
        val path = android.graphics.Path(unitPath)
        val matrix = Matrix().apply {
            if (rotation != 0f) setRotate(-rotation)
            postScale(r, r)
            postTranslate(size.width * 0.5f, size.height * 0.5f)
        }
        path.transform(matrix)

        return Outline.Generic(path.asComposePath()).also {
            cachedSizePacked = packed
            cachedOutline = it
        }
    }

    /** The points that the outline in a box of [size] connects. */
    internal fun forEachPoint(size: Size, onPoint: (x: Float, y: Float) -> Unit) {
        val r = min(size.height, size.width) * radiusFactor
        val turned = Math.toRadians(rotation.toDouble())
        for (i in 0 until clampedIterations) {
            val t = TWO_PI * i / clampedIterations
            val radial = r * (1.0 + curve * cos(sides * t))
            onPoint(
                (size.width / 2f + radial * cos(t - turned)).toFloat(),
                (size.height / 2f + radial * sin(t - turned)).toFloat(),
            )
        }
    }

    private fun mapRange(a: Double, b: Double, c: Double, d: Double, x: Double): Double {
        return (x - a) / (b - a) * (d - c) + c
    }
}
