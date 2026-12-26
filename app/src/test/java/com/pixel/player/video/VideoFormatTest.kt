package com.pixel.player.video

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VideoFormatTest {
    @Test
    fun `durations show hours only when needed`() {
        assertEquals("0:00", formatVideoDuration(0))
        assertEquals("4:05", formatVideoDuration(245_000))
        assertEquals("1:02:09", formatVideoDuration(3_729_000))
    }

    @Test
    fun `videos resume only from the middle`() {
        assertFalse(shouldResumeVideo(2_000, 100_000))
        assertTrue(shouldResumeVideo(50_000, 100_000))
        assertFalse(shouldResumeVideo(97_000, 100_000))
        assertFalse(shouldResumeVideo(50_000, 0))
    }

    @Test
    fun `shorts are upright videos of up to a minute`() {
        assertTrue(isShortVideo(isPortrait = true, durationMs = 60_400))
        assertFalse(isShortVideo(isPortrait = true, durationMs = 61_000))
        assertFalse(isShortVideo(isPortrait = false, durationMs = 20_000))
    }

    @Test
    fun `chapter ten follows chapter nine`() {
        assertEquals(
            listOf("Cap 1.mp4", "cap 2.mp4", "Cap 9.mp4", "Cap 10.mp4"),
            listOf("Cap 10.mp4", "Cap 9.mp4", "cap 2.mp4", "Cap 1.mp4").sortedWith(NaturalOrder),
        )
    }
}
