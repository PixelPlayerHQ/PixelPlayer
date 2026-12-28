package com.pixel.player.data.media

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AudioWindowTest {

    private val window = AudioWindow(startMs = 1_000, endMs = 2_000)

    @Test
    fun `cuts decoded buffers at both ends of the window`() {
        assertThat(window.framesIn(bufferStartUs = 0, frameCount = 500, sampleRate = 1_000)).isEmpty()
        assertThat(window.framesIn(bufferStartUs = 900_000, frameCount = 500, sampleRate = 1_000)).isEqualTo(100..499)
        assertThat(window.framesIn(bufferStartUs = 1_200_000, frameCount = 500, sampleRate = 1_000)).isEqualTo(0..499)
        assertThat(window.framesIn(bufferStartUs = 1_800_000, frameCount = 500, sampleRate = 1_000)).isEqualTo(0..199)
        assertThat(window.framesIn(bufferStartUs = 2_000_000, frameCount = 500, sampleRate = 1_000)).isEmpty()
    }

    @Test
    fun `neighbouring windows share every frame between them exactly once`() {
        val next = AudioWindow(startMs = 2_000, endMs = 3_000)
        val first = window.framesIn(bufferStartUs = 1_987_654, frameCount = 4_096, sampleRate = 44_100)
        val second = next.framesIn(bufferStartUs = 1_987_654, frameCount = 4_096, sampleRate = 44_100)

        assertThat(first.first).isEqualTo(0)
        assertThat(second.first).isEqualTo(first.last + 1)
        assertThat(second.last).isEqualTo(4_095)
    }
}
