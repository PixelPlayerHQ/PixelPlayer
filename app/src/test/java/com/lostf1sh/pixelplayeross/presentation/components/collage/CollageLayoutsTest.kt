package com.lostf1sh.pixelplayeross.presentation.components.collage

import com.google.common.truth.Truth.assertWithMessage
import com.lostf1sh.pixelplayeross.data.preferences.CollagePattern
import com.lostf1sh.pixelplayeross.data.preferences.CollageSpacing
import kotlin.math.abs
import org.junit.jupiter.api.Test

class CollageLayoutsTest {

    private val shapePatterns = CollagePattern.entries.filter { it.isShapePattern }

    /** Every moment of a motion: dynamic grids are sampled across a whole cycle. */
    private val cycles = (0..50).map { it / 50f }

    @Test
    fun `every shape pattern has one slot per song`() {
        shapePatterns.forEach { pattern ->
            assertWithMessage("$pattern").that(CollageLayouts.slotsFor(pattern)).hasSize(6)
        }
    }

    @Test
    fun `shapes never touch at any spacing or moment`() {
        shapePatterns.forEach { pattern ->
            val layout = CollageLayouts.layoutFor(pattern)
            CollageSpacing.entries.forEach { spacing ->
                cycles.forEach { cycle ->
                    val footprints = CollageLayouts.footprints(layout, cycle, spacing.shapeScale)
                    for (i in footprints.indices) for (j in i + 1 until footprints.size) {
                        val gap = CollageLayouts.clearance(footprints[i], footprints[j])
                        assertWithMessage("$pattern/$spacing@$cycle: slots $i and $j are only $gap apart")
                            .that(gap).isAtLeast(CollageLayouts.MIN_GAP - 1e-4f)
                    }
                }
            }
        }
    }

    @Test
    fun `shapes stay inside the stage at every moment`() {
        shapePatterns.forEach { pattern ->
            val layout = CollageLayouts.layoutFor(pattern)
            cycles.forEach { cycle ->
                CollageLayouts.footprints(layout, cycle, 1f).forEachIndexed { index, footprint ->
                    assertWithMessage("$pattern slot $index at $cycle")
                        .that(CollageLayouts.edgeClearance(footprint)).isAtLeast(-1e-4f)
                }
            }
        }
    }

    @Test
    fun `spinning shapes are square and can spin`() {
        shapePatterns.forEach { pattern ->
            CollageLayouts.slotsFor(pattern).filter { it.motion == SlotMotion.SPIN }.forEach {
                assertWithMessage("$pattern ${it.shape}").that(it.h).isEqualTo(it.w)
                assertWithMessage("$pattern ${it.shape} cannot spin").that(it.shape.spins).isTrue()
            }
        }
    }

    @Test
    fun `morphing pieces name what they morph into`() {
        shapePatterns.forEach { pattern ->
            CollageLayouts.slotsFor(pattern).forEach {
                assertWithMessage("$pattern ${it.shape}")
                    .that(it.morphTo != null).isEqualTo(it.motion == SlotMotion.MORPH)
            }
        }
    }

    @Test
    fun `resizing grids really resize`() {
        listOf(CollagePattern.FLUX, CollagePattern.SEESAW).forEach { pattern ->
            val layout = CollageLayouts.layoutFor(pattern)
            assertWithMessage("$pattern").that(layout.isDynamic).isTrue()
            val first = layout.rects(0f)
            val widest = cycles.maxOf { c ->
                val rects = layout.rects(c)
                rects.indices.maxOf { i -> abs(rects[i].h - first[i].h) + abs(rects[i].w - first[i].w) }
            }
            assertWithMessage("$pattern only moves $widest").that(widest).isGreaterThan(0.1f)
        }
    }
}
