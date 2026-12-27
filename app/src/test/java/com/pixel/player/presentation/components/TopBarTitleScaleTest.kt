package com.pixel.player.presentation.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TopBarTitleScaleTest {

    @Test
    fun `a title that fits keeps its size`() {
        assertEquals(1f, topBarTitleScale(naturalWidthPx = 300f, availableWidthPx = 300f))
    }

    @Test
    fun `a title that is a little too long shrinks until it fits with its rounded pixels`() {
        assertTrue(330f * topBarTitleScale(naturalWidthPx = 330f, availableWidthPx = 300f) <= 299f)
    }

    @Test
    fun `a much longer title wraps instead of getting tiny`() {
        assertEquals(0.78f, topBarTitleScale(naturalWidthPx = 3000f, availableWidthPx = 300f))
    }
}
