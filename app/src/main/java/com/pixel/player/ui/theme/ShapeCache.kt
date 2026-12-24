package com.pixel.player.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath

/** Shared expressive shapes. For corners see [appCornerShape]. */
object ShapeCache {
    /** M3 Expressive cookie — artist/people avatars and placeholders */
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    val expressiveAvatar: Shape = RoundedPolygonShape(MaterialShapes.Cookie9Sided)

    /** M3 Expressive clover — folder/collection icon containers */
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    val expressiveClover: Shape = RoundedPolygonShape(MaterialShapes.Clover8Leaf)

    /** M3 Expressive soft burst — empty-state hero icon containers */
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    val expressiveHero: Shape = RoundedPolygonShape(MaterialShapes.SoftBurst)
}

/**
 * Singleton-friendly alternative to material3's @Composable RoundedPolygon.toShape():
 * the normalized (0..1 bounds) polygon path is computed once and scaled outlines are
 * cached per measured size, avoiding repeated Matrix/Path allocations across scrolling rows.
 */
private class RoundedPolygonShape(polygon: RoundedPolygon) : Shape {
    private val basePath = polygon.toPath().asComposePath()
    private val lock = Any()
    private var lastSizePacked: Long = Long.MIN_VALUE
    private var lastOutline: Outline.Generic? = null
    private val outlineCache = object : LinkedHashMap<Long, Outline.Generic>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Outline.Generic>?): Boolean =
            size > 4
    }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val packed = size.packedValue
        synchronized(lock) {
            if (packed == lastSizePacked) {
                lastOutline?.let { return it }
            }
            outlineCache[packed]?.let { cached ->
                lastSizePacked = packed
                lastOutline = cached
                return cached
            }
        }
        val matrix = Matrix()
        matrix.scale(size.width, size.height)
        val path = Path()
        path.addPath(basePath)
        path.transform(matrix)
        val outline = Outline.Generic(path)
        synchronized(lock) {
            outlineCache[packed] = outline
            lastSizePacked = packed
            lastOutline = outline
        }
        return outline
    }
}
