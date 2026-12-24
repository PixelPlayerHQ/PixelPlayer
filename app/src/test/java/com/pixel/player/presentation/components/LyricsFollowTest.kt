package com.pixel.player.presentation.components

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsFollowTest {

    private val follow = LyricsFollow()
    private val userScrolling = MutableStateFlow(false)
    private val sungLineInPlace = MutableStateFlow(true)
    private val playing = MutableStateFlow(true)
    private val positionMs = MutableStateFlow(60_000L)

    private fun TestScope.startTracking() {
        backgroundScope.launch { follow.holdOnUserScroll(userScrolling, sungLineInPlace, playing) }
        runCurrent()
    }

    private fun TestScope.scrollAway() {
        userScrolling.value = true
        sungLineInPlace.value = false
        advanceTimeBy(500)
        userScrolling.value = false
        runCurrent()
    }

    @Test
    fun `lyrics stay where the user scrolled them until the hold is over`() = runTest {
        startTracking()
        scrollAway()

        advanceTimeBy(USER_SCROLL_HOLD_MS - 1)
        assertTrue(follow.isHeld)

        advanceTimeBy(2)
        assertFalse(follow.isHeld)
    }

    @Test
    fun `a fling that passes the sung line does not end the hold`() = runTest {
        startTracking()
        userScrolling.value = true
        runCurrent()

        // Between the drag and its fling the list stands still for a moment.
        userScrolling.value = false
        advanceTimeBy(SCROLL_SETTLE_MS / 2)
        userScrolling.value = true
        sungLineInPlace.value = false
        advanceTimeBy(1_000)

        assertTrue(follow.isHeld)
    }

    @Test
    fun `paused lyrics wait for as long as the user reads`() = runTest {
        playing.value = false
        startTracking()
        scrollAway()
        advanceTimeBy(USER_SCROLL_HOLD_MS * 100)
        assertTrue(follow.isHeld)

        playing.value = true
        advanceTimeBy(USER_SCROLL_HOLD_MS + 1)
        assertFalse(follow.isHeld)
    }

    @Test
    fun `a seek in either direction ends the hold at once`() = runTest {
        for (seekToMs in listOf(5_000L, 90_000L)) {
            positionMs.value = 60_000L
            val tracking = launch { follow.holdOnUserScroll(userScrolling, sungLineInPlace, playing) }
            runCurrent()
            scrollAway()
            assertTrue(follow.isHeld)

            val watching = launch { follow.resumeOnSeek(positionMs, 1f) { currentTime } }
            runCurrent()
            positionMs.value = seekToMs
            runCurrent()

            assertFalse(follow.isHeld) { "seek to $seekToMs" }
            tracking.cancelAndJoin()
            watching.cancelAndJoin()
        }
    }

    @Test
    fun `playback and late or stalled position reports are no seeks`() = runTest {
        startTracking()
        scrollAway()
        backgroundScope.launch { follow.resumeOnSeek(positionMs, 2f) { currentTime } }
        runCurrent()

        // The position was already 900 ms old when the user scrolled.
        advanceTimeBy(100)
        positionMs.value += 2_000
        runCurrent()
        assertTrue(follow.isHeld)

        advanceTimeBy(1_000)
        positionMs.value += 2_000
        runCurrent()
        advanceTimeBy(1_000)
        positionMs.value += 100
        runCurrent()

        assertTrue(follow.isHeld)
    }

    @Test
    fun `the end of a replaced scroll does not end the one that replaced it`() = runTest {
        val replaced = launch { follow.bringIn(3) { awaitCancellation() } }
        runCurrent()
        backgroundScope.launch { follow.bringIn(4) { awaitCancellation() } }
        runCurrent()

        replaced.cancelAndJoin()

        assertTrue(follow.isBringingLineIn)
        assertEquals(LyricsFollow.NO_LINE, follow.restingLine)
    }
}
