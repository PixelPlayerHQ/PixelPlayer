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

/** What the app costs while nobody touches it: frames and CPU time per second over 10 seconds. */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
@LargeTest
class IdleScreenBenchmarks {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun homeWithMusicPlaying() = measureIdle(sheet = SheetState.COLLAPSED, playing = true)

    @Test
    fun homeWithMusicPaused() = measureIdle(sheet = SheetState.COLLAPSED, playing = false)

    @Test
    fun fullPlayerWithMusicPlaying() = measureIdle(sheet = SheetState.EXPANDED, playing = true)

    private fun measureIdle(sheet: SheetState, playing: Boolean) {
        val packageName = benchmarkTargetPackageName()
        var launched = false
        benchmarkRule.measureRepeated(
            packageName = packageName,
            metrics = listOf(WindowIdleCostMetric(mapOf(IDLE to 1))),
            compilationMode = CompilationMode.Partial(
                baselineProfileMode = BaselineProfileMode.UseIfAvailable
            ),
            iterations = 5,
            // One process for all iterations: a new one spends its first seconds syncing the library.
            startupMode = null,
            setupBlock = {
                if (!launched) {
                    launchWithSongReady(packageName, "Idle benchmark setup")
                    Thread.sleep(LAUNCH_SETTLE_MS)
                    launched = true
                }
                showIdleScreen(sheet, playing)
                Thread.sleep(SCREEN_SETTLE_MS)
            }
        ) {
            measuredWindow(IDLE) { Thread.sleep(IDLE_MS) }
            assertAppForeground("After the idle window", packageName)
            assertPlaying(playing, "After the idle window")
            requireSheetState(sheet, "the check after the idle window")
            if (sheet == SheetState.COLLAPSED) waitForHome("After the idle window")
        }
    }

    private fun MacrobenchmarkScope.showIdleScreen(sheet: SheetState, playing: Boolean) {
        if (findSheet(SheetState.EXPANDED, TINY_WAIT_MS) != null) {
            collapseExpandedPlayer()
            requireSheetState(SheetState.COLLAPSED, "the return to Home")
        }
        openHomeTab()
        waitForHome("Idle benchmark setup")
        startPlayback()
        if (!playing) pausePlayback()
        if (sheet == SheetState.EXPANDED) {
            val miniPlayer = checkNotNull(findSheet(SheetState.COLLAPSED, SHORT_WAIT_MS)) {
                "The mini player is not on screen. Visible UI: ${visibleUiSnapshot()}"
            }
            click(miniPlayer)
        }
        requireSheetState(sheet, "the idle benchmark setup")
    }

    private companion object {
        private const val IDLE = "idle"
        private const val IDLE_MS = 10_000L
        private const val LAUNCH_SETTLE_MS = 15_000L
        private const val SCREEN_SETTLE_MS = 5_000L
    }
}
