package com.lostf1sh.pixelplayeross.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Test tags of the sheet card, exposed as its resource id (PLAYER_SHEET_*_TEST_TAG in the
// app's PlayerSheetSemantics.kt). Unlike the card's content description, they are the same
// in every app language.
internal const val SHEET_COLLAPSED_RESOURCE_ID = "player_sheet_collapsed"
internal const val SHEET_EXPANDED_RESOURCE_ID = "player_sheet_expanded"

/**
 * Frame timing of a whole open and close session, including the still screens between gestures,
 * which are most of its frames. Kept to compare with earlier results; [PlayerSheetGestureBenchmarks]
 * measures the gestures alone.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class PlayerSheetAnimationBenchmarks {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun playerSheetOpenCloseGestures() {
        val packageName = benchmarkTargetPackageName()

        benchmarkRule.measureRepeated(
            packageName = packageName,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(
                baselineProfileMode = BaselineProfileMode.UseIfAvailable
            ),
            iterations = 6,
            startupMode = StartupMode.WARM,
            setupBlock = {
                launchWithSongReady(packageName, "Player sheet benchmark setup")
                openHomeTab()
                waitForSheetState(SheetState.COLLAPSED, "setup after opening Home")
                device.waitForIdle(IDLE_WAIT_MS)
            }
        ) {
            runPlayerSheetAnimationSequence()
        }
    }

    private fun MacrobenchmarkScope.runPlayerSheetAnimationSequence() {
        val midX = device.displayWidth / 2
        val collapsedY = (device.displayHeight * 0.86f).toInt()
        val fullTopY = (device.displayHeight * 0.12f).toInt()
        val fullMidY = (device.displayHeight * 0.48f).toInt()
        val fullBottomY = (device.displayHeight * 0.88f).toInt()

        openCollapsedPlayerByTap(collapsedY)
        waitForSheetState(SheetState.EXPANDED, "tap open")
        collapseExpandedPlayer()
        waitForSheetState(SheetState.COLLAPSED, "tap close")

        swipeOpenFromCollapsed(midX, collapsedY, fullTopY, steps = 12)
        waitForSheetState(SheetState.EXPANDED, "fast swipe open")
        swipe(midX, fullTopY, midX, fullBottomY, steps = 8)
        waitForSheetState(SheetState.COLLAPSED, "fast swipe close")

        swipeOpenFromCollapsed(midX, collapsedY, fullTopY, steps = 55)
        waitForSheetState(SheetState.EXPANDED, "slow swipe open")
        swipe(midX, fullTopY, midX, fullBottomY, steps = 55)
        waitForSheetState(SheetState.COLLAPSED, "slow swipe close")

        swipeOpenFromCollapsed(midX, collapsedY, fullMidY, steps = 45)
        waitForAnySheetState("partial drag and release")
        collapseIfExpandedBySwipe(midX, fullTopY, fullBottomY)

        swipeCancelledFromCollapsed(midX, collapsedY)
        waitForSheetState(SheetState.COLLAPSED, "cancelled/undershoot drag")

        repeat(3) {
            openCollapsedPlayerByTap(collapsedY)
            waitForSheetState(SheetState.EXPANDED, "repeated tap open $it")
            collapseExpandedPlayer()
            waitForSheetState(SheetState.COLLAPSED, "repeated tap close $it")
        }
    }

    private fun MacrobenchmarkScope.openCollapsedPlayerByTap(fallbackY: Int) {
        findByResourceId(SHEET_COLLAPSED_RESOURCE_ID, TINY_WAIT_MS)?.let {
            click(it)
            return
        }
        tap(device.displayWidth / 2, fallbackY)
    }

    private fun MacrobenchmarkScope.swipeOpenFromCollapsed(
        fallbackX: Int,
        fallbackY: Int,
        targetY: Int,
        steps: Int
    ) {
        val center = findByResourceId(SHEET_COLLAPSED_RESOURCE_ID, TINY_WAIT_MS)
            ?.let { runCatching { it.visibleCenter }.getOrNull() }
        val startX = center?.x ?: fallbackX
        val startY = center?.y ?: fallbackY
        swipe(startX, startY, startX, targetY, steps)
    }

    private fun MacrobenchmarkScope.swipeCancelledFromCollapsed(fallbackX: Int, fallbackY: Int) {
        val center = findByResourceId(SHEET_COLLAPSED_RESOURCE_ID, TINY_WAIT_MS)
            ?.let { runCatching { it.visibleCenter }.getOrNull() }
        val startX = center?.x ?: fallbackX
        val startY = center?.y ?: fallbackY
        assertAppForeground("Before benchmark cancelled drag")
        executeBenchmarkShellCommand("input motionevent DOWN $startX $startY")
        Thread.sleep(16L)
        executeBenchmarkShellCommand("input motionevent MOVE $startX ${startY - 2}")
        Thread.sleep(16L)
        executeBenchmarkShellCommand("input motionevent CANCEL $startX ${startY - 2}")
        Thread.sleep(ANIMATION_WAIT_MS)
        assertAppForeground("After benchmark cancelled drag")
    }

    private fun MacrobenchmarkScope.collapseIfExpandedBySwipe(midX: Int, fullTopY: Int, fullBottomY: Int) {
        if (!isExpandedSheetVisible()) return
        swipe(midX, fullTopY, midX, fullBottomY, steps = 30)
        waitForSheetState(SheetState.COLLAPSED, "closing after partial drag")
    }

    private companion object {
        private const val IDLE_WAIT_MS = 2_000L
        private const val ANIMATION_WAIT_MS = 360L
    }
}
