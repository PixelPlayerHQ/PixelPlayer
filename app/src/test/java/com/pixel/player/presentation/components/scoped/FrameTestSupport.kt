package com.pixel.player.presentation.components.scoped

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

internal const val FRAME_MS = 16L

/** Runs [body] with a frame clock driven by virtual time, so Animatable animations can run. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun runFrameTest(body: suspend TestScope.() -> Unit): TestResult {
    val scheduler = TestCoroutineScheduler()
    return runTest(StandardTestDispatcher(scheduler) + VirtualTimeFrameClock(scheduler)) { body() }
}

/** The scope a composable would hand to a gesture handler: work in it outlives the test's calls. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.frameScope() =
    CoroutineScope(StandardTestDispatcher(testScheduler) + VirtualTimeFrameClock(testScheduler))

@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.advanceFrames(count: Int) {
    advanceTimeBy(FRAME_MS * count)
    runCurrent()
}

@OptIn(ExperimentalCoroutinesApi::class)
private class VirtualTimeFrameClock(private val scheduler: TestCoroutineScheduler) : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        delay(FRAME_MS)
        return onFrame(scheduler.currentTime * 1_000_000L)
    }
}
