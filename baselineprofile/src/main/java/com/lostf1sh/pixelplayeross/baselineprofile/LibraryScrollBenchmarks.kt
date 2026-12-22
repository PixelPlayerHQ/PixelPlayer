package com.lostf1sh.pixelplayeross.baselineprofile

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
 * Flings through the Songs list with music playing. Each iteration uses a new process, so every one
 * composes the same rows for the first time, with no artwork in memory.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
@LargeTest
class LibraryScrollBenchmarks {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun songsListFlings() {
        val packageName = benchmarkTargetPackageName()
        benchmarkRule.measureRepeated(
            packageName = packageName,
            metrics = listOf(WindowFrameMetric(WINDOWS)),
            compilationMode = CompilationMode.Partial(
                baselineProfileMode = BaselineProfileMode.UseIfAvailable
            ),
            iterations = 5,
            startupMode = null,
            setupBlock = {
                launchWithSongReady(packageName, "Library scroll benchmark setup")
                startPlayback()
                openLibrarySongs()
                Thread.sleep(LAUNCH_SETTLE_MS)
            }
        ) {
            val finger = BenchmarkFinger()
            val lowerY = (device.displayHeight * 0.72f).toInt()
            val upperY = (device.displayHeight * 0.32f).toInt()
            repeat(FLINGS_DOWN) { fling(finger, FLING_DOWN, fromY = lowerY, toY = upperY) }
            repeat(FLINGS_UP) { fling(finger, FLING_UP, fromY = upperY, toY = lowerY) }
        }
    }

    private fun MacrobenchmarkScope.fling(finger: BenchmarkFinger, window: String, fromY: Int, toY: Int) {
        val rowsBefore = visibleRowTexts()
        Thread.sleep(REST_MS)
        finger.press(device.displayWidth / 2, fromY)
        measuredWindow(window) {
            finger.dragTo(toY, FLING_DRAG_MS)
            finger.release(FLING_SETTLE_MS)
        }
        val rowsAfter = visibleRowTexts()
        check(rowsAfter.isNotEmpty() && rowsAfter != rowsBefore) {
            "The Songs list did not move during $window; it needs about 80 songs. " +
                "Visible UI: ${visibleUiSnapshot()}"
        }
    }

    private companion object {
        private const val FLING_DOWN = "flingDown"
        private const val FLING_UP = "flingUp"

        // One fling fewer on the way up: a drag at the top of the list would start a library refresh.
        private const val FLINGS_DOWN = 3
        private const val FLINGS_UP = 2

        private val WINDOWS = mapOf(FLING_DOWN to FLINGS_DOWN, FLING_UP to FLINGS_UP)

        private const val FLING_DRAG_MS = 100L

        /** At this speed Android's fling curve runs for about 1.35 s. */
        private const val FLING_SETTLE_MS = 1_400L
        private const val REST_MS = 300L
        private const val LAUNCH_SETTLE_MS = 5_000L
    }
}
