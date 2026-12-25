package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.MonotonicFrameClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class QueueSheetControllerTest {

    private class Harness(testScope: TestScope) {
        val offset = Animatable(HIDDEN_OFFSET)
        var hiddenOffset = HIDDEN_OFFSET
        var showQueueSheet = false
        var allowInteraction = true
        private val scope = CoroutineScope(
            StandardTestDispatcher(testScope.testScheduler) + TestFrameClock(testScope.testScheduler)
        )

        val controller = QueueSheetController(
            scope = scope,
            queueSheetOffset = offset,
            hiddenOffsetProvider = { hiddenOffset },
            allowInteractionProvider = { allowInteraction },
            minFlingTravelPxProvider = { 12f },
            dragThresholdPxProvider = { 50f },
            showQueueSheetProvider = { showQueueSheet },
            onShowQueueSheetChange = { showQueueSheet = it }
        )
    }

    @Test
    fun beginDragAfterCollapseStartsKeepsNewDragVisible() = runTest {
        val harness = Harness(this)
        harness.showQueueSheet = true
        harness.offset.snapTo(0f)

        harness.controller.animate(false)
        runCurrent()
        advanceTimeBy(120)

        harness.controller.beginDrag()
        harness.controller.dragBy(-120f)
        advanceUntilIdle()

        assertThat(harness.showQueueSheet).isTrue()
        assertThat(harness.offset.value).isLessThan(HIDDEN_OFFSET)
    }

    @Test
    fun supersededCollapseCannotHideReopenedSheet() = runTest {
        val harness = Harness(this)
        harness.showQueueSheet = true
        harness.offset.snapTo(0f)

        harness.controller.animate(false)
        runCurrent()
        advanceTimeBy(120)

        harness.controller.animate(true)
        advanceUntilIdle()

        assertThat(harness.showQueueSheet).isTrue()
        assertThat(harness.offset.value).isEqualTo(0f)
    }

    @Test
    fun uninterruptedCollapseHidesSheet() = runTest {
        val harness = Harness(this)
        harness.showQueueSheet = true
        harness.offset.snapTo(0f)

        harness.controller.animate(false)
        advanceUntilIdle()

        assertThat(harness.showQueueSheet).isFalse()
        assertThat(harness.offset.value).isEqualTo(HIDDEN_OFFSET)
    }

    @Test
    fun quickShortFlickDownClosesTheSheet() = runTest {
        val harness = openHarness()

        harness.controller.beginDrag()
        harness.controller.dragBy(10f)
        harness.controller.endDrag(totalDrag = 10f, velocity = 2_000f)
        advanceUntilIdle()

        assertThat(harness.showQueueSheet).isFalse()
        assertThat(harness.offset.value).isEqualTo(HIDDEN_OFFSET)
    }

    @Test
    fun turningTheSheetOffWhileItOpensLeavesItHidden() = runTest {
        val harness = Harness(this)
        harness.controller.animate(true)
        runCurrent()
        advanceTimeBy(120)
        assertThat(harness.showQueueSheet).isTrue()

        harness.allowInteraction = false
        harness.controller.forceCollapseIfInteractionDisabled()
        advanceUntilIdle()

        assertThat(harness.showQueueSheet).isFalse()
        assertThat(harness.offset.value).isEqualTo(HIDDEN_OFFSET)
    }

    @Test
    fun sheetResizedWhileItOpensEndsOpen() = runTest {
        val harness = Harness(this)
        harness.controller.animate(true)
        runCurrent()
        advanceTimeBy(120)

        harness.hiddenOffset = 600f
        harness.controller.syncOffsetToVisibility()
        advanceUntilIdle()

        assertThat(harness.showQueueSheet).isTrue()
        assertThat(harness.offset.value).isEqualTo(0f)
    }

    @Test
    fun sheetResizedWhileItClosesEndsHiddenAtItsNewHeight() = runTest {
        val harness = openHarness()
        harness.controller.animate(false)
        runCurrent()
        advanceTimeBy(120)

        harness.hiddenOffset = 600f
        harness.controller.syncOffsetToVisibility()
        advanceUntilIdle()
        assertThat(harness.showQueueSheet).isFalse()

        harness.controller.syncCollapsedWhenHidden()
        assertThat(harness.offset.value).isEqualTo(600f)
    }

    private suspend fun TestScope.openHarness() = Harness(this).apply {
        showQueueSheet = true
        offset.snapTo(0f)
    }

    private class TestFrameClock(
        private val scheduler: TestCoroutineScheduler
    ) : MonotonicFrameClock {
        override val key: CoroutineContext.Key<*>
            get() = MonotonicFrameClock

        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
            delay(16)
            return onFrame(scheduler.currentTime * 1_000_000)
        }
    }

    private companion object {
        const val HIDDEN_OFFSET = 1000f
    }
}
