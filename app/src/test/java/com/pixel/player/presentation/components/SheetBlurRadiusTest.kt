package com.pixel.player.presentation.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SheetBlurRadiusTest {

    private fun radius(offset: Float, sheetHeight: Int, restsHalfOpen: Boolean = false) = sheetBlurRadius(
        offset = offset,
        windowHeight = 2000,
        sheetHeight = sheetHeight,
        restsHalfOpen = restsHalfOpen,
        maxRadius = 60
    )

    @Test
    fun `hidden sheet does not blur`() {
        assertEquals(0, radius(offset = 2000f, sheetHeight = 600))
    }

    @Test
    fun `sheet that is not measured yet does not blur`() {
        assertEquals(0, radius(offset = 0f, sheetHeight = 0))
    }

    @Test
    fun `short sheet blurs fully once it is open`() {
        assertEquals(30, radius(offset = 1700f, sheetHeight = 600))
        assertEquals(60, radius(offset = 1400f, sheetHeight = 600))
        assertEquals(60, radius(offset = 1400f, sheetHeight = 600, restsHalfOpen = true))
    }

    @Test
    fun `half open sheet blurs as much as a fully open one`() {
        assertEquals(60, radius(offset = 1000f, sheetHeight = 1800, restsHalfOpen = true))
        assertEquals(60, radius(offset = 200f, sheetHeight = 1800, restsHalfOpen = true))
    }

    @Test
    fun `tall sheet without a half open stop reaches full blur at the top`() {
        assertEquals(30, radius(offset = 1100f, sheetHeight = 1800))
        assertEquals(60, radius(offset = 200f, sheetHeight = 1800))
    }

    @Test
    fun `a blur inside the sheet blur only adds what is missing`() {
        assertEquals(50f, blurRadiusInside(outerRadiusPx = 0f, radiusPx = 50f))
        assertEquals(40f, blurRadiusInside(outerRadiusPx = 30f, radiusPx = 50f))
        assertEquals(0f, blurRadiusInside(outerRadiusPx = 50f, radiusPx = 50f))
        assertEquals(0f, blurRadiusInside(outerRadiusPx = 60f, radiusPx = 50f))
    }

    @Test
    fun `content follows the strongest open sheet until all are closed`() {
        val blur = SheetContentBlur()
        val first = blur.newSheet()
        val second = blur.newSheet()

        first(20)
        second(60)
        assertEquals(60f, blur.radiusPx.value)
        second(0)
        assertEquals(20f, blur.radiusPx.value)
        first(0)
        assertEquals(0f, blur.radiusPx.value)
    }

    @Test
    fun `sheet dragged past its ends stays within the range`() {
        assertEquals(0, radius(offset = 2100f, sheetHeight = 600))
        assertEquals(60, radius(offset = 1300f, sheetHeight = 600))
    }
}
