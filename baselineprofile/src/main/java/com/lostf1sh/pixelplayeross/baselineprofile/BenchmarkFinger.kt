package com.lostf1sh.pixelplayeross.baselineprofile

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.Configurator

/**
 * One finger that moves on a fixed clock.
 *
 * `UiDevice.swipe` waits until the app has handled each event before it sends the next one, so a
 * slower build gets a longer and slower swipe. These gestures take the same time on every build,
 * which keeps their frame counts and release velocities comparable.
 */
internal class BenchmarkFinger {
    private val uiAutomation = InstrumentationRegistry.getInstrumentation()
        .getUiAutomation(Configurator.getInstance().uiAutomationFlags)
    private val properties = arrayOf(
        MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
    )
    private val coordinates = arrayOf(
        MotionEvent.PointerCoords().apply {
            pressure = 1f
            size = 1f
        }
    )
    private var downTime = 0L

    fun press(x: Int, y: Int) {
        coordinates[0].x = x.toFloat()
        coordinates[0].y = y.toFloat()
        downTime = SystemClock.uptimeMillis()
        inject(MotionEvent.ACTION_DOWN, downTime)
    }

    /** Moves the pressed finger vertically to [y] at a constant speed. */
    fun dragTo(y: Int, durationMs: Long) {
        val startY = coordinates[0].y
        val startTime = SystemClock.uptimeMillis()
        val endTime = startTime + durationMs
        var eventTime = startTime
        while (eventTime < endTime) {
            eventTime = minOf(eventTime + MOVE_INTERVAL_MS, endTime)
            sleepUntil(eventTime)
            coordinates[0].y = startY + (y - startY) * (eventTime - startTime) / durationMs
            inject(MotionEvent.ACTION_MOVE, eventTime)
        }
    }

    /** Lifts the finger and returns [settleMs] later. */
    fun release(settleMs: Long) {
        val releaseTime = SystemClock.uptimeMillis()
        inject(MotionEvent.ACTION_UP, releaseTime)
        sleepUntil(releaseTime + settleMs)
    }

    private fun inject(action: Int, eventTime: Long) {
        val event = MotionEvent.obtain(
            downTime, eventTime, action, 1, properties, coordinates, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0
        )
        try {
            check(uiAutomation.injectInputEvent(event, false)) { "The system rejected $event" }
        } finally {
            event.recycle()
        }
    }

    private fun sleepUntil(uptimeMs: Long) {
        val remaining = uptimeMs - SystemClock.uptimeMillis()
        if (remaining > 0) SystemClock.sleep(remaining)
    }

    private companion object {
        /** One event per frame at 120 Hz. */
        private const val MOVE_INTERVAL_MS = 8L
    }
}
