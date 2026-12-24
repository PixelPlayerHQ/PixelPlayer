package com.pixel.player.presentation.navigation

import com.pixel.player.presentation.components.FloatingSurfaceMotion
import com.pixel.player.presentation.components.ScreenSurfaceMotion
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreenMotionTest {
    @Test
    fun `a cancelled back swipe can restart from the opposite edge on the same entries`() {
        var direction = 1
        val motion = ScreenMotion { direction }
        motion.exit("detail", "library", isPop = true)
        assertEquals(1, motion.swipeDirection)

        direction = -1
        motion.exit("detail", "library", isPop = true)
        assertEquals(-1, motion.swipeDirection)
        assertEquals(ScreenMotionRole.Dismiss, motion.role("detail"))
        assertEquals(ScreenMotionRole.Return, motion.role("library"))

        motion.enter("library", "settings", isPop = false)
        assertEquals(1, motion.swipeDirection)
        assertEquals(ScreenMotionRole.Recede, motion.role("library"))
        assertEquals(ScreenMotionRole.Reveal, motion.role("settings"))
        assertNull(motion.role("unrelated"))
    }

    @Test
    fun `committing a partially sought screen preserves its position and scale`() {
        for (release in listOf(0f, .25f, .5f, .9f)) {
            val close = FloatingSurfaceMotion.releaseFraction(release, release)
            assertEquals(0f, close)
            assertEquals(
                ScreenSurfaceMotion.exitScale(0f, release),
                ScreenSurfaceMotion.exitScale(close, release)
            )
            for (direction in listOf(1, -1)) {
                assertEquals(
                    ScreenSurfaceMotion.exitHorizontalTravel(0f, release, direction),
                    ScreenSurfaceMotion.exitHorizontalTravel(close, release, direction)
                )
            }
            assertEquals(1f, FloatingSurfaceMotion.releaseFraction(1f, release))
        }
    }

    @Test
    fun `the screen behind keeps its sought zoom at release and fills the display at the end`() {
        for (release in listOf(0f, .25f, .5f, .9f)) {
            assertEquals(
                ScreenSurfaceMotion.returnScale(release),
                ScreenSurfaceMotion.returnScale(
                    ScreenSurfaceMotion.returnProgress(release, release, committed = true)
                )
            )
            assertEquals(1f, ScreenSurfaceMotion.returnProgress(1f, release, committed = true))
        }
        assertEquals(.3f, ScreenSurfaceMotion.returnProgress(.3f, 0f, committed = false))
        assertEquals(1f, ScreenSurfaceMotion.returnScale(1f))
    }

    @Test
    fun `the drag follows the swipe side but the committed exit is always to the right`() {
        assertTrue(ScreenSurfaceMotion.exitHorizontalTravel(0f, .5f, 1) > 0f)
        assertTrue(ScreenSurfaceMotion.exitHorizontalTravel(0f, .5f, -1) < 0f)
        for (release in listOf(0f, .3f, .8f)) {
            assertEquals(
                ScreenSurfaceMotion.exitHorizontalTravel(1f, release, 1),
                ScreenSurfaceMotion.exitHorizontalTravel(1f, release, -1)
            )
            assertTrue(ScreenSurfaceMotion.exitHorizontalTravel(1f, release, -1) > .5f)
        }
    }

    @Test
    fun `the screen behind stays blurred through the drag and until the leaving screen is gone`() {
        assertEquals(0f, ScreenSurfaceMotion.behindClear(0f))
        assertEquals(0f, ScreenSurfaceMotion.behindClear(.6f))
        assertEquals(1f, ScreenSurfaceMotion.behindClear(1f))
        // By the time the clearing starts, the leaving screen has almost completely faded.
        assertTrue(ScreenSurfaceMotion.exitFade(.6f) > .9f)
        assertTrue(ScreenSurfaceMotion.behindClear(.75f) < ScreenSurfaceMotion.behindClear(.9f))
        // It eases in rather than popping: the first stretch of the clear barely moves.
        assertTrue(ScreenSurfaceMotion.behindClear(.65f) < .1f)
    }

    @Test
    fun `the exit slide starts softer than the zoom and the fade follows it`() {
        assertEquals(0f, ScreenSurfaceMotion.exitSlide(0f))
        assertEquals(1f, ScreenSurfaceMotion.exitSlide(1f))
        assertTrue(ScreenSurfaceMotion.exitSlide(.2f) < ScreenSurfaceMotion.exitClose(.2f))
        assertTrue(ScreenSurfaceMotion.exitFade(.3f) > 0f && ScreenSurfaceMotion.exitFade(.3f) < .6f)
    }

    @Test
    fun `back commits get a longer clock than forward opens`() {
        val motion = ScreenMotion { 1 }
        motion.exit("detail", "library", isPop = true)
        assertEquals(SCREEN_BACK_DURATION, motion.durationMillis("detail"))
        assertEquals(SCREEN_BACK_DURATION, motion.durationMillis("library"))
        motion.exit("library", "settings", isPop = false)
        assertEquals(SCREEN_OPEN_DURATION, motion.durationMillis("settings"))
    }

    @Test
    fun `both screens follow the finger vertically, the leaving one more, within limits`() {
        val density = 3f
        assertEquals(0f, ScreenSurfaceMotion.leavingFollow(0f, density))
        assertTrue(ScreenSurfaceMotion.leavingFollow(100f, density) > 0f)
        assertTrue(ScreenSurfaceMotion.leavingFollow(-100f, density) < 0f)
        assertTrue(
            ScreenSurfaceMotion.leavingFollow(100f, density) > ScreenSurfaceMotion.behindFollow(100f, density)
        )
        // However far the finger travels, the screens only drift slightly.
        assertEquals(48f * density, ScreenSurfaceMotion.leavingFollow(100_000f, density))
        assertEquals(-24f * density, ScreenSurfaceMotion.behindFollow(-100_000f, density))
    }

    @Test
    fun `the vertical follow is zero at rest so a cancelled swipe cannot leave a screen offset`() {
        assertEquals(0f, ScreenSurfaceMotion.verticalFollow(0f))
        assertEquals(1f, ScreenSurfaceMotion.verticalFollow(1f))
        assertTrue(ScreenSurfaceMotion.verticalFollow(.05f) in 0f..1f)
        assertTrue(ScreenSurfaceMotion.verticalFollow(.05f) < ScreenSurfaceMotion.verticalFollow(.15f))
    }

    @Test
    fun `spring progress runs from rest to rest and moves forward`() {
        for (spring in listOf(ScreenSurfaceMotion.spatial, ScreenSurfaceMotion.effects)) {
            assertEquals(0f, spring.transform(0f))
            assertEquals(1f, spring.transform(1f))
            assertEquals(0f, spring.transform(-1f))
            assertEquals(1f, spring.transform(2f))
            assertTrue(spring.transform(.5f) > spring.transform(.1f))
            assertTrue(spring.transform(.5f) > .5f, "a spring front-loads its travel")
        }
        // The effects spring is critically damped, so it never overshoots.
        assertTrue((0..100).all { ScreenSurfaceMotion.effects.transform(it / 100f) <= 1f })
    }

    @Test
    fun `a fully sought gesture has a finite dismissal endpoint`() {
        val close = FloatingSurfaceMotion.releaseFraction(1f, 1f)
        assertTrue(close.isFinite())
        assertEquals(1f, close)
    }

    @Test
    fun `with animations off the screens only cross-fade and a released swipe continues its fade`() {
        // The incoming and the leaving screen fade on the linear clock; nothing else changes.
        for (visibility in listOf(0f, .3f, 1f)) {
            assertEquals(visibility, ScreenSurfaceMotion.reducedMotionAlpha(ScreenMotionRole.Reveal, visibility))
            assertEquals(visibility, ScreenSurfaceMotion.reducedMotionAlpha(ScreenMotionRole.Dismiss, visibility))
            assertEquals(1f, ScreenSurfaceMotion.reducedMotionAlpha(ScreenMotionRole.Recede, visibility))
            assertEquals(1f, ScreenSurfaceMotion.reducedMotionAlpha(ScreenMotionRole.Return, visibility))
            assertEquals(1f, ScreenSurfaceMotion.reducedMotionAlpha(null, visibility))
        }
        assertEquals(0f, ScreenSurfaceMotion.reducedMotionAlpha(ScreenMotionRole.Dismiss, -.2f))
        assertEquals(1f, ScreenSurfaceMotion.reducedMotionAlpha(ScreenMotionRole.Reveal, 1.2f))
    }

    @Test
    fun `a gesture dragged to the end holds its last frame and commits from it`() {
        val share = BACK_GESTURE_SHARE
        // Dragged all the way, the finger has used up only its share of the transition.
        assertEquals(1f, ScreenSurfaceMotion.gestureProgress(share, share))
        assertEquals(1f, ScreenSurfaceMotion.returnProgress(share, 0f, committed = false, share))
        for (release in listOf(.1f, .25f, share)) {
            assertEquals(0f, FloatingSurfaceMotion.releaseFraction(release, release))
            assertEquals(
                ScreenSurfaceMotion.returnProgress(release, 0f, committed = false, share),
                ScreenSurfaceMotion.returnProgress(release, release, committed = true, share)
            )
            assertEquals(1f, ScreenSurfaceMotion.returnProgress(1f, release, committed = true, share))
        }
    }
}
