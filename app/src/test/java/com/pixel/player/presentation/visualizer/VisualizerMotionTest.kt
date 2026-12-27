package com.pixel.player.presentation.visualizer

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.service.player.visualizer.VisualizerFrame
import kotlin.math.abs
import org.junit.jupiter.api.Test

class VisualizerMotionTest {

    private val palette = VisualizerPalette(0xFF101010.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt())
    private val response = VisualizerResponse(reactivity = 1f, reactToBeat = true, isCalm = false)
    private val motion = VisualizerMotion().apply { setPalette(palette) }

    @Test
    fun pausedMusicSettlesAndThenStops() {
        val loud = frame(level = 1f)
        repeat(120) { assertThat(motion.advance(loud, response, STEP)).isTrue() }
        assertThat(motion.bands.max()).isGreaterThan(0.9f)

        val framesUntilRest = generateSequence { motion.advance(null, response, STEP) }.takeWhile { it }.count()

        assertThat(framesUntilRest).isLessThan(60 * 10)
        assertThat(motion.bands.max()).isEqualTo(0f)
        assertThat(motion.glow).isEqualTo(0f)
    }

    @Test
    fun brightnessNeverJumps() {
        val loud = frame(level = 1f)
        val silent = frame(level = 0f)
        var previous = motion.glow
        for (step in 0 until 600) {
            motion.advance(if (step / 6 % 2 == 0) loud else silent, response, STEP)
            assertThat(abs(motion.glow - previous))
                .isAtMost(VisualizerMotion.MAX_GLOW_CHANGE_PER_SECOND * STEP + 1e-6f)
            previous = motion.glow
        }
    }

    @Test
    fun beatsSwellOnlyWhenWanted() {
        fun largestPulse(response: VisualizerResponse): Float {
            val motion = VisualizerMotion().apply { setPalette(palette) }
            motion.advance(frame(level = 0.5f, beats = 4), response, STEP)
            return (0 until 30).maxOf {
                motion.advance(frame(level = 0.5f, beats = 5), response, STEP)
                motion.pulse
            }
        }

        assertThat(largestPulse(response)).isGreaterThan(0.4f)
        assertThat(largestPulse(response.copy(reactToBeat = false))).isEqualTo(0f)
        assertThat(largestPulse(response.copy(isCalm = true))).isEqualTo(0f)
    }

    @Test
    fun aNewPaletteFadesInAlsoWhilePaused() {
        val next = palette.copy(first = 0xFFFFFFFF.toInt())
        motion.setPalette(next)
        assertThat(motion.first).isEqualTo(palette.first)

        assertThat(motion.advance(null, response, STEP)).isTrue()
        while (motion.advance(null, response, STEP)) Unit

        assertThat(motion.first).isEqualTo(next.first)
    }

    private fun frame(level: Float, beats: Int = 0) = VisualizerFrame().apply {
        bands.fill(level)
        this.level = level
        this.beats = beats
        beatStrength = 1f
    }

    private companion object {
        const val STEP = 1f / 60
    }
}
