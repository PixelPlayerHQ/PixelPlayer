package com.pixel.player.presentation.equalizer

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.pixel.player.data.equalizer.EqualizerDsp
import kotlin.math.abs

/**
 * Slopes for a smooth curve through [ys] at even [step]s that never passes the values it connects
 * (monotone cubic), so a single raised band does not bend its neighbours past their own level.
 */
internal fun monotoneSlopes(ys: FloatArray, step: Float, out: FloatArray) {
    val last = ys.lastIndex
    for (i in 0..last) {
        val before = if (i > 0) (ys[i] - ys[i - 1]) / step else 0f
        val after = if (i < last) (ys[i + 1] - ys[i]) / step else 0f
        out[i] = when {
            i == 0 || i == last || before * after <= 0f -> 0f
            // The harmonic mean stays below three times the smaller slope, which rules out overshoot.
            else -> 2f * before * after / (before + after)
        }
    }
}

/** Replaces this path with the curve through [ys], from [startX] in even [step]s. */
internal fun Path.setCurve(ys: FloatArray, startX: Float, step: Float, slopes: FloatArray) {
    monotoneSlopes(ys, step, slopes)
    rewind()
    moveTo(startX, ys[0])
    val third = step / 3f
    for (i in 0 until ys.lastIndex) {
        val x = startX + step * i
        cubicTo(
            x + third, ys[i] + slopes[i] * third,
            x + step - third, ys[i + 1] - slopes[i + 1] * third,
            x + step, ys[i + 1],
        )
    }
}

/** A preset's shape at a glance, for lists. Decorative: the row names the preset. */
@Composable
internal fun MiniCurve(bands: List<Int>, color: Color, zeroColor: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier.drawWithCache {
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val inset = stroke.width
            val middle = size.height / 2f
            // Most presets stay within 9 dB; scaling to the full range would flatten them all.
            val range = bands.maxOf { abs(it) }.coerceIn(9, EqualizerDsp.MAX_BAND_DB)
            val perDb = (middle - inset) / range
            val ys = FloatArray(bands.size) { middle - bands[it] * perDb }
            val path = Path().apply {
                setCurve(ys, inset, (size.width - 2 * inset) / (bands.size - 1), FloatArray(bands.size))
            }
            onDrawBehind {
                drawLine(zeroColor, Offset(inset, middle), Offset(size.width - inset, middle), 1.dp.toPx())
                drawPath(path, color, style = stroke)
            }
        },
    )
}
