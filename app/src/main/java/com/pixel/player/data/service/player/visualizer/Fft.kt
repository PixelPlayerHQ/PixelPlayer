package com.pixel.player.data.service.player.visualizer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** In-place radix-2 FFT of a fixed [size], a power of two. Allocates nothing after creation. */
internal class Fft(val size: Int) {
    private val cosines = FloatArray(size / 2) { cos(2.0 * PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { sin(2.0 * PI * it / size).toFloat() }
    private val reversed: IntArray

    init {
        require(size >= 2 && size and (size - 1) == 0) { "Not a power of two: $size" }
        val shift = 32 - Integer.numberOfTrailingZeros(size)
        reversed = IntArray(size) { Integer.reverse(it) ushr shift }
    }

    fun transform(real: FloatArray, imaginary: FloatArray) {
        for (i in 0 until size) {
            val j = reversed[i]
            if (j > i) {
                val r = real[i]
                real[i] = real[j]
                real[j] = r
                val m = imaginary[i]
                imaginary[i] = imaginary[j]
                imaginary[j] = m
            }
        }
        var half = 1
        while (half < size) {
            val stride = size / (half * 2)
            var group = 0
            while (group < size) {
                for (k in 0 until half) {
                    val c = cosines[k * stride]
                    val s = sines[k * stride]
                    val upper = group + k
                    val lower = upper + half
                    val r = real[lower] * c + imaginary[lower] * s
                    val m = imaginary[lower] * c - real[lower] * s
                    real[lower] = real[upper] - r
                    imaginary[lower] = imaginary[upper] - m
                    real[upper] += r
                    imaginary[upper] += m
                }
                group += half * 2
            }
            half *= 2
        }
    }
}
