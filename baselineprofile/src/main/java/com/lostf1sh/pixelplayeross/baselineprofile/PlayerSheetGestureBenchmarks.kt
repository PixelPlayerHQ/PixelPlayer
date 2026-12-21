package com.lostf1sh.pixelplayeross.baselineprofile

import android.graphics.Point
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The player sheet while it moves, with music playing: from the first drag event, or the end of a
 * tap, until the sheet has settled. The still screens between gestures are not measured.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
@LargeTest
class PlayerSheetGestureBenchmarks {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun sheetGestures() {
        val packageName = benchmarkTargetPackageName()
        benchmarkRule.measureRepeated(
            packageName = packageName,
            metrics = listOf(WindowFrameMetric(WINDOWS), WindowGraphicsMemoryMetric(WINDOWS)),
            compilationMode = CompilationMode.Partial(
                baselineProfileMode = BaselineProfileMode.UseIfAvailable
            ),
            iterations = 6,
            startupMode = null,
            setupBlock = {
                launchWithSongReady(packageName, "Sheet gesture benchmark setup")
                openHomeTab()
                waitForHome("Sheet gesture benchmark setup")
                startPlayback()
                requireSheetState(SheetState.COLLAPSED, "the sheet gesture benchmark setup")
                Thread.sleep(LAUNCH_SETTLE_MS)
            }
        ) {
            val finger = BenchmarkFinger()
            val fullTopY = (device.displayHeight * 0.12f).toInt()
            val fullMidY = (device.displayHeight * 0.48f).toInt()
            val fullBottomY = (device.displayHeight * 0.88f).toInt()
            val fullTop = Point(device.displayWidth / 2, fullTopY)

            repeat(TAPS) {
                tap(finger, TAP_OPEN, collapsedSheetCenter(), SheetState.EXPANDED)
                tap(finger, TAP_CLOSE, collapseButtonCenter(), SheetState.COLLAPSED)
            }
            repeat(FAST_SWIPES) {
                drag(finger, FAST_SWIPE_OPEN, collapsedSheetCenter(), fullTopY, FAST_SWIPE_MS, SheetState.EXPANDED)
                drag(finger, FAST_SWIPE_CLOSE, fullTop, fullBottomY, FAST_SWIPE_MS, SheetState.COLLAPSED)
            }
            drag(finger, SLOW_SWIPE_OPEN, collapsedSheetCenter(), fullTopY, SLOW_SWIPE_MS, SheetState.EXPANDED)
            drag(finger, SLOW_SWIPE_CLOSE, fullTop, fullBottomY, SLOW_SWIPE_MS, SheetState.COLLAPSED)
            // The sheet opens the rest of the way by itself when it is let go halfway.
            drag(finger, PARTIAL_DRAG, collapsedSheetCenter(), fullMidY, PARTIAL_DRAG_MS, SheetState.EXPANDED)
            assertPlaying(true, "After the sheet gestures")
        }
    }

    private fun MacrobenchmarkScope.tap(finger: BenchmarkFinger, window: String, at: Point, result: SheetState) {
        Thread.sleep(REST_MS)
        finger.press(at.x, at.y)
        Thread.sleep(TAP_HOLD_MS)
        measuredWindow(window) { finger.release(SETTLE_MS) }
        requireSheetState(result, window)
    }

    private fun MacrobenchmarkScope.drag(
        finger: BenchmarkFinger,
        window: String,
        from: Point,
        toY: Int,
        durationMs: Long,
        result: SheetState
    ) {
        Thread.sleep(REST_MS)
        finger.press(from.x, from.y)
        measuredWindow(window) {
            finger.dragTo(toY, durationMs)
            finger.release(SETTLE_MS)
        }
        requireSheetState(result, window)
    }

    private fun MacrobenchmarkScope.collapsedSheetCenter(): Point =
        checkNotNull(findSheet(SheetState.COLLAPSED, SHORT_WAIT_MS)) {
            "The collapsed player sheet is not on screen. Visible UI: ${visibleUiSnapshot()}"
        }.visibleCenter

    private fun MacrobenchmarkScope.collapseButtonCenter(): Point {
        val label = appStringPattern("presentation_batch_g_player_cd_collapse", exactPattern("Collapse player"))
        return checkNotNull(findByTextOrDescription(label, SHORT_WAIT_MS)) {
            "The full player has no collapse button. Visible UI: ${visibleUiSnapshot()}"
        }.visibleCenter
    }

    private companion object {
        private const val TAP_OPEN = "tapOpen"
        private const val TAP_CLOSE = "tapClose"
        private const val FAST_SWIPE_OPEN = "fastSwipeOpen"
        private const val FAST_SWIPE_CLOSE = "fastSwipeClose"
        private const val SLOW_SWIPE_OPEN = "slowSwipeOpen"
        private const val SLOW_SWIPE_CLOSE = "slowSwipeClose"
        private const val PARTIAL_DRAG = "partialDrag"

        private const val TAPS = 3
        private const val FAST_SWIPES = 3

        private val WINDOWS = mapOf(
            TAP_OPEN to TAPS,
            TAP_CLOSE to TAPS,
            FAST_SWIPE_OPEN to FAST_SWIPES,
            FAST_SWIPE_CLOSE to FAST_SWIPES,
            SLOW_SWIPE_OPEN to 1,
            SLOW_SWIPE_CLOSE to 1,
            PARTIAL_DRAG to 1
        )

        private const val FAST_SWIPE_MS = 160L
        private const val SLOW_SWIPE_MS = 800L
        private const val PARTIAL_DRAG_MS = 600L
        private const val TAP_HOLD_MS = 60L

        /**
         * The sheet moves for 255 ms after a tap or a release (ANIMATION_DURATION_MS in the app); on
         * an S24 Ultra its last frame starts up to 275 ms after the finger is lifted.
         */
        private const val SETTLE_MS = 320L

        /** Lets the previous gesture's leftover work and the screen lookups finish. */
        private const val REST_MS = 600L
        private const val LAUNCH_SETTLE_MS = 3_000L
    }
}
