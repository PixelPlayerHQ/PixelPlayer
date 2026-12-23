package com.pixel.player.presentation.components

import com.pixel.player.data.model.SyncedLine
import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LyricsMotionTest {

    @Test
    fun clock_neitherStallsNorStepsBackWhenReportsJitter() {
        val clock = LyricsClock(startMs = 0L)
        clock.advanceTo(0L, speed = 1f)
        val reportErrorsMs = listOf(-60L, 40L, -30L, 55L, -45L, 0L, -60L, 20L)
        var previousMs = clock.positionMs

        for (frame in 1..500) {
            clock.advanceTo(frame * FRAME_NANOS, speed = 1f)
            val realMs = frame * FRAME_NANOS / 1_000_000L
            if (frame % 15 == 0) clock.report(realMs + reportErrorsMs[frame / 15 % reportErrorsMs.size])

            val stepMs = clock.positionMs - previousMs
            assertTrue(stepMs in 10L..23L) { "frame $frame moved by $stepMs ms" }
            assertTrue(abs(clock.positionMs - realMs) < 60L) { "frame $frame drifted to ${clock.positionMs - realMs} ms" }
            previousMs = clock.positionMs
        }
    }

    @Test
    fun clock_appliesASeekAtOnceInBothDirections() {
        val clock = LyricsClock(startMs = 60_000L)

        clock.report(90_000L)
        assertEquals(90_000L, clock.positionMs)
        clock.report(5_000L)
        assertEquals(5_000L, clock.positionMs)
    }

    @Test
    fun clock_doesNotCountTheTimeItWasPaused() {
        val clock = LyricsClock(startMs = 1_000L)
        clock.advanceTo(0L, speed = 1f)
        clock.advanceTo(FRAME_NANOS, speed = 1f)
        val pausedAtMs = clock.positionMs

        clock.resume()
        clock.advanceTo(FRAME_NANOS * 10_000L, speed = 1f)

        assertEquals(pausedAtMs, clock.positionMs)
    }

    @Test
    fun clock_followsThePlaybackSpeed() {
        val clock = LyricsClock(startMs = 0L)
        clock.advanceTo(0L, speed = 1.5f)
        clock.advanceTo(1_000_000_000L, speed = 1.5f)

        assertEquals(1_500L, clock.positionMs)
    }

    @Test
    fun nextLineStart_takesTheSyncOffsetIntoAccount() {
        val lines = listOf(SyncedLine(1_000, "a"), SyncedLine(3_000, "b"))

        assertEquals(1_000L, nextLineStartMs(lines, syncOffsetMs = 0, positionMs = 0L))
        assertEquals(3_000L, nextLineStartMs(lines, syncOffsetMs = 0, positionMs = 1_000L))
        assertEquals(2_500L, nextLineStartMs(lines, syncOffsetMs = 500, positionMs = 600L))
        assertNull(nextLineStartMs(lines, syncOffsetMs = 0, positionMs = 3_000L))
    }

    @Test
    fun wordLift_risesOnceWithoutAnyJump() {
        var previous = resolveWordLift(positionMs = 0L, wordStartMs = 1_000L)
        assertEquals(0f, previous)

        for (positionMs in 16L..3_000L step 16L) {
            val lift = resolveWordLift(positionMs, wordStartMs = 1_000L)
            assertTrue(lift - previous in 0f..0.05f) { "jumped from $previous to $lift at $positionMs" }
            previous = lift
        }
        assertEquals(1f, previous)
    }

    @Test
    fun wordGlow_isOnlyForHeldWordsAndFadesAfterThem() {
        for (positionMs in 0L..3_000L step 16L) {
            assertEquals(0f, resolveWordGlow(positionMs, wordStartMs = 1_000L, wordEndMs = 1_600L))
        }

        assertEquals(0f, resolveWordGlow(positionMs = 1_000L, wordStartMs = 1_000L, wordEndMs = 3_500L))
        assertEquals(1f, resolveWordGlow(positionMs = 3_400L, wordStartMs = 1_000L, wordEndMs = 3_500L), 0.001f)
        assertEquals(0f, resolveWordGlow(positionMs = 3_500L + GLOW_FADE_MS, wordStartMs = 1_000L, wordEndMs = 3_500L))
    }

    @Test
    fun cascade_letsLowerLinesTrailAndBringsThemAllHome() {
        val cascade = LyricsScrollCascade()
        cascade.focusOn(3)

        for (frame in 1..12) cascade.onScroll(frame * FRAME_NANOS, consumedPx = 10f, velocity = 600f)
        val trailing = (2..6).map { cascade.offsetPx(it, maxPx = 1_000f) }

        assertEquals(0f, trailing[0])
        assertEquals(0f, trailing[1])
        assertTrue(trailing[2] > 0f && trailing[3] > trailing[2] && trailing[4] > trailing[3]) { "$trailing" }

        settle(cascade, fromFrame = 13)
        assertTrue((0..10).all { cascade.offsetPx(it, maxPx = 1_000f) == 0f })
    }

    @Test
    fun cascade_doesNotJumpWhenTheNextLineStartsMidScroll() {
        val cascade = LyricsScrollCascade()
        cascade.focusOn(3)
        for (frame in 1..12) cascade.onScroll(frame * FRAME_NANOS, consumedPx = 10f, velocity = 600f)
        var previous = (0..10).map { cascade.offsetPx(it, maxPx = 1_000f) }

        cascade.focusOn(4)
        for (frame in 13..30) {
            cascade.onScroll(frame * FRAME_NANOS, consumedPx = 10f, velocity = 600f)
            val offsets = (0..10).map { cascade.offsetPx(it, maxPx = 1_000f) }
            offsets.zip(previous).forEachIndexed { index, (now, before) ->
                // Never faster than the scroll itself, so no line visibly moves the wrong way.
                assertTrue(abs(now - before) <= 10f) { "line $index moved from $before to $now in frame $frame" }
            }
            previous = offsets
        }
    }

    @Test
    fun cascade_neverPushesLinesIntoEachOtherWhenScrollingBack() {
        val cascade = LyricsScrollCascade()
        cascade.focusOn(3)

        for (frame in 1..12) cascade.onScroll(frame * FRAME_NANOS, consumedPx = -10f, velocity = -600f)

        assertTrue((0..10).all { cascade.offsetPx(it, maxPx = 1_000f) == 0f })
    }

    @Test
    fun cascade_keepsTheSpeedOnlyForAScrollThatFollowsRightAway() {
        val cascade = LyricsScrollCascade()
        assertEquals(0f, cascade.velocity)

        cascade.onScroll(FRAME_NANOS, consumedPx = 10f, velocity = 600f)
        assertEquals(600f, cascade.velocity)

        cascade.onFrame(FRAME_NANOS * 6)
        assertEquals(0f, cascade.velocity)
    }

    private fun settle(cascade: LyricsScrollCascade, fromFrame: Int) {
        var frame = fromFrame
        while (cascade.isMoving) {
            cascade.onFrame(frame++ * FRAME_NANOS)
            assertTrue(frame < fromFrame + 30) { "never settled" }
        }
    }

    private companion object {
        const val FRAME_NANOS = 16_666_667L
    }
}
