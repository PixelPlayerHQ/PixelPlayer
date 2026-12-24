package com.pixel.player.data.equalizer

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Biquad designs from Robert Bristow-Johnson's "Audio EQ Cookbook", normalised by a0 and written
 * as five consecutive values b0, b1, b2, a1, a2. Shelves take Q like AutoEq's results do
 * (Q = 1/√2 is the cookbook's steepest shelf without overshoot, slope S = 1).
 */
internal object Biquad {

    const val PEAKING = 0
    const val LOW_SHELF = 1
    const val HIGH_SHELF = 2

    /** Writes the identity filter: what a 0 dB filter of any type is. */
    fun identity(out: DoubleArray, o: Int) {
        out[o] = 1.0; out[o + 1] = 0.0; out[o + 2] = 0.0; out[o + 3] = 0.0; out[o + 4] = 0.0
    }

    fun design(type: Int, sampleRate: Int, hz: Double, gainDb: Double, q: Double, out: DoubleArray, o: Int) {
        if (gainDb == 0.0 || sampleRate <= 0) {
            identity(out, o)
            return
        }
        val a = 10.0.pow(gainDb / 40)
        val w0 = 2 * PI * hz / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2 * q)
        when (type) {
            LOW_SHELF -> {
                val twoSqrtAAlpha = 2 * sqrt(a) * alpha
                val a0 = (a + 1) + (a - 1) * cosW + twoSqrtAAlpha
                out[o] = a * ((a + 1) - (a - 1) * cosW + twoSqrtAAlpha) / a0
                out[o + 1] = 2 * a * ((a - 1) - (a + 1) * cosW) / a0
                out[o + 2] = a * ((a + 1) - (a - 1) * cosW - twoSqrtAAlpha) / a0
                out[o + 3] = -2 * ((a - 1) + (a + 1) * cosW) / a0
                out[o + 4] = ((a + 1) + (a - 1) * cosW - twoSqrtAAlpha) / a0
            }
            HIGH_SHELF -> {
                val twoSqrtAAlpha = 2 * sqrt(a) * alpha
                val a0 = (a + 1) - (a - 1) * cosW + twoSqrtAAlpha
                out[o] = a * ((a + 1) + (a - 1) * cosW + twoSqrtAAlpha) / a0
                out[o + 1] = -2 * a * ((a - 1) + (a + 1) * cosW) / a0
                out[o + 2] = a * ((a + 1) + (a - 1) * cosW - twoSqrtAAlpha) / a0
                out[o + 3] = 2 * ((a - 1) - (a + 1) * cosW) / a0
                out[o + 4] = ((a + 1) - (a - 1) * cosW - twoSqrtAAlpha) / a0
            }
            else -> {
                val a0 = 1 + alpha / a
                out[o] = (1 + alpha * a) / a0
                out[o + 1] = -2 * cosW / a0
                out[o + 2] = (1 - alpha * a) / a0
                out[o + 3] = -2 * cosW / a0
                out[o + 4] = (1 - alpha / a) / a0
            }
        }
    }

    /**
     * Where a shelf with a [q] above 1/√2 is loudest. Even a cutting shelf boosts there.
     * The magnitude has two extrema, a peak and a dip, at reciprocal distances from [hz].
     */
    fun shelfPeakHz(type: Int, sampleRate: Int, hz: Double, gainDb: Double, q: Double): Double {
        val a = 10.0.pow(gainDb / 40)
        val b = 2 * a - a / (q * q)
        val s = 1 + a * a
        val distance = sqrt((s + sqrt(s * s - b * b)) / b)
        val isAbove = (type == LOW_SHELF) == (gainDb < 0)
        return sampleRate / PI * atan(tan(PI * hz / sampleRate) * if (isAbove) distance else 1 / distance)
    }

    /** Power gain |H(e^jw)|² of the biquad at [o] for angular frequency [w] (radians/sample). */
    fun powerGain(c: DoubleArray, o: Int, cos1: Double, sin1: Double, cos2: Double, sin2: Double): Double {
        val b0 = c[o]
        val b1 = c[o + 1]
        val b2 = c[o + 2]
        val a1 = c[o + 3]
        val a2 = c[o + 4]
        val numRe = b0 + b1 * cos1 + b2 * cos2
        val numIm = b1 * sin1 + b2 * sin2
        val denRe = 1 + a1 * cos1 + a2 * cos2
        val denIm = a1 * sin1 + a2 * sin2
        return (numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm)
    }
}

/**
 * Response in dB of [filters] plus [preampDb] at each of [frequenciesHz], as the DSP would render
 * it at [sampleRate]. For drawing the curve; not used on the audio path.
 */
fun parametricResponseDb(
    filters: List<ParametricFilter>,
    preampDb: Double,
    frequenciesHz: DoubleArray,
    sampleRate: Int = 48_000,
): DoubleArray {
    val coefficients = DoubleArray(filters.size * 5)
    filters.forEachIndexed { i, filter ->
        val f = filter.sanitized()
        Biquad.design(f.type.biquadType(), sampleRate, f.frequencyHz, f.gainDb, f.q, coefficients, i * 5)
    }
    return DoubleArray(frequenciesHz.size) { p ->
        val w = 2 * PI * frequenciesHz[p] / sampleRate
        val cos1 = cos(w)
        val sin1 = sin(w)
        val cos2 = cos(2 * w)
        val sin2 = sin(2 * w)
        var power = 1.0
        for (i in filters.indices) power *= Biquad.powerGain(coefficients, i * 5, cos1, sin1, cos2, sin2)
        preampDb + 10 * log10(power)
    }
}
