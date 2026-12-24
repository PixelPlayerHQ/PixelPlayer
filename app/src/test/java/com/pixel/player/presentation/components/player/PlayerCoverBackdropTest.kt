package com.pixel.player.presentation.components.player

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import kotlin.math.pow

class PlayerCoverBackdropTest {

    private val size = 96

    private fun blurAndTone(cover: IntArray, container: Int): IntArray {
        blur(cover, size)
        return toned(cover, container)
    }

    private fun contrast(a: Int, b: Int): Double {
        fun channel(value: Int): Double {
            val c = value / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        fun luminance(argb: Int) = 0.2126 * channel(argb shr 16 and 0xFF) +
            0.7152 * channel(argb shr 8 and 0xFF) + 0.0722 * channel(argb and 0xFF)
        val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    @Test
    fun `text and toolbar stand out on any cover, in dark and light themes`() {
        val covers = mapOf(
            "white" to { _: Int -> 0xFFFFFFFF.toInt() },
            "black" to { _: Int -> 0xFF000000.toInt() },
            "black and white" to { i: Int -> if (i % size < size / 2) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() },
            "vivid" to { i: Int -> if (i / size < size / 2) 0xFFFFFF00.toInt() else 0xFF0000FF.toInt() },
        )
        // Container, text and toolbar of a Material 3 purple scheme, dark and light.
        val themes = listOf(
            Triple(0xFF4F378B.toInt(), 0xFFEADDFF.toInt(), 0xFF381E72.toInt()),
            Triple(0xFFEADDFF.toInt(), 0xFF4F378B.toInt(), 0xFFFFFFFF.toInt()),
        )

        for ((name, cover) in covers) for ((container, text, toolbar) in themes) {
            val pixels = blurAndTone(IntArray(size * size, cover), container)
            val case = "$name cover on ${Integer.toHexString(container)}"
            assertWithMessage("$case, text").that(pixels.minOf { contrast(it, text) }).isAtLeast(4.5)
            assertWithMessage("$case, toolbar").that(pixels.minOf { contrast(it, toolbar) }).isAtLeast(1.15)
        }
    }

    @Test
    fun `the cover's colors stay where they are in the cover`() {
        val cover = IntArray(size * size) { if (it % size < size / 2) 0xFFE02020.toInt() else 0xFF2040E0.toInt() }

        val pixels = blurAndTone(cover, 0xFF444444.toInt())

        val left = pixels[size * size / 2]
        val right = pixels[size * size / 2 + size - 1]
        assertThat(left shr 16 and 0xFF).isGreaterThan(2 * (left and 0xFF))
        assertThat(right and 0xFF).isGreaterThan(2 * (right shr 16 and 0xFF))
    }

    @Test
    fun `a black cover takes the player's own color instead of amplified noise`() {
        val container = 0xFF4F378B.toInt()

        val pixels = blurAndTone(IntArray(size * size) { 0xFF000000.toInt() }, container)

        val color = pixels.toSet().single()
        assertThat(contrast(color, container)).isLessThan(1.2)
        assertThat(color and 0xFF).isGreaterThan((color shr 8 and 0xFF) * 3 / 2)
    }
}
