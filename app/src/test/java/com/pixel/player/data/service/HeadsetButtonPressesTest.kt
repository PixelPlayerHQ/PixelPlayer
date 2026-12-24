package com.pixel.player.data.service

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HeadsetButtonPressesTest {

    private val reported = mutableListOf<Int>()

    private fun TestScope.presses() = HeadsetButtonPresses(backgroundScope, TIMEOUT_MS) { reported += it }

    @Test
    fun `quick presses are reported once with their number`() = runTest {
        val presses = presses()

        repeat(2) {
            presses.onPress()
            advanceTimeBy(TIMEOUT_MS - 1)
        }
        assertThat(reported).isEmpty()

        advanceTimeBy(2L)
        assertThat(reported).containsExactly(2)
    }

    @Test
    fun `a third press is reported at once and the next one starts over`() = runTest {
        val presses = presses()

        repeat(3) { presses.onPress() }
        assertThat(reported).containsExactly(3)

        presses.onPress()
        advanceTimeBy(TIMEOUT_MS + 1)
        assertThat(reported).containsExactly(3, 1).inOrder()
    }

    @Test
    fun `another key ends the count and nothing is reported twice`() = runTest {
        val presses = presses()

        presses.onPress()
        runCurrent()
        presses.flush()
        advanceTimeBy(TIMEOUT_MS * 2)

        assertThat(reported).containsExactly(1)
    }

    private companion object {
        const val TIMEOUT_MS = 300L
    }
}
