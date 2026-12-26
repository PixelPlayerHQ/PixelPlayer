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
}
