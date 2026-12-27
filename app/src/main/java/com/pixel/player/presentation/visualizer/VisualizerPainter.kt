package com.pixel.player.presentation.visualizer

import android.graphics.Paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import com.pixel.player.data.preferences.VisualizerStyle
import com.pixel.player.data.service.player.visualizer.VISUALIZER_BANDS
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private const val COLUMNS = 96
private const val SEGMENTS = 128
private const val PARTICLES = 110
private const val CURTAINS = 3
private const val NESTED_SHAPES = 4
private const val TWO_PI = (2 * PI).toFloat()

/**
 * Triangles with a color at every corner. Large soft or irregular forms are drawn with these: a
 * path that changes would be rasterised on the CPU and uploaded in every frame.
 */
private class TriangleStrip(maxVertices: Int) {
    private val positions = FloatArray(maxVertices * 2)
    private val colors = IntArray(maxVertices * 2)
    private val paint = Paint().apply { color = android.graphics.Color.WHITE }
    private var count = 0

    fun add(x: Float, y: Float, color: Int) {
        positions[count * 2] = x
        positions[count * 2 + 1] = y
        colors[count] = color
        count++
    }

    /** Draws what was added and starts over. */
    fun draw(canvas: Canvas) {
        canvas.nativeCanvas.drawVertices(
            android.graphics.Canvas.VertexMode.TRIANGLE_STRIP,
            count * 2,
            positions, 0,
            null, 0,
            colors, 0,
            null, 0, 0,
            paint
        )
        count = 0
    }
}

/**
 * Draws a [VisualizerMotion] in any style. Holds all buffers, so a frame allocates nothing; every
 * canvas needs its own.
 */
internal class VisualizerPainter {
    private val strip = TriangleStrip((SEGMENTS + 1) * 2)
    private val heights = FloatArray(COLUMNS + 1)
    private val columnColors = IntArray(COLUMNS + 1)
    private val curtainBase = FloatArray(COLUMNS + 1)
    private val cosines = FloatArray(SEGMENTS + 1) { cos(TWO_PI * it / SEGMENTS) }
    private val sines = FloatArray(SEGMENTS + 1) { sin(TWO_PI * it / SEGMENTS) }

    private val particleAngles = FloatArray(PARTICLES)
    private val particleOffsets = FloatArray(PARTICLES)
    private val particleSizes = FloatArray(PARTICLES)

    init {
        val random = Random(7)
        for (i in 0 until PARTICLES) {
            particleAngles[i] = random.nextFloat() * TWO_PI
            particleOffsets[i] = random.nextFloat()
            particleSizes[i] = 0.4f + 0.6f * random.nextFloat()
        }
    }

    /** [coverRadius] is the space the cover takes in the center, 0 without one. */
    fun DrawScope.draw(style: VisualizerStyle, motion: VisualizerMotion, coverRadius: Float) {
        drawRect(Color(motion.background))
        drawBackgroundGlow(motion)
        when (style) {
            VisualizerStyle.BARS -> drawBars(motion)
            VisualizerStyle.WAVE -> drawWave(motion)
            VisualizerStyle.RING -> drawRing(motion, coverRadius)
            VisualizerStyle.AURORA -> drawAurora(motion)
            VisualizerStyle.PARTICLES -> drawParticles(motion, coverRadius)
            VisualizerStyle.SHAPES -> drawShapes(motion, coverRadius)
        }
    }

    private fun DrawScope.drawBackgroundGlow(motion: VisualizerMotion) {
        val color = motion.first.withAlpha(0.10f + 0.14f * motion.glow)
        ring(center.x, center.y, 0f, size.maxDimension * 0.6f, color, motion.first.withAlpha(0f))
    }

    private fun DrawScope.drawBars(motion: VisualizerMotion) {
        val margin = size.minDimension * 0.06f
        val slot = (size.width - 2 * margin) / VISUALIZER_BANDS
        val width = slot * 0.62f
        val bottom = size.height - margin
        val reach = size.height * 0.44f * (1f + 0.08f * motion.pulse)
        for (i in 0 until VISUALIZER_BANDS) {
            val height = width + (reach - width).coerceAtLeast(0f) * motion.bands[i]
            drawRoundRect(
                color = Color(threeColors(motion, i / (VISUALIZER_BANDS - 1f))),
                topLeft = Offset(margin + slot * i + (slot - width) / 2f, bottom - height),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2f)
            )
        }
    }

    private fun DrawScope.drawWave(motion: VisualizerMotion) {
        val rest = size.minDimension * 0.012f
        val reach = size.height * 0.3f * (1f + 0.1f * motion.pulse)
        for (i in 0..COLUMNS) {
            val fromCenter = 2f * i / COLUMNS - 1f
            val distance = if (fromCenter < 0f) -fromCenter else fromCenter
            val edgeFade = 1f - distance * distance * distance
            val ripple = 0.85f + 0.15f * sin(i * 0.35f - motion.time * 2.6f)
            heights[i] = rest + reach * bandAt(motion.bands, distance) * edgeFade * ripple
            columnColors[i] = threeColors(motion, distance)
        }
        // A wide faint copy, then the wave itself, bright at its rims.
        waveRow(-1.5f, 0f, 0f, 0f, 0f, 0.22f)
        waveRow(0f, 0f, 0.22f, 1.5f, 0f, 0f)
        waveRow(-1f, 0f, 0.95f, 0f, 0f, 0.35f)
        waveRow(0f, 0f, 0.35f, 1f, 0f, 0.95f)
        val feather = density * 1.5f
        waveRow(-1f, -feather, 0f, -1f, 0f, 0.95f)
        waveRow(1f, 0f, 0.95f, 1f, feather, 0f)
    }

    /** The area between two lines at a multiple of [heights], plus an offset, from the middle. */
    private fun DrawScope.waveRow(
        fromScale: Float, fromOffset: Float, fromAlpha: Float,
        toScale: Float, toOffset: Float, toAlpha: Float
    ) {
        val middle = size.height / 2f
        for (i in 0..COLUMNS) {
            val x = size.width * i / COLUMNS
            strip.add(x, middle + heights[i] * fromScale + fromOffset, columnColors[i].withAlpha(fromAlpha))
            strip.add(x, middle + heights[i] * toScale + toOffset, columnColors[i].withAlpha(toAlpha))
        }
        strip.draw(drawContext.canvas)
    }

    private fun DrawScope.drawRing(motion: VisualizerMotion, coverRadius: Float) {
        val pulse = 1f + 0.05f * motion.pulse
        val smaller = size.minDimension
        val inner = (if (coverRadius > 0f) coverRadius + smaller * 0.03f else smaller * 0.2f) * pulse
        val reach = (smaller * 0.48f - inner).coerceAtLeast(smaller * 0.05f)
        ring(
            center.x, center.y, inner * 0.9f, inner + reach,
            motion.first.withAlpha(0.12f + 0.25f * motion.glow), motion.first.withAlpha(0f)
        )
        if (coverRadius <= 0f) drawCircle(Color(motion.first.withAlpha(0.2f)), inner * 0.88f)

        // The bass is at the top and both halves are the same.
        val count = VISUALIZER_BANDS * 2
        val width = TWO_PI * inner / count * 0.55f
        for (i in 0 until count) {
            val band = if (i < VISUALIZER_BANDS) i else count - 1 - i
            val length = width + reach * motion.bands[band]
            rotate(360f * (i + 0.5f) / count, center) {
                drawRoundRect(
                    color = Color(threeColors(motion, band / (VISUALIZER_BANDS - 1f))),
                    topLeft = Offset(center.x - width / 2f, center.y - inner - length),
                    size = Size(width, length),
                    cornerRadius = CornerRadius(width / 2f)
                )
            }
        }
    }

    private fun DrawScope.drawAurora(motion: VisualizerMotion) {
        for (curtain in 0 until CURTAINS) {
            val color = when (curtain) {
                0 -> motion.third
                1 -> motion.second
                else -> motion.first
            }
            val base = size.height * (0.46f + 0.17f * curtain)
            val sway = size.height * 0.05f
            for (i in 0..COLUMNS) {
                val across = i.toFloat() / COLUMNS
                val wander = sin(across * (4f + curtain) + motion.time * (0.35f + 0.08f * curtain) + curtain * 2f)
                val shimmer = sin(across * (13f - 2f * curtain) - motion.time * (0.6f + 0.1f * curtain) + curtain)
                // Neighbouring curtains run through the bands in opposite directions.
                val band = bandAt(motion.slowBands, if (curtain % 2 == 0) across else 1f - across)
                heights[i] = size.height * (0.16f + 0.3f * band)
                columnColors[i] = color.withAlpha(
                    (0.22f + 0.38f * motion.glow) * (0.72f + 0.28f * shimmer)
                )
                curtainBase[i] = base + sway * wander
            }
            curtainRow(-1f, 0f, -0.45f, 0.35f)
            curtainRow(-0.45f, 0.35f, 0f, 1f)
            curtainRow(0f, 1f, 0.4f, 0f)
        }
    }

    private fun DrawScope.curtainRow(fromScale: Float, fromShare: Float, toScale: Float, toShare: Float) {
        for (i in 0..COLUMNS) {
            val x = size.width * i / COLUMNS
            val color = columnColors[i]
            val alpha = (color ushr 24) / 255f
            strip.add(x, curtainBase[i] + heights[i] * fromScale, color.withAlpha(alpha * fromShare))
            strip.add(x, curtainBase[i] + heights[i] * toScale, color.withAlpha(alpha * toShare))
        }
        strip.draw(drawContext.canvas)
    }

    private fun DrawScope.drawParticles(motion: VisualizerMotion, coverRadius: Float) {
        val smaller = size.minDimension
        val start = if (coverRadius > 0f) coverRadius * 0.9f else smaller * 0.06f
        val distance = size.maxDimension * 0.6f - start
        val glowRadius = (start + smaller * 0.16f) * (1f + 0.12f * motion.pulse)
        ring(
            center.x, center.y, 0f, glowRadius,
            motion.first.withAlpha(0.35f + 0.3f * motion.glow), motion.first.withAlpha(0f)
        )
        for (i in 0 until PARTICLES) {
            // Whole steps per round, so that nothing jumps when the travelled distance starts over.
            val speed = 0.5f + 0.25f * (i % 3)
            val way = (particleOffsets[i] + motion.travel * speed) % 1f
            val angle = particleAngles[i] + 0.35f * sin(motion.time * 0.2f + i)
            val radius = start + distance * way * (0.6f + 0.4f * way)
            val alpha = (4f * way * (1f - way)).coerceAtMost(1f)
            val swell = 0.55f + 1.7f * motion.bands[i % VISUALIZER_BANDS]
            val color = when (i % 3) {
                0 -> motion.first
                1 -> motion.second
                else -> motion.third
            }
            drawCircle(
                color = Color(color.withAlpha(0.9f * alpha)),
                radius = smaller * 0.0105f * particleSizes[i] * swell,
                center = Offset(center.x + cos(angle) * radius, center.y + sin(angle) * radius)
            )
        }
    }

    private fun DrawScope.drawShapes(motion: VisualizerMotion, coverRadius: Float) {
        val largest = size.minDimension * 0.4f
        val smallest = if (coverRadius > 0f) coverRadius * 1.08f else size.minDimension * 0.12f
        for (shape in 0 until NESTED_SHAPES) {
            // The largest shape comes first and follows the treble, the innermost one the bass.
            val inward = shape / (NESTED_SHAPES - 1f)
            val energy = bandAt(motion.bands, (1f - inward) * 0.8f)
            val radius = (largest + (smallest - largest) * inward) * (0.94f + 0.14f * energy + 0.08f * motion.pulse)
            val lobes = 9 - 2 * shape
            val depth = 0.035f + 0.09f * energy
            val direction = if (shape % 2 == 0) 1f else -1f
            val turn = direction * motion.time * (0.12f + 0.04f * shape)
            val color = when (shape % 3) {
                0 -> motion.third
                1 -> motion.second
                else -> motion.first
            }
            shapeRow(radius, lobes, depth, turn, 0f, color.withAlpha(0.12f), 1f, color.withAlpha(0.5f), 0f)
            shapeRow(radius, lobes, depth, turn, 1f, color.withAlpha(0.5f), 1f, color.withAlpha(0f), density * 1.5f)
        }
    }

    /** A ring between two multiples of a wavy outline with [lobes]; the outer one is [outset] further out. */
    private fun DrawScope.shapeRow(
        radius: Float, lobes: Int, depth: Float, turn: Float,
        fromScale: Float, fromColor: Int,
        toScale: Float, toColor: Int, outset: Float
    ) {
        for (i in 0..SEGMENTS) {
            val outline = radius * (1f + depth * cos(TWO_PI * i / SEGMENTS * lobes + turn * lobes))
            val from = outline * fromScale
            val to = outline * toScale + outset
            strip.add(center.x + cosines[i] * from, center.y + sines[i] * from, fromColor)
            strip.add(center.x + cosines[i] * to, center.y + sines[i] * to, toColor)
        }
        strip.draw(drawContext.canvas)
    }

    private fun DrawScope.ring(x: Float, y: Float, inner: Float, outer: Float, innerColor: Int, outerColor: Int) {
        for (i in 0..SEGMENTS) {
            strip.add(x + cosines[i] * inner, y + sines[i] * inner, innerColor)
            strip.add(x + cosines[i] * outer, y + sines[i] * outer, outerColor)
        }
        strip.draw(drawContext.canvas)
    }

    /** The first color at 0, the second in the middle, the third at 1. */
    private fun threeColors(motion: VisualizerMotion, position: Float): Int =
        if (position < 0.5f) {
            mixArgb(motion.first, motion.second, position * 2f)
        } else {
            mixArgb(motion.second, motion.third, position * 2f - 1f)
        }

    /** The value between two bands, on a smooth curve through all of them. */
    private fun bandAt(bands: FloatArray, position: Float): Float {
        val exact = position.coerceIn(0f, 1f) * (bands.size - 1)
        val below = min(exact.toInt(), bands.size - 2)
        val share = exact - below
        val smooth = share * share * (3f - 2f * share)
        return bands[below] + (bands[below + 1] - bands[below]) * smooth
    }
}
