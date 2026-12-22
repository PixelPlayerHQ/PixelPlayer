package com.lostf1sh.pixelplayeross.presentation.utils

import com.google.common.truth.Truth.assertThat
import kotlin.random.Random
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class FramePacerTest {

    /** Vsyncs between one tick and the next, over [seconds] on a display running at [hz]. */
    private fun vsyncsPerStep(hz: Double, seconds: Int = 60, jitterNanos: Long = 700_000L): List<Int> {
        val pacer = FramePacer()
        val random = Random(1)
        val start = 81_234_567_890L
        val ticks = (0 until (hz * seconds).toInt()).filter { vsync ->
            val jitter = random.nextLong(-jitterNanos, jitterNanos + 1)
            pacer.isTick(start + (vsync * 1_000_000_000.0 / hz).toLong() + jitter)
        }
        return ticks.zipWithNext { a, b -> b - a }
    }

    @ParameterizedTest
    @ValueSource(doubles = [59.94, 60.0, 60.3])
    fun movesOnEveryVsyncAt60Hz(hz: Double) {
        assertThat(vsyncsPerStep(hz).toSet()).containsExactly(1)
    }

    @ParameterizedTest
    @ValueSource(doubles = [119.88, 120.0, 120.5])
    fun movesOnExactlyEverySecondVsyncAt120Hz(hz: Double) {
        assertThat(vsyncsPerStep(hz).toSet()).containsExactly(2)
    }

    @ParameterizedTest
    @ValueSource(doubles = [90.0, 144.0])
    fun averagesAbout60AtRatesThatAreNoMultipleOf60(hz: Double) {
        val steps = vsyncsPerStep(hz)

        assertThat(hz / steps.average()).isWithin(3.0).of(60.0)
        assertThat(steps.max() - steps.min()).isAtMost(1)
    }

    @Test
    fun returnsToEvenStepsAfterADroppedVsync() {
        val pacer = FramePacer()
        val vsync = 1_000_000_000L / 120
        val ticks = (0L..40L).filter { it != 10L }.filter { pacer.isTick(it * vsync) }

        val steps = ticks.filter { it > 12L }.zipWithNext { a, b -> b - a }
        assertThat(steps.toSet()).containsExactly(2L)
    }

    @Test
    fun answersEveryLoopTheSameOnOneVsync() {
        val pacer = FramePacer()
        val vsync = 1_000_000_000L / 120

        for (frame in 0L..20L) {
            val first = pacer.isTick(frame * vsync)
            assertThat(pacer.isTick(frame * vsync)).isEqualTo(first)
        }
    }
}
