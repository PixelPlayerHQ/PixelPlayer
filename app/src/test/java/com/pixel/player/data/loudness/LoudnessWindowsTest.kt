package com.pixel.player.data.loudness

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.media.AudioWindow
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import org.junit.jupiter.api.Test

class LoudnessWindowsTest {

    @Test
    fun `every track of an image is measured on its own in one pass`() {
        val quiet = AudioWindow(0, 10_000)
        val loud = AudioWindow(10_000, 20_000)
        val windows = LoudnessWindows(listOf(loud, quiet, null), RATE, channelCount = 2)

        play(windows, seconds = 20) { second -> if (second < 10) -30.0 else -12.0 }

        val (loudResult, quietResult, wholeResult) = windows.results().map {
            (it as LoudnessAnalysis.Measured).loudness.integratedLufs
        }
        assertThat(loudResult).isWithin(0.1).of(-12.0)
        assertThat(quietResult).isWithin(0.1).of(-30.0)
        // The relative gate drops the quiet half.
        assertThat(wholeResult).isWithin(0.2).of(-12.0)
    }

    @Test
    fun `a silent track and one behind the end of the file have no loudness`() {
        val windows = LoudnessWindows(
            listOf(AudioWindow(0, 2_000), AudioWindow(2_000, 4_000), AudioWindow(60_000, 90_000)),
            RATE,
            channelCount = 2
        )

        play(windows, seconds = 4) { second -> if (second < 2) null else -20.0 }

        val results = windows.results()
        assertThat(results[0]).isEqualTo(LoudnessAnalysis.Unmeasurable)
        assertThat(results[1]).isInstanceOf(LoudnessAnalysis.Measured::class.java)
        assertThat(results[2]).isEqualTo(LoudnessAnalysis.Unmeasurable)
    }

    @Test
    fun `only the part of the file that is needed is decoded`() {
        val windows = listOf(AudioWindow(30_000, 40_000), AudioWindow(20_000, 30_000))

        assertThat(LoudnessWindows.startUs(windows)).isEqualTo(20_000_000L)
        assertThat(LoudnessWindows(windows, RATE, 2).isPast(39_999_999)).isFalse()
        assertThat(LoudnessWindows(windows, RATE, 2).isPast(40_000_000)).isTrue()

        assertThat(LoudnessWindows.startUs(windows + null)).isNull()
        assertThat(LoudnessWindows(windows + null, RATE, 2).isPast(40_000_000)).isFalse()
    }

    /** Feeds a stereo sine in buffers that do not line up with the windows. */
    private fun play(windows: LoudnessWindows, seconds: Int, levelDbfs: (second: Int) -> Double?) {
        val samples = FloatArray(BUFFER_FRAMES * 2)
        val total = seconds * RATE
        var position = 0
        while (position < total) {
            val frames = minOf(BUFFER_FRAMES, total - position)
            for (frame in 0 until frames) {
                val index = position + frame
                val amplitude = levelDbfs(index / RATE)?.let { 10.0.pow(it / 20.0) } ?: 0.0
                val value = (amplitude * sin(2 * PI * 997 * index / RATE)).toFloat()
                samples[frame * 2] = value
                samples[frame * 2 + 1] = value
            }
            windows.add(samples, frames, positionUs = position * 1_000_000L / RATE)
            position += frames
        }
    }

    private companion object {
        const val RATE = 48_000
        const val BUFFER_FRAMES = 4_097
    }
}
